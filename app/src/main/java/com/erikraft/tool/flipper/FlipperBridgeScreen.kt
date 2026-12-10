package com.erikraft.tool.flipper

import android.bluetooth.BluetoothDevice
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.erikraft.tool.BluetoothPermissionGate
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R

private data class BleDeviceRow(
    val device: BluetoothDevice,
    val name: String,
    val address: String,
    val rssi: Int,
)

@Composable
fun FlipperBridgeScreen(navController: NavController) {
    BluetoothPermissionGate(onBack = { navController.popBackStack() }) {
        FlipperBridgeContent(navController)
    }
}

@Composable
private fun FlipperBridgeContent(navController: NavController) {
    val context = LocalContext.current
    val handler = remember { Handler(Looper.getMainLooper()) }
    var devices by remember { mutableStateOf<List<BleDeviceRow>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var connected by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var payload by remember { mutableStateOf("") }

    fun log(line: String) {
        lines = (lines + line).takeLast(80)
    }

    val bridge = remember(context) {
        FlipperBleBridge(context, object : FlipperBleBridge.Listener {
            override fun onDevice(device: BluetoothDevice, name: String?, address: String, rssi: Int) {
                handler.post {
                    devices = (devices.filterNot { it.address == address } +
                        BleDeviceRow(device, name ?: address, address, rssi))
                        .sortedByDescending { it.rssi }
                }
            }

            override fun onState(state: String) {
                handler.post {
                    status = state
                    connected = state == "Ready"
                    log("STATE: $state")
                }
            }

            override fun onData(bytes: ByteArray) {
                val text = bytes.toString(Charsets.UTF_8).replace("\u0000", "")
                handler.post {
                    log(
                        "RX: " + text.ifBlank {
                            bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                        },
                    )
                }
            }

            override fun onError(message: String) {
                handler.post {
                    status = message
                    log("ERR: $message")
                }
            }
        })
    }

    DisposableEffect(bridge) {
        onDispose {
            runCatching { bridge.stopScan() }
            runCatching { bridge.close() }
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.ble_bridge_title),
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.ble_bridge_desc), style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                devices = emptyList()
                                bridge.startScan()
                                scanning = true
                                status = "Scanning…"
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ble_scan)) }
                        Button(
                            onClick = {
                                bridge.stopScan()
                                scanning = false
                            },
                            enabled = scanning,
                            modifier = Modifier.weight(1f),
                        ) { Text("Stop") }
                    }
                    Text(
                        stringResource(
                            if (connected) R.string.ble_connected else R.string.ble_disconnected,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (status.isNotBlank()) {
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (devices.isEmpty()) {
                Text(
                    stringResource(R.string.ble_no_devices),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            devices.forEach { row ->
                MaterialCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerType = "low",
                    onClick = {
                        bridge.connect(row.device)
                        status = "Connecting to ${row.name}…"
                    },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(row.name, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${row.address}  ${row.rssi} dBm",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Command / text") },
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                runCatching { bridge.send((payload + "\r\n").toByteArray()) }
                                    .onSuccess { log("TX: $payload") }
                                    .onFailure { status = it.localizedMessage ?: it.javaClass.simpleName }
                                payload = ""
                            },
                            enabled = connected && payload.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ble_send)) }
                        Button(
                            onClick = {
                                bridge.close()
                                connected = false
                                status = "Disconnected"
                            },
                            enabled = connected,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.ble_disconnect)) }
                    }
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Log", fontWeight = FontWeight.Bold)
                    if (lines.isEmpty()) {
                        Text(
                            "No traffic yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}