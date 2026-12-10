package com.erikraft.tool.network

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

private val portalPages = listOf("free_wifi", "network_audit", "system_update")

@Composable
fun CaptivePortalLabScreen(navController: NavController) {
    val context = LocalContext.current
    var page by remember { mutableStateOf(portalPages.first()) }
    var activePage by remember { mutableStateOf<String?>(null) }
    var server by remember { mutableStateOf<CaptivePortalServer?>(null) }
    var addresses by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        addresses = localIpv4Addresses()
        onDispose {
            runCatching { server?.stop() }
            server = null
        }
    }

    fun start() {
        runCatching {
            val started = CaptivePortalServer(context, page, 8080)
            started.start(2000, false)
            started
        }.onSuccess {
            server = it
            activePage = page
            addresses = localIpv4Addresses()
            status = context.getString(R.string.captive_running)
        }.onFailure {
            activePage = null
            status = context.getString(R.string.captive_error, it.localizedMessage ?: it.javaClass.simpleName)
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.captive_title),
        onBack = { navController.popBackStack() },
        accentColor = MaterialTheme.colorScheme.primary,
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(top = headerPadding + 12.dp, bottom = 112.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.captive_desc), style = MaterialTheme.typography.bodyMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        portalPages.forEach { name ->
                            FilterChip(
                                selected = (activePage ?: page) == name,
                                onClick = { page = name },
                                enabled = server == null,
                                label = { Text(name.replace('_', ' ')) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { start() },
                            enabled = server == null,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.captive_start)) }
                        Button(
                            onClick = {
                                runCatching { server?.stop() }
                                server = null
                                activePage = null
                                status = context.getString(R.string.captive_stopped)
                            },
                            enabled = server != null,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.captive_stop)) }
                    }
                    status?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (server != null) {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.captive_running), fontWeight = FontWeight.Bold)
                        if (addresses.isEmpty()) {
                            Text(
                                stringResource(R.string.captive_no_ipv4),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        addresses.forEach { address ->
                            Text("http://$address:8080", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

private fun localIpv4Addresses(): List<String> = runCatching {
    Collections.list(NetworkInterface.getNetworkInterfaces())
        .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
        .flatMap { Collections.list(it.inetAddresses) }
        .filterIsInstance<Inet4Address>()
        .filter { !it.isLoopbackAddress }
        .mapNotNull { it.hostAddress }
        .distinct()
}.getOrDefault(emptyList())