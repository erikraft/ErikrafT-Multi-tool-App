package com.erikraft.tool.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialButton
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Locale

private data class EthernetDiagnosticsSnapshot(
    val network: Network,
    val interfaceName: String,
    val addresses: List<String>,
    val gateway: String?,
    val dnsServers: List<String>,
    val mtu: Int?,
)

private data class EthernetTrafficRate(
    val receiveBytesPerSecond: Long,
    val transmitBytesPerSecond: Long,
)

private data class TcpProbeResult(
    val address: String,
    val elapsedMillis: Long,
)

@Composable
fun EthernetDiagnosticsScreen(navController: NavController) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()

    var refreshKey by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<EthernetDiagnosticsSnapshot?>(null) }
    var hostInput by rememberSaveable { mutableStateOf("example.com") }
    var portInput by rememberSaveable { mutableStateOf("443") }
    var isBusy by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf<String?>(null) }
    var trafficMessage by remember { mutableStateOf<String?>(null) }
    var arpEntries by remember { mutableStateOf<List<ArpCacheEntry>>(emptyList()) }
    var arpLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(refreshKey) {
        snapshot = withContext(Dispatchers.IO) { readEthernetDiagnosticsSnapshot(context) }
        resultMessage = null
        trafficMessage = null
        arpEntries = emptyList()
        arpLoaded = false
    }

    fun resolveDns() {
        val current = snapshot
        if (current == null) {
            resultMessage = context.getString(R.string.ethernet_tools_no_adapter)
            return
        }
        val host = normalizeEthernetHost(hostInput)
        if (host == null) {
            resultMessage = context.getString(R.string.ethernet_tools_invalid_host)
            return
        }
        if (isBusy) return

        isBusy = true
        scope.launch {
            try {
                val addresses = withTimeout(6_000L) {
                    withContext(Dispatchers.IO) {
                        current.network.getAllByName(host)
                            .mapNotNull { it.hostAddress }
                            .distinct()
                    }
                }
                resultMessage = if (addresses.isEmpty()) {
                    context.getString(R.string.ethernet_tools_dns_failure, host)
                } else {
                    context.getString(
                        R.string.ethernet_tools_dns_success,
                        host,
                        addresses.joinToString(),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                resultMessage = context.getString(
                    R.string.ethernet_tools_dns_failure,
                    error.localizedMessage ?: error.javaClass.simpleName,
                )
            } finally {
                isBusy = false
            }
        }
    }

    fun testTcpConnection() {
        val current = snapshot
        if (current == null) {
            resultMessage = context.getString(R.string.ethernet_tools_no_adapter)
            return
        }
        val host = normalizeEthernetHost(hostInput)
        if (host == null) {
            resultMessage = context.getString(R.string.ethernet_tools_invalid_host)
            return
        }
        val port = parseEthernetPort(portInput)
        if (port == null) {
            resultMessage = context.getString(R.string.ethernet_tools_invalid_port)
            return
        }
        if (isBusy) return

        isBusy = true
        scope.launch {
            try {
                val probe = withTimeout(7_000L) {
                    probeTcpOverEthernet(current.network, host, port)
                }
                resultMessage = context.getString(
                    R.string.ethernet_tools_tcp_success,
                    host,
                    port,
                    probe.elapsedMillis.toInt(),
                    probe.address,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                resultMessage = context.getString(
                    R.string.ethernet_tools_tcp_failure,
                    error.localizedMessage ?: error.javaClass.simpleName,
                )
            } finally {
                isBusy = false
            }
        }
    }

    fun measureTraffic() {
        val current = snapshot
        if (current == null) {
            trafficMessage = context.getString(R.string.ethernet_tools_no_adapter)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            trafficMessage = context.getString(R.string.ethernet_tools_traffic_unsupported)
            return
        }
        if (isBusy) return

        isBusy = true
        scope.launch {
            try {
                val rates = withTimeout(5_000L) {
                    sampleEthernetTraffic(current.interfaceName)
                }
                trafficMessage = rates?.let {
                    context.getString(
                        R.string.ethernet_tools_traffic_result,
                        formatTrafficRate(it.receiveBytesPerSecond),
                        formatTrafficRate(it.transmitBytesPerSecond),
                    )
                } ?: context.getString(R.string.ethernet_tools_traffic_unavailable)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                trafficMessage = context.getString(R.string.ethernet_tools_traffic_unavailable)
            } finally {
                isBusy = false
            }
        }
    }

    fun loadArpCache() {
        val current = snapshot ?: return
        if (isBusy) return

        isBusy = true
        scope.launch {
            try {
                arpEntries = withContext(Dispatchers.IO) {
                    readArpCacheSnapshot(current.interfaceName)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                arpEntries = emptyList()
            } finally {
                arpLoaded = true
                isBusy = false
            }
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.ethernet_tools_title),
        onBack = { navController.popBackStack() },
        accentColor = accent,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.ethernet_tools_interface_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (snapshot == null) {
                            Text(
                                stringResource(R.string.ethernet_tools_no_adapter),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            snapshot?.let { current ->
                                EthernetInfoRow(
                                    stringResource(R.string.ethernet_tools_interface, current.interfaceName),
                                )
                                EthernetInfoRow(
                                    stringResource(
                                        R.string.ethernet_tools_addresses,
                                        current.addresses.takeIf { it.isNotEmpty() }?.joinToString()
                                            ?: context.getString(R.string.ethernet_status_unavailable),
                                    ),
                                )
                                EthernetInfoRow(
                                    stringResource(
                                        R.string.ethernet_tools_gateway,
                                        current.gateway ?: context.getString(R.string.ethernet_status_unavailable),
                                    ),
                                )
                                EthernetInfoRow(
                                    stringResource(
                                        R.string.ethernet_tools_dns_servers,
                                        current.dnsServers.takeIf { it.isNotEmpty() }?.joinToString()
                                            ?: context.getString(R.string.ethernet_status_unavailable),
                                    ),
                                )
                                current.mtu?.let {
                                    EthernetInfoRow(stringResource(R.string.ethernet_tools_mtu, it))
                                }
                            }
                        }
                        MaterialButton(
                            text = stringResource(R.string.ethernet_tools_refresh),
                            onClick = { refreshKey++ },
                            modifier = Modifier.fillMaxWidth(),
                            accentColor = accent,
                        )
                    }
                }
            }

            item {
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.ethernet_tools_checks_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        OutlinedTextField(
                            value = hostInput,
                            onValueChange = { hostInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.ethernet_tools_host_label)) },
                            placeholder = { Text(stringResource(R.string.ethernet_tools_host_hint)) },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { value ->
                                if (value.length <= 5 && value.all { it in '0'..'9' }) {
                                    portInput = value
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.ethernet_tools_port_label)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { resolveDns() },
                                enabled = snapshot != null && !isBusy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.ethernet_tools_dns_button))
                            }
                            Button(
                                onClick = { testTcpConnection() },
                                enabled = snapshot != null && !isBusy,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.ethernet_tools_tcp_button))
                            }
                        }
                        if (isBusy) {
                            Text(
                                stringResource(R.string.ethernet_tools_busy),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        resultMessage?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            item {
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.ethernet_tools_traffic_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.ethernet_tools_traffic_description),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(
                            onClick = { measureTraffic() },
                            enabled = snapshot != null && !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.ethernet_tools_traffic_button))
                        }
                        trafficMessage?.let {
                            Text(it, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            item {
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.ethernet_tools_arp_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.ethernet_tools_arp_description),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(
                            onClick = { loadArpCache() },
                            enabled = snapshot != null && !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.ethernet_tools_arp_button))
                        }
                        if (arpLoaded) {
                            if (arpEntries.isEmpty()) {
                                Text(
                                    stringResource(R.string.ethernet_tools_arp_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                val conflicts = remember(arpEntries) { detectArpConflicts(arpEntries) }
                                Text(
                                    stringResource(R.string.ethernet_tools_arp_count, arpEntries.size),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                if (conflicts.isEmpty()) {
                                    Text(
                                        stringResource(R.string.ethernet_tools_arp_no_conflict),
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                } else {
                                    Text(
                                        stringResource(R.string.ethernet_tools_arp_conflicts, conflicts.size),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        formatArpConflicts(conflicts),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                arpEntries.take(8).forEach { entry ->
                                    Text(
                                        "${entry.address}  ${entry.hardwareAddress}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    stringResource(R.string.ethernet_tools_safety_note),
                    modifier = Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EthernetInfoRow(value: String) {
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

private fun readEthernetDiagnosticsSnapshot(context: Context): EthernetDiagnosticsSnapshot? {
    val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    val ethernetNetworks = connectivityManager.allNetworks.filter { network ->
        connectivityManager.getNetworkCapabilities(network)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
    }
    val network = ethernetNetworks.firstOrNull { it == connectivityManager.activeNetwork }
        ?: ethernetNetworks.firstOrNull()
        ?: return null
    val linkProperties = connectivityManager.getLinkProperties(network) ?: return null
    val interfaceName = linkProperties.interfaceName ?: return null
    val mtu = runCatching { NetworkInterface.getByName(interfaceName)?.mtu }.getOrNull()

    return EthernetDiagnosticsSnapshot(
        network = network,
        interfaceName = interfaceName,
        addresses = linkProperties.linkAddresses.map { "${it.address.hostAddress}/${it.prefixLength}" },
        gateway = linkProperties.routes
            .firstOrNull { it.isDefaultRoute }
            ?.gateway
            ?.hostAddress,
        dnsServers = linkProperties.dnsServers.mapNotNull { it.hostAddress },
        mtu = mtu,
    )
}

private suspend fun probeTcpOverEthernet(
    network: Network,
    host: String,
    port: Int,
): TcpProbeResult = withContext(Dispatchers.IO) {
    val address = network.getAllByName(host).firstOrNull()
        ?: throw IOException("DNS returned no address for $host")
    val socket = network.socketFactory.createSocket()
    try {
        val startedAt = SystemClock.elapsedRealtime()
        socket.connect(InetSocketAddress(address, port), 4_000)
        TcpProbeResult(
            address = address.hostAddress ?: address.toString(),
            elapsedMillis = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L),
        )
    } finally {
        socket.close()
    }
}

@Suppress("NewApi")
private suspend fun sampleEthernetTraffic(interfaceName: String): EthernetTrafficRate? =
    withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@withContext null

        val receiveBefore = TrafficStats.getRxBytes(interfaceName)
        val transmitBefore = TrafficStats.getTxBytes(interfaceName)
        if (receiveBefore == TrafficStats.UNSUPPORTED.toLong() || transmitBefore == TrafficStats.UNSUPPORTED.toLong()) {
            return@withContext null
        }

        val startedAt = SystemClock.elapsedRealtime()
        delay(2_000L)
        val elapsed = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(1L)
        val receiveAfter = TrafficStats.getRxBytes(interfaceName)
        val transmitAfter = TrafficStats.getTxBytes(interfaceName)
        if (receiveAfter == TrafficStats.UNSUPPORTED.toLong() || transmitAfter == TrafficStats.UNSUPPORTED.toLong()) {
            return@withContext null
        }

        EthernetTrafficRate(
            receiveBytesPerSecond = ((receiveAfter - receiveBefore).coerceAtLeast(0L) * 1_000L) / elapsed,
            transmitBytesPerSecond = ((transmitAfter - transmitBefore).coerceAtLeast(0L) * 1_000L) / elapsed,
        )
    }

private fun formatTrafficRate(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1_048_576L ->
        String.format(Locale.getDefault(), "%.1f MB/s", bytesPerSecond / 1_048_576.0)
    bytesPerSecond >= 1_024L ->
        String.format(Locale.getDefault(), "%.1f KB/s", bytesPerSecond / 1_024.0)
    else -> "$bytesPerSecond B/s"
}
