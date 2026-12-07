package com.erikraft.tool.vulnerabilities

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NfcAdapter
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val NeonCyan = Color(0xFF00F0FF)
private val NeonMagenta = Color(0xFFFF2BD6)
private val NeonGreen = Color(0xFF39FF14)
private val MutedGrey = Color(0xFF5A6169)
private val DeepPanel = Color(0xFF0B0F14)

/**
 * Vulnerabilities lab: Android Beam (CVE-2019-2114) and Quick Share (CVE-2024-10668 /
 * CVE-2024-38272) probes with runtime compatibility gates and a live log.
 */
@Composable
fun VulnerabilitiesScreen(navController: NavController) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val logLines = remember { mutableStateListOf<String>() }
    var payload by remember {
        mutableStateOf("Dolphy Vulnerabilities Lab · Android Beam payload · ${System.currentTimeMillis()}")
    }
    val scrollState = rememberScrollState()

    fun log(line: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        logLines += "[$stamp] $line"
        if (logLines.size > 200) logLines.removeAt(0)
    }

    var compat by remember { mutableStateOf(currentCompat(context)) }
    val nfc = compat.nfc
    val bluetooth = compat.bluetooth
    val wifiDirect = compat.wifiDirect
    val beam = compat.beam
    val quickShare = compat.quickShare

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) compat = currentCompat(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                compat = currentCompat(context)
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    LaunchedEffect(Unit) {
        log("Scanner de vulnerabilidades iniciado.")
        log("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT} · ${Build.MANUFACTURER} ${Build.MODEL}")
        log("NFC: ${if (nfc.supported) "disponível" else "indisponível"} — ${nfc.reason}")
        log("Bluetooth: ${if (bluetooth.supported) "disponível" else "indisponível"} — ${bluetooth.reason}")
        log("Wi-Fi Direct: ${if (wifiDirect.supported) "disponível" else "indisponível"} — ${wifiDirect.reason}")
        log("Android Beam: ${if (beam.supported) "disponível" else "indisponível"} — ${beam.reason}")
        log("Quick Share: ${if (quickShare.supported) "disponível" else "indisponível"} — ${quickShare.reason}")
    }

    DisposableEffect(activity) {
        onDispose {
            activity?.let { NfcBeamManager.disableBeam(it) { } }
        }
    }

    LaunchedEffect(logLines.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    BlurHeaderBox(
        title = "Vulnerabilidades",
        onBack = { navController.popBackStack() },
        accentColor = NeonCyan,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCardVector(
                    modifier = Modifier.fillMaxWidth(),
                    accent = NeonCyan,
                    title = "Compatibilidade em tempo real",
                    subtitle = "Sondagem feita no aparelho. Recursos ausentes são bloqueados, nunca simulados.",
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        CompatBadge("NFC", nfc.supported, Modifier.weight(1f))
                        CompatBadge("Bluetooth", bluetooth.supported, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        CompatBadge("Wi-Fi Direct", wifiDirect.supported, Modifier.weight(1f))
                        CompatBadge("Beam", beam.supported, Modifier.weight(1f))
                    }
                }
            }

            item {
                MaterialCardVector(
                    modifier = Modifier.fillMaxWidth(),
                    accent = NeonMagenta,
                    title = "Android Beam",
                    subtitle = "CVE-2019-2114 · empurra um NDEF para o aparelho próximo. Exige NFC e Android 9 ou anterior.",
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Nfc, null, tint = NeonMagenta, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (beam.supported) "Hardware compatível" else "Indisponível neste aparelho",
                            color = if (beam.supported) NeonGreen else MutedGrey,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it.take(1_024) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Payload NDEF") },
                        minLines = 2,
                    )
                    Spacer(Modifier.height(8.dp))
                    CompatActionButton(
                        supported = beam.supported,
                        enabled = payload.isNotBlank() && activity != null,
                        label = "Armar Beam",
                        unsupportedLabel = "Indisponível",
                        accent = NeonMagenta,
                        onClick = {
                            val host = activity
                            if (host == null) {
                                toast("Activity indisponível.")
                                return@CompatActionButton
                            }
                            scope.launch {
                                NfcBeamManager.enableBeam(host, payload, ::log)
                            }
                        },
                        onUnsupported = {
                            toast("Android Beam indisponível: ${beam.reason}")
                            log("Beam bloqueado: ${beam.reason}")
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                activity?.let { NfcBeamManager.disableBeam(it, ::log) }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        ) { Text("Desarmar") }
                        Button(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonCyan.copy(alpha = 0.16f),
                                contentColor = NeonCyan,
                            ),
                        ) { Text("Sondar NFC (indisponível)") }
                    }
                }
            }

            item {
                MaterialCardVector(
                    modifier = Modifier.fillMaxWidth(),
                    accent = NeonCyan,
                    title = "Quick Share",
                    subtitle = "CVE-2024-10668 / CVE-2024-38272 · tenta empurrar o payload pelos canais Nearby/Quick Share e registra cada alvo.",
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Share, null, tint = NeonCyan, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                if (quickShare.supported) "Canal de transferência disponível" else "Indisponível neste aparelho",
                                color = if (quickShare.supported) NeonGreen else MutedGrey,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                quickShare.reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CompatActionButton(
                        supported = quickShare.supported,
                        enabled = activity != null,
                        label = "Forçar envio Quick Share",
                        unsupportedLabel = "Indisponível",
                        accent = NeonCyan,
                        onClick = {
                            val host = activity
                            if (host == null) {
                                toast("Activity indisponível.")
                                return@CompatActionButton
                            }
                            scope.launch {
                                log("Iniciando envio forçado Quick Share…")
                                QuickShareManager.forceSend(host, payload, ::log)
                            }
                        },
                        onUnsupported = {
                            toast("Quick Share indisponível: ${quickShare.reason}")
                            log("Quick Share bloqueado: ${quickShare.reason}")
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Bluetooth, null, tint = NeonCyan, modifier = Modifier.size(20.dp))
                        Text(
                            "Bluetooth: ${if (bluetooth.supported) "ativo" else "inativo"} · Wi-Fi Direct: ${if (wifiDirect.supported) "ok" else "ausente"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = NeonCyan, contentPadding = 0.dp) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DeepPanel)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(NeonGreen, CircleShape),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "LOG EM TEMPO REAL",
                                color = NeonCyan,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Black,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${logLines.size} eventos",
                                color = MutedGrey,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp)
                                .background(DeepPanel)
                                .padding(12.dp)
                                .verticalScroll(scrollState),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            if (logLines.isEmpty()) {
                                Text(
                                    "Aguardando eventos…",
                                    color = MutedGrey,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            logLines.forEach { line ->
                                Text(
                                    line,
                                    color = if (line.contains("indisponível", true) || line.contains("bloqueado", true)) {
                                        NeonMagenta
                                    } else {
                                        NeonGreen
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

@Composable
private fun MaterialCardVector(
    modifier: Modifier,
    accent: Color,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .background(DeepPanel, RoundedCornerShape(16.dp))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = accent, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF9AA4AE),
            )
            content()
        }
    }
}

@Composable
private fun CompatBadge(label: String, supported: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(
                if (supported) NeonGreen.copy(alpha = 0.12f) else MutedGrey.copy(alpha = 0.18f),
                RoundedCornerShape(10.dp),
            )
            .border(
                1.dp,
                if (supported) NeonGreen.copy(alpha = 0.6f) else MutedGrey.copy(alpha = 0.6f),
                RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Column {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = if (supported) NeonGreen else MutedGrey,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (supported) "Disponível" else "Indisponível",
                style = MaterialTheme.typography.labelSmall,
                color = if (supported) NeonGreen else MutedGrey,
            )
        }
    }
}

@Composable
private fun CompatActionButton(
    supported: Boolean,
    enabled: Boolean,
    label: String,
    unsupportedLabel: String,
    accent: Color,
    onClick: () -> Unit,
    onUnsupported: () -> Unit,
) {
    if (supported) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = accent,
                contentColor = Color.Black,
                disabledContainerColor = accent.copy(alpha = 0.3f),
                disabledContentColor = Color.Black.copy(alpha = 0.5f),
            ),
        ) { Text(label, fontWeight = FontWeight.Bold) }
    } else {
        // Kept clickable on purpose so the tap can explain why the action is unavailable.
        Button(
            onClick = onUnsupported,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MutedGrey,
                contentColor = Color(0xFFB8BEC4),
            ),
        ) { Text(unsupportedLabel, fontWeight = FontWeight.Bold) }
    }
}

private data class CompatSnapshot(
    val nfc: CompatStatus,
    val bluetooth: CompatStatus,
    val wifiDirect: CompatStatus,
    val beam: CompatStatus,
    val quickShare: CompatStatus,
)

private fun currentCompat(context: Context): CompatSnapshot = CompatSnapshot(
    nfc = DeviceCompatChecker.nfc(context),
    bluetooth = DeviceCompatChecker.bluetooth(context),
    wifiDirect = DeviceCompatChecker.wifiDirect(context),
    beam = DeviceCompatChecker.androidBeam(context),
    quickShare = DeviceCompatChecker.quickShare(context),
)
