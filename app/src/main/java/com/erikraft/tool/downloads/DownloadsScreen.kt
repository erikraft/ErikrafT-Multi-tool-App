package com.erikraft.tool.downloads

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private data class HttpDownloadItem(
    val id: Long,
    val title: String,
    val status: Int,
    val downloaded: Long,
    val total: Long,
    val reason: Int,
)

@Composable
fun DownloadsScreen(navController: NavController) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }
    val prefs = remember { context.getSharedPreferences("http_download_queue", Context.MODE_PRIVATE) }
    val downloadIds = remember {
        mutableStateListOf<Long>().apply {
            prefs.getStringSet("ids", emptySet()).orEmpty()
                .mapNotNull { it.toLongOrNull() }
                .forEach { add(it) }
        }
    }
    val httpItems = remember { mutableStateListOf<HttpDownloadItem>() }
    val torrentItems by TorrentDownloads.items.collectAsState()
    val chunkedDownloads by ChunkedDownloadManager.downloads.collectAsState()
    var link by remember { mutableStateOf("") }
    var magnet by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var pendingChunkUrl by remember { mutableStateOf<String?>(null) }

    fun persistDownloadIds() {
        prefs.edit().putStringSet("ids", downloadIds.map(Long::toString).toSet()).apply()
    }

    fun refreshHttpDownloads() {
        httpItems.clear()
        if (downloadIds.isEmpty()) return
        val cursor = manager.query(DownloadManager.Query().setFilterById(*downloadIds.toLongArray()))
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                val title = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)).orEmpty()
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val downloaded = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                httpItems += HttpDownloadItem(id, title, status, downloaded, total, reason)
            }
        }
    }

    val downloadReceiver = remember {
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                refreshHttpDownloads()
            }
        }
    }

    DisposableEffect(context, downloadReceiver) {
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        // DownloadManager is a system broadcaster; keep the receiver unexported on every API level.
        ContextCompat.registerReceiver(
            context,
            downloadReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(downloadReceiver) } }
    }

    LaunchedEffect(downloadIds.size) {
        while (true) {
            refreshHttpDownloads()
            delay(1200)
        }
    }

    val torrentFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            isBusy = true
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { copyTorrentToPrivateStorage(context, uri) }
                }.onSuccess { file ->
                    TorrentService.addTorrentFile(context, file)
                    message = "Torrent adicionado à fila."
                }.onFailure { error ->
                    message = error.localizedMessage ?: "Não foi possível importar o torrent."
                }
                isBusy = false
            }
        }
    }

    fun startChunkDownload(url: String) {
        runCatching { ChunkedDownloadManager.start(context, url) }
            .onSuccess {
                link = ""
                message = "Download em chunks iniciado. Acompanhe na Progress Grid abaixo."
            }
            .onFailure {
                message = it.localizedMessage ?: "Não foi possível iniciar o download em chunks."
            }
    }

    val chunkStoragePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val url = pendingChunkUrl
            pendingChunkUrl = null
            if (url == null) return@rememberLauncherForActivityResult
            if (granted) {
                startChunkDownload(url)
            } else {
                message = "Sem acesso a arquivos: conceda a permissão de armazenamento " +
                    "(WRITE_EXTERNAL_STORAGE) nas configurações do app para salvar em Downloads no Android 9 ou anterior."
            }
        }

    fun startHttpDownload() {
        val validUrl = runCatching { DownloadInputValidator.httpUrl(link) }
            .onFailure { message = it.localizedMessage ?: "URL inválida." }
            .getOrNull() ?: return
        val legacyStorageNeeded = android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (legacyStorageNeeded) {
            pendingChunkUrl = validUrl
            chunkStoragePermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        startChunkDownload(validUrl)
    }

    fun startClassicHttpDownload() {
        val validUrl = runCatching { DownloadInputValidator.httpUrl(link) }
            .onFailure { message = it.localizedMessage ?: "URL inválida." }
            .getOrNull() ?: return
        val uri = Uri.parse(validUrl)
        runCatching {
            val name = safeDownloadName(uri.lastPathSegment)
            val request = DownloadManager.Request(uri)
                .setTitle(name)
                .setDescription("Download iniciado pelo ErikrafT Multi-tool")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            val id = manager.enqueue(request)
            downloadIds.add(id)
            persistDownloadIds()
            link = ""
            message = "Download clássico iniciado. O Android continuará a transferência em segundo plano."
            refreshHttpDownloads()
        }.onFailure {
            message = it.localizedMessage ?: "Não foi possível iniciar o download."
        }
    }

    fun startMagnetDownload() {
        val validMagnet = runCatching { DownloadInputValidator.magnetUri(magnet) }
            .onFailure { message = it.localizedMessage ?: "Magnet inválido." }
            .getOrNull() ?: return
        runCatching { TorrentService.addMagnet(context, validMagnet) }
            .onSuccess {
                magnet = ""
                message = "Magnet adicionado. O motor BitTorrent ficará ativo em segundo plano."
            }
            .onFailure { message = it.localizedMessage ?: "Não foi possível adicionar o magnet." }
    }

    BlurHeaderBox(
        title = "Downloads",
        onBack = { navController.popBackStack() },
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                top = headerPadding + 12.dp,
                bottom = 40.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Links diretos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Download paralelo por HTTP Range: cada quadrado da Progress Grid representa um chunk de até 8 MB, com streams simultâneos, binding de interface local e watchdog de 20 s.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = link,
                            onValueChange = { link = it.take(4_096) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("URL do arquivo") },
                            singleLine = true,
                        )
                        Button(onClick = { startHttpDownload() }, modifier = Modifier.fillMaxWidth(), enabled = link.isNotBlank()) {
                            Text("Baixar link em chunks")
                        }
                        TextButton(
                            onClick = { startClassicHttpDownload() },
                            enabled = link.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Usar DownloadManager clássico")
                        }
                    }
                }
            }

            item {
                Text("Progress Grid", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            if (chunkedDownloads.isEmpty()) {
                item {
                    Text(
                        "Nenhum download em chunks iniciado nesta sessão.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(chunkedDownloads.values.sortedByDescending { it.id }, key = { "chunk-${it.id}" }) { item ->
                    MaterialCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(item.fileName, fontWeight = FontWeight.SemiBold)
                            Text(
                                when (item.status) {
                                    ChunkedDownloadStatus.PROBING -> "Sondando servidor"
                                    ChunkedDownloadStatus.RUNNING -> "Baixando em chunks"
                                    ChunkedDownloadStatus.COMPLETED -> "Concluído"
                                    ChunkedDownloadStatus.FAILED -> "Falhou"
                                    ChunkedDownloadStatus.CANCELLED -> "Cancelado"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            ChunkProgressGrid(
                                state = item,
                                accent = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (item.localAddresses > 0) {
                                Text(
                                    "${item.localAddresses} interface(s) local(is) detectada(s) para binding.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            item.savedPath?.let { path ->
                                Text(
                                    "Salvo em: $path",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                when (item.status) {
                                    ChunkedDownloadStatus.RUNNING, ChunkedDownloadStatus.PROBING -> {
                                        TextButton(onClick = { ChunkedDownloadManager.cancel(item.id) }) {
                                            Text("Cancelar")
                                        }
                                    }
                                    ChunkedDownloadStatus.FAILED, ChunkedDownloadStatus.CANCELLED -> {
                                        TextButton(onClick = { ChunkedDownloadManager.retry(context, item.id) }) {
                                            Text("Tentar novamente")
                                        }
                                    }
                                    else -> Unit
                                }
                                TextButton(onClick = { ChunkedDownloadManager.remove(item.id) }) {
                                    Text("Remover")
                                }
                            }
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("BitTorrent", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Adicione links magnet ou arquivos .torrent. O motor nativo usa libtorrent4j e salva os dados na pasta privada de downloads do app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = magnet,
                            onValueChange = { magnet = it.take(8_192) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("magnet:?xt=urn:btih:…") },
                            singleLine = true,
                        )
                        Button(onClick = { startMagnetDownload() }, modifier = Modifier.fillMaxWidth(), enabled = magnet.isNotBlank()) {
                            Text("Adicionar magnet")
                        }
                        TextButton(
                            onClick = {
                                torrentFilePicker.launch(arrayOf("application/x-bittorrent", "application/octet-stream"))
                            },
                            enabled = !isBusy,
                        ) {
                            Text("Selecionar arquivo .torrent")
                        }
                    }
                }
            }

            item { Text("Downloads HTTP", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
            if (httpItems.isEmpty()) {
                item { Text("Nenhum download HTTP iniciado nesta instalação.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(httpItems, key = { it.id }) { item ->
                    MaterialCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.title, fontWeight = FontWeight.SemiBold)
                            Text(httpStatus(item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (item.total > 0) {
                                LinearProgressIndicator(
                                    progress = { (item.downloaded.toFloat() / item.total).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text("${formatBytes(item.downloaded)} / ${formatBytes(item.total)}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            item { Text("Downloads BitTorrent", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
            if (torrentItems.isEmpty()) {
                item { Text("Nenhum torrent na fila.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                items(torrentItems, key = { it.id }) { item ->
                    MaterialCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(item.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (item.finished) "Concluído" else if (item.seeding) "Compartilhando" else if (item.paused) "Pausado" else "Baixando · ${item.peers} peers",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth())
                            Text(
                                "${(item.progress * 100).toInt()}% · ${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)} · ↓ ${formatRate(item.downloadRate)} · ↑ ${formatRate(item.uploadRate)}",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = {
                                        if (item.paused) TorrentService.resume(context, item.id)
                                        else TorrentService.pause(context, item.id)
                                    },
                                ) { Text(if (item.paused) "Retomar" else "Pausar") }
                                TextButton(onClick = { TorrentService.remove(context, item.id) }) {
                                    Text("Remover da fila")
                                }
                            }
                        }
                    }
                }
            }
            if (message != null) {
                item { Text(message.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}

private fun copyTorrentToPrivateStorage(context: Context, uri: Uri): File {
    val directory = File(context.filesDir, "torrent-files").apply { mkdirs() }
    val source = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Não foi possível abrir o arquivo selecionado.")
    val displayName = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull().orEmpty()
    val safeName = safeDownloadName(displayName.ifBlank { "torrent-${System.currentTimeMillis()}.torrent" })
    val output = File(directory, "${System.currentTimeMillis()}-$safeName")
    try {
        source.use { input ->
            FileOutputStream(output).use { out ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    DownloadInputValidator.requireTorrentFileSize(total)
                    out.write(buffer, 0, count)
                }
                DownloadInputValidator.requireTorrentFileSize(total)
            }
        }
    } catch (error: Exception) {
        output.delete()
        throw error
    }
    return output
}

private fun safeDownloadName(value: String?): String {
    val name = value.orEmpty()
        .substringAfterLast('/')
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .trim('.', '_')
        .take(120)
    return name.ifBlank { "download-${System.currentTimeMillis()}.bin" }
}

private fun httpStatus(item: HttpDownloadItem): String = when (item.status) {
    DownloadManager.STATUS_PENDING -> "Na fila"
    DownloadManager.STATUS_RUNNING -> "Baixando"
    DownloadManager.STATUS_PAUSED -> "Pausado · motivo ${item.reason}"
    DownloadManager.STATUS_SUCCESSFUL -> "Concluído"
    DownloadManager.STATUS_FAILED -> "Falhou · código ${item.reason}"
    else -> "Status desconhecido"
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(java.util.Locale.getDefault(), "%.1f %s", value, units[index])
}

private fun formatRate(bytesPerSecond: Int): String = formatBytes(bytesPerSecond.toLong()) + "/s"
