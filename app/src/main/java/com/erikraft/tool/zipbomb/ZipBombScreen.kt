package com.erikraft.tool.zipbomb

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BombAmber = Color(0xFFFFB020)
private val BombRed = Color(0xFFFF3B30)
private val LogBackground = Color(0xFF0B0F14)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZipBombScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logs = remember { mutableStateListOf<String>() }
    val logScroll = rememberScrollState()
    var selected by remember { mutableStateOf(ZipGenerator.presets.first()) }
    var generating by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var progressLabel by remember { mutableStateOf("") }
    var savedPath by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var runToken by remember { mutableStateOf(0L) }
    var pendingPreset by remember { mutableStateOf<ZipPreset?>(null) }

    fun log(message: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        logs += "[$stamp] $message"
        if (logs.size > 250) logs.removeAt(0)
    }

    LaunchedEffect(Unit) {
        log("Gerador de Zip Bomb pronto.")
        log("Presets físicos até ${ZipGenerator.formatBytes(BigInteger.valueOf(ZipGenerator.REAL_LIMIT_BYTES))}; acima disso a amostra é demonstrativa.")
    }

    LaunchedEffect(logs.size) {
        logScroll.animateScrollTo(logScroll.maxValue)
    }

    fun runGeneration(preset: ZipPreset) {
        if (generating) return
        val token = runToken + 1
        runToken = token
        generating = true
        progress = 0f
        progressLabel = ""
        savedPath = null
        log("Iniciando preset ${preset.title} (${preset.targetLabel})…")
        job = scope.launch {
            try {
                val result = ZipGenerator.generate(
                    context = context,
                    preset = preset,
                    onLog = { message -> if (token == runToken) log(message) },
                    onProgress = { written, total, fraction ->
                        if (token == runToken) {
                            progress = fraction.coerceIn(0f, 1f)
                            progressLabel = if (total > 0) {
                                "${ZipGenerator.formatBytes(BigInteger.valueOf(written))} / ${ZipGenerator.formatBytes(BigInteger.valueOf(total))}"
                            } else {
                                ""
                            }
                        }
                    },
                )
                if (token == runToken) {
                    result.onSuccess { archive ->
                        savedPath = archive.displayPath
                        log("Concluído: ${archive.displayName}")
                        progress = 1f
                    }.onFailure { error ->
                        log("Falha: ${error.localizedMessage ?: error.javaClass.simpleName}")
                    }
                }
            } finally {
                // Keep the screen busy until this run finishes, cancelled or not.
                if (token == runToken) generating = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val preset = pendingPreset
        pendingPreset = null
        if (preset == null) return@rememberLauncherForActivityResult
        if (granted) {
            runGeneration(preset)
        } else {
            log("Permissão de armazenamento negada: salvar em Downloads exige acesso no Android 9 ou anterior.")
        }
    }

    fun start() {
        if (generating) return
        val preset = selected
        val legacyStorageNeeded = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        if (legacyStorageNeeded) {
            pendingPreset = preset
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        runGeneration(preset)
    }

    fun cancel() {
        if (!generating) return
        log("Cancelando geração…")
        job?.cancel()
        // `generating` stays true; the cancelled run's finally clears it once it has stopped.
    }

    BlurHeaderBox(
        title = "Zip Bomb",
        onBack = { navController.popBackStack() },
        accentColor = BombAmber,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = BombRed) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null, tint = BombRed, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Use apenas em ambiente controlado",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = BombRed,
                            )
                        }
                        Text(
                            "Um zip bomb pode esgotar disco, memória e tempo de CPU ao ser extraído. Nunca abra o arquivo gerado em um dispositivo de uso pessoal. Os arquivos são salvos em Downloads/DolphyZipBombs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = BombAmber) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Bolt, null, tint = BombAmber, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Tamanhos predefinidos",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            ZipGenerator.presets.forEach { preset ->
                                FilterChip(
                                    selected = selected.id == preset.id,
                                    enabled = !generating,
                                    onClick = { selected = preset },
                                    label = {
                                        Text("${preset.title} · ${preset.targetLabel}")
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = BombAmber) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            selected.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Black,
                            color = BombAmber,
                        )
                        Text(
                            "Alvo de expansão: ${selected.targetLabel}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            if (selected.isRealGeneration) {
                                "Modo real: o ZIP será gravado com uma entrada DEFLATE que expande para o tamanho exato."
                            } else {
                                "Modo demonstrativo: acima do limite físico o app grava uma amostra aninhada pequena e registra a expansão teórica no log e no plano interno."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (generating) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                                color = BombAmber,
                            )
                            Text(
                                progressLabel.ifBlank { "Preparando…" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = { cancel() }, modifier = Modifier.fillMaxWidth()) {
                                Text("Cancelar")
                            }
                        } else {
                            Button(
                                onClick = { start() },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = BombAmber,
                                    contentColor = Color.Black,
                                ),
                            ) {
                                Icon(Icons.Default.Download, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Gerar e salvar", fontWeight = FontWeight.Bold)
                            }
                        }
                        savedPath?.let { path ->
                            Text(
                                "Salvo em: $path",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF39FF14),
                            )
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = BombAmber, contentPadding = 0.dp) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(LogBackground)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(if (generating) BombAmber else Color(0xFF39FF14), CircleShape),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "STATUS DA GERAÇÃO",
                                color = BombAmber,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${logs.size} eventos",
                                color = Color(0xFF5A6169),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .background(LogBackground)
                                .padding(12.dp)
                                .verticalScroll(logScroll),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            if (logs.isEmpty()) {
                                Text(
                                    "Aguardando…",
                                    color = Color(0xFF5A6169),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            logs.forEach { line ->
                                Text(
                                    line,
                                    color = if (line.contains("Falha", true) || line.contains("cancelada", true)) {
                                        BombRed
                                    } else {
                                        Color(0xFF9AE6B4)
                                    },
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
