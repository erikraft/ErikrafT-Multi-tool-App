package com.erikraft.tool.sstv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.ByteArrayOutputStream


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SstvScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var mode by remember { mutableStateOf(44) }
    var menuExpanded by remember { mutableStateOf(false) }
    var decodedMode by remember { mutableStateOf<String?>(null) }
    var wavFile by remember { mutableStateOf<File?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Choose an image to encode or a PCM WAV file to decode.") }
    var error by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf<List<SstvHistoryEntry>>(emptyList()) }
    var deleteHistoryId by remember { mutableStateOf<String?>(null) }
    var confirmClearHistory by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        history = withContext(Dispatchers.IO) { SstvHistoryStore.load(context) }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && !busy) scope.launch {
            busy = true
            error = null
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    val boundsStream = resolver.openInputStream(uri) ?: error("Could not read image.")
                    boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
                    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid image." }
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 1
                        while (maxOf(
                            bounds.outWidth / inSampleSize,
                            bounds.outHeight / inSampleSize
                        ) > 640) inSampleSize *= 2
                    }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                        ?: error("Could not decode image.")
                }
                image = loaded
                decodedMode = null
                status = "Image ready."
            } catch (failure: Exception) {
                error = failure.message ?: "Could not load image."
            } finally {
                busy = false
            }
        }
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) scope.launch {
            busy = true; error = null
            try {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (total <= MAX_WAV_BYTES) {
                            val read = input.read(buffer, 0, minOf(buffer.size, MAX_WAV_BYTES + 1 - total))
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            total += read
                        }
                        require(total <= MAX_WAV_BYTES) { "WAV file exceeds the 50 MB offline decoding limit." }
                        output.toByteArray()
                    } ?: error("Could not read WAV file.")
                }
                val decoded = withContext(Dispatchers.Default) { NativeSstvCodec.decode(bytes) }
                image = decoded.first
                decodedMode = decoded.second
                status = "Decoded " + decoded.second + "."
                history = withContext(Dispatchers.IO) {
                    SstvHistoryStore.add(context, "Decode", decoded.second, "WAV recebido")
                    SstvHistoryStore.load(context)
                }
            } catch (failure: Exception) {
                error = failure.message ?: "Decode failed."
            } finally {
                busy = false
            }
        }
    }
    val saveWav = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val file = wavFile
        if (uri != null && file != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        file.inputStream().use { it.copyTo(output) }
                    } ?: error("Could not save WAV.")
                }
            }.onSuccess { status = "WAV exported." }.onFailure { error = it.message ?: "Export failed." }
        }
    }
    fun stopPlayer() {
        player?.runCatching { stop(); release() }
        player = null
    }
    DisposableEffect(Unit) { onDispose { stopPlayer() } }
    BackHandler { navController.popBackStack() }

    BlurHeaderBox(title = "SSTV", onBack = { navController.popBackStack() }) { headerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 140.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Native offline SSTV", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Native Android encoder and decoder. Encode images to Martin 1 / Martin 2 audio and decode matching PCM WAV transmissions. All processing stays on-device; no WebView or network access.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { imagePicker.launch("image/*") }, enabled = !busy) {
                                Icon(Icons.Default.Image, null); Text(" Image")
                            }
                            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/wav", "audio/x-wav")) }, enabled = !busy) {
                                Icon(Icons.Default.AudioFile, null); Text(" Decode WAV")
                            }
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Encoder", style = MaterialTheme.typography.titleMedium)
                        ExposedDropdownMenuBox(expanded = menuExpanded, onExpandedChange = { menuExpanded = it }) {
                            OutlinedTextField(
                                value = if (mode == 44) "Martin 1" else "Martin 2",
                                onValueChange = {}, readOnly = true,
                                label = { Text("Transmission mode") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = menuExpanded) },
                                modifier = Modifier.menuAnchor().fillMaxWidth(),
                            )
                            ExposedDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(text = { Text("Martin 1") }, onClick = { mode = 44; menuExpanded = false })
                                DropdownMenuItem(text = { Text("Martin 2") }, onClick = { mode = 40; menuExpanded = false })
                            }
                        }
                        Button(
                            onClick = {
                                val source = image ?: return@Button
                                val selectedMode = mode
                                busy = true; error = null
                                scope.launch {
                                    runCatching {
                                        val data = withContext(Dispatchers.Default) { NativeSstvCodec.encode(source, selectedMode) }
                                        withContext(Dispatchers.IO) {
                                            File(context.cacheDir, "sstv-" + System.currentTimeMillis() + ".wav").apply { writeBytes(data) }
                                        }
                                    }.onSuccess {
                                        wavFile = it
                                        val modeLabel = if (selectedMode == 44) "Martin 1" else "Martin 2"
                                        status = "Encoded " + modeLabel + " WAV (" + it.length() / 1024 + " KB)."
                                        runCatching {
                                            withContext(Dispatchers.IO) {
                                                SstvHistoryStore.add(context, "Encode", modeLabel, "WAV ${it.length() / 1024} KB")
                                                SstvHistoryStore.load(context)
                                            }
                                        }.onSuccess {
                                            history = it
                                        }.onFailure {
                                            error = it.message ?: "Could not save SSTV history."
                                        }
                                    }.onFailure { error = it.message ?: "Encoding failed." }
                                    busy = false
                                }
                            },
                            enabled = image != null && !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Icon(Icons.Default.AudioFile, null); Text(" Encode to WAV") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val file = wavFile ?: return@OutlinedButton
                                    stopPlayer()
                                    player = MediaPlayer().apply {
                                        setDataSource(file.absolutePath)
                                        setOnCompletionListener { stopPlayer() }
                                        prepare(); start()
                                    }
                                },
                                enabled = wavFile != null && !busy,
                            ) { Icon(Icons.Default.PlayArrow, null); Text(" Play") }
                            OutlinedButton(onClick = { stopPlayer() }, enabled = player != null) {
                                Icon(Icons.Default.Stop, null); Text(" Stop")
                            }
                            OutlinedButton(onClick = { saveWav.launch("erikraft-sstv.wav") }, enabled = wavFile != null && !busy) {
                                Icon(Icons.Default.Download, null); Text(" Export")
                            }
                        }
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Decoded image", style = MaterialTheme.typography.titleMedium)
                        image?.let {
                            Image(it.asImageBitmap(), "SSTV image", Modifier.fillMaxWidth().heightIn(max = 360.dp), contentScale = ContentScale.Fit)
                        } ?: Text("No image selected.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        decodedMode?.let { Text("Detected mode: " + it, style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }
            if (history.isNotEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text("Histórico SSTV", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                OutlinedButton(onClick = { confirmClearHistory = true }) {
                                    Icon(Icons.Default.DeleteSweep, null); Text(" Limpar")
                                }
                            }
                        }
                    }
                }
                items(history, key = { it.id }) { entry ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${entry.action} · ${entry.mode}", style = MaterialTheme.typography.bodyMedium)
                                Text(entry.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(entry.createdAtMillis)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { deleteHistoryId = entry.id }) { Icon(Icons.Default.Delete, contentDescription = "Remover do histórico") }
                        }
                    }
                }
            }
            item {
                Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (busy) Text("Processing locally…", color = MaterialTheme.colorScheme.primary)
            }
        }
    }

    if (confirmClearHistory) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Apagar histórico SSTV?") },
            text = { Text("Todas as operações SSTV salvas serão removidas. Essa ação não pode ser desfeita.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        confirmClearHistory = false
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) { SstvHistoryStore.clear(context) }
                            }.onSuccess { history = emptyList() }
                                .onFailure { error = it.message ?: "Could not clear SSTV history." }
                        }
                    },
                ) { Text("Apagar tudo") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmClearHistory = false }) { Text("Cancelar") }
            },
        )
    }

    deleteHistoryId?.let { id ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleteHistoryId = null },
            title = { Text("Remover registro?") },
            text = { Text("Este registro será removido do histórico SSTV.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        deleteHistoryId = null
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    SstvHistoryStore.delete(context, id)
                                    SstvHistoryStore.load(context)
                                }
                            }.onSuccess { history = it }
                                .onFailure { error = it.message ?: "Could not remove SSTV history entry." }
                        }
                    },
                ) { Text("Remover") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { deleteHistoryId = null }) { Text("Cancelar") }
            },
        )
    }

}