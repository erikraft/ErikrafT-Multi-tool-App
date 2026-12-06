package com.erikraft.tool.network.ethdos

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

private data class WiredIface(val name: String, val mac: String, val ipv4: String)

private fun wiredInterfaces(): List<WiredIface> = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && it.hardwareAddress != null }
        .map { iface ->
            val ipv4 = iface.inetAddresses.toList()
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                ?.hostAddress.orEmpty()
            WiredIface(
                name = iface.name,
                mac = iface.hardwareAddress.joinToString(":") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) },
                ipv4 = ipv4.substringBefore('%'),
            )
        }
        .sortedBy { iface -> if (iface.name.startsWith("eth") || iface.name.startsWith("usb")) 0 else 1 }
}.getOrDefault(emptyList())

@Composable
fun EthernetDosScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }
    val interfaces = remember { wiredInterfaces() }

    var mode by remember { mutableStateOf(EthernetDosMode.DHCP_STARVATION) }
    var iface by remember { mutableStateOf(interfaces.firstOrNull()?.name ?: "eth0") }
    var sourceMac by remember { mutableStateOf(interfaces.firstOrNull()?.mac.orEmpty()) }
    var sourceIp by remember { mutableStateOf(interfaces.firstOrNull()?.ipv4.orEmpty()) }
    var prefix by remember { mutableStateOf("24") }
    var targetIp by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("500") }
    var duration by remember { mutableStateOf("30") }
    var payload by remember { mutableStateOf("1500") }
    var dryRun by remember { mutableStateOf(false) }
    var rootAvailable by remember { mutableStateOf<Boolean?>(null) }
    var helper by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(DosStats()) }
    var engine by remember { mutableStateOf<EthernetDosEngine?>(null) }
    var running by remember { mutableStateOf(false) }
    var capturePath by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            rootAvailable = RootPacketSink.isRootAvailable()
            helper = RootPacketSink.helperPath(context)?.absolutePath
        }
    }

    DisposableEffect(Unit) {
        onDispose { engine?.stop() }
    }

    fun start() {
        if (busy || running) return
        val config = EthernetDosConfig(
            mode = mode,
            iface = iface.trim(),
            sourceMac = sourceMac.trim(),
            sourceIp = sourceIp.trim(),
            prefixLength = prefix.toIntOrNull() ?: 24,
            targetIp = targetIp.trim(),
            ratePerSecond = rate.toIntOrNull() ?: 0,
            durationSeconds = duration.toIntOrNull() ?: 0,
            payloadBytes = payload.toIntOrNull() ?: 0,
        )
        val errors = config.validationErrors()
        if (errors.isNotEmpty()) {
            error = errors.joinToString("\n")
            status = null
            return
        }
        busy = true
        error = null
        status = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val sink = if (dryRun) {
                        val directory = File(context.filesDir, "captures").apply { mkdirs() }
                        val file = File(directory, "ethdos-${System.currentTimeMillis()}.pcap")
                        capturePath = file.absolutePath
                        PcapFileSink(file)
                    } else {
                        RootPacketSink(context, config.iface).also { it.start() }
                    }
                    val created = EthernetDosEngine(
                        config = config,
                        sink = sink,
                        listener = { snapshot ->
                            main.post {
                                stats = snapshot
                                running = !snapshot.finished
                            }
                        },
                    )
                    created.start()
                    created
                }
            }
            result.onSuccess {
                engine = it
                running = true
                status = context.getString(R.string.ethdos_running)
            }.onFailure {
                error = it.localizedMessage ?: it.javaClass.simpleName
            }
            busy = false
        }
    }

    fun stop() {
        val current = engine ?: return
        busy = true
        scope.launch {
            withContext(Dispatchers.IO) { current.stop() }
            engine = null
            running = false
            status = context.getString(R.string.ethdos_stopped)
            busy = false
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.ethdos_title),
        onBack = { navController.popBackStack() },
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.ethdos_mode), fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EthernetDosMode.entries.forEach { candidate ->
                            FilterChip(
                                selected = mode == candidate,
                                onClick = { mode = candidate },
                                label = { Text(stringResource(candidate.labelRes())) },
                            )
                        }
                    }
                    Text(
                        stringResource(mode.descriptionRes()),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (interfaces.isNotEmpty()) {
                        Text(
                            stringResource(R.string.ethdos_detected, interfaces.joinToString { "${it.name} ${it.ipv4}" }),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    OutlinedTextField(
                        value = iface,
                        onValueChange = { value ->
                            iface = value.take(16)
                            interfaces.firstOrNull { it.name == value }?.let { match ->
                                if (sourceMac.isBlank()) sourceMac = match.mac
                                if (sourceIp.isBlank()) sourceIp = match.ipv4
                            }
                        },
                        label = { Text(stringResource(R.string.ethdos_iface)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = rate,
                            onValueChange = { rate = it.take(5).filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.ethdos_rate)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = duration,
                            onValueChange = { duration = it.take(4).filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.ethdos_duration)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (mode == EthernetDosMode.ARP_FLOOD || mode == EthernetDosMode.VLAN_HOP || mode == EthernetDosMode.LLDP_FLOOD) {
                        OutlinedTextField(
                            value = sourceMac,
                            onValueChange = { sourceMac = it.take(17) },
                            label = { Text(stringResource(R.string.ethdos_source_mac)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (mode == EthernetDosMode.ARP_FLOOD || mode == EthernetDosMode.VLAN_HOP) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = sourceIp,
                                onValueChange = { sourceIp = it.take(15) },
                                label = { Text(stringResource(R.string.ethdos_source_ip)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(2f),
                            )
                            OutlinedTextField(
                                value = prefix,
                                onValueChange = { prefix = it.take(2).filter(Char::isDigit) },
                                label = { Text(stringResource(R.string.ethdos_prefix)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        OutlinedTextField(
                            value = targetIp,
                            onValueChange = { targetIp = it.take(15) },
                            label = { Text(stringResource(R.string.ethdos_target)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (mode == EthernetDosMode.MAC_FLOOD) {
                        OutlinedTextField(
                            value = payload,
                            onValueChange = { payload = it.take(4).filter(Char::isDigit) },
                            label = { Text(stringResource(R.string.ethdos_payload)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.ethdos_dry_run), fontWeight = FontWeight.Medium)
                            Text(
                                stringResource(R.string.ethdos_dry_run_body),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(checked = dryRun, onCheckedChange = { dryRun = it })
                    }
                    Text(
                        when (rootAvailable) {
                            true -> stringResource(R.string.ethdos_root_ok)
                            false -> stringResource(R.string.ethdos_root_missing)
                            null -> stringResource(R.string.ethdos_root_checking)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    helper?.let {
                        Text(stringResource(R.string.ethdos_helper_path, it), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = ::start,
                    enabled = !busy && !running,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.ethdos_start)) }
                OutlinedButton(
                    onClick = ::stop,
                    enabled = !busy && running,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.ethdos_stop)) }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.ethdos_stats), fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.ethdos_stat_sent, stats.sent))
                    Text(stringResource(R.string.ethdos_stat_failed, stats.failed))
                    Text(stringResource(R.string.ethdos_stat_bytes, stats.bytes))
                    Text(stringResource(R.string.ethdos_stat_rate, stats.ratePerSecond))
                    Text(stringResource(R.string.ethdos_stat_elapsed, stats.elapsedMs / 1_000))
                    stats.lastError?.let { Text(stringResource(R.string.ethdos_stat_error, it)) }
                    capturePath?.let { Text(stringResource(R.string.ethdos_capture_path, it)) }
                }
            }

            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Text(
                stringResource(R.string.ethdos_note),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun EthernetDosMode.labelRes(): Int = when (this) {
    EthernetDosMode.DHCP_STARVATION -> R.string.ethdos_mode_dhcp
    EthernetDosMode.ARP_FLOOD -> R.string.ethdos_mode_arp
    EthernetDosMode.MAC_FLOOD -> R.string.ethdos_mode_mac
    EthernetDosMode.STP_FLOOD -> R.string.ethdos_mode_stp
    EthernetDosMode.LLDP_FLOOD -> R.string.ethdos_mode_lldp
    EthernetDosMode.VLAN_HOP -> R.string.ethdos_mode_vlan
}

private fun EthernetDosMode.descriptionRes(): Int = when (this) {
    EthernetDosMode.DHCP_STARVATION -> R.string.ethdos_mode_dhcp_body
    EthernetDosMode.ARP_FLOOD -> R.string.ethdos_mode_arp_body
    EthernetDosMode.MAC_FLOOD -> R.string.ethdos_mode_mac_body
    EthernetDosMode.STP_FLOOD -> R.string.ethdos_mode_stp_body
    EthernetDosMode.LLDP_FLOOD -> R.string.ethdos_mode_lldp_body
    EthernetDosMode.VLAN_HOP -> R.string.ethdos_mode_vlan_body
}
