package com.erikraft.tool.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialButton
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R

private data class EthernetStatus(
    val interfaceName: String?,
    val addresses: List<String>,
    val gateways: List<String>,
    val dnsServers: List<String>,
    val hasInternet: Boolean,
)

@Composable
fun EthernetStatusScreen(navController: NavController) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    var refreshKey by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf(readEthernetStatus(context)) }

    androidx.compose.runtime.LaunchedEffect(refreshKey) {
        status = readEthernetStatus(context)
    }

    BlurHeaderBox(
        title = stringResource(R.string.ethernet_status_title),
        onBack = { navController.popBackStack() },
        accentColor = accent,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Icon(
                            imageVector = Icons.Default.SettingsEthernet,
                            contentDescription = null,
                            tint = accent,
                        )
                        Text(
                            text = stringResource(
                                if (status == null) R.string.ethernet_status_disconnected
                                else R.string.ethernet_status_connected,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        status?.let { current ->
                            Text(
                                text = stringResource(
                                    if (current.hasInternet) R.string.ethernet_status_internet_available
                                    else R.string.ethernet_status_local_only,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            EthernetDetailRow(
                                stringResource(R.string.ethernet_status_interface),
                                current.interfaceName,
                            )
                            EthernetDetailRow(
                                stringResource(R.string.ethernet_status_ip),
                                current.addresses,
                            )
                            EthernetDetailRow(
                                stringResource(R.string.ethernet_status_gateway),
                                current.gateways,
                            )
                            EthernetDetailRow(
                                stringResource(R.string.ethernet_status_dns),
                                current.dnsServers,
                            )
                        }
                    }
                }
            }
            item {
                MaterialButton(
                    text = stringResource(R.string.ethernet_status_refresh),
                    onClick = { refreshKey++ },
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = accent,
                )
            }
        }
    }
}

@Composable
private fun EthernetDetailRow(label: String, value: String?) {
    EthernetDetailRow(label, listOfNotNull(value))
}

@Composable
private fun EthernetDetailRow(label: String, values: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            values.takeIf { it.isNotEmpty() }?.joinToString() ?: stringResource(R.string.ethernet_status_unavailable),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun readEthernetStatus(context: Context): EthernetStatus? {
    val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    val ethernetNetworks = connectivityManager.allNetworks.filter { network ->
        connectivityManager.getNetworkCapabilities(network)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
    }
    val network: Network = ethernetNetworks.firstOrNull { it == connectivityManager.activeNetwork }
        ?: ethernetNetworks.firstOrNull()
        ?: return null
    val linkProperties = connectivityManager.getLinkProperties(network) ?: return null
    val capabilities = connectivityManager.getNetworkCapabilities(network)

    return EthernetStatus(
        interfaceName = linkProperties.interfaceName,
        addresses = linkProperties.linkAddresses.map {
            "${it.address.hostAddress}/${it.prefixLength}"
        },
        gateways = linkProperties.routes
            .filter { it.isDefaultRoute }
            .mapNotNull { it.gateway?.hostAddress },
        dnsServers = linkProperties.dnsServers.mapNotNull { it.hostAddress },
        hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
    )
}
