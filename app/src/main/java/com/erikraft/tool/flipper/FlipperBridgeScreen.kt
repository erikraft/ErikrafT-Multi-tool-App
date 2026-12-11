package com.erikraft.tool.flipper

import android.bluetooth.BluetoothDevice
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BluetoothPermissionGate
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import com.erikraft.tool.vault.CaptureCategory
import com.erikraft.tool.vault.VaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private data class BleDeviceRow(
    val device: BluetoothDevice,
    val name: String,
    val address: String,
    val rssi: Int,
)

private val SD_PRESETS = listOf(
    "/ext/subghz",
    "/ext/infrared",
    "/ext/nfc",
    "/ext/rfid",
    "/ext/ibutton",
)

private val CAPTURE_EXTENSIONS = setOf("sub", "ir", "nfc", "rfid", "ibtn")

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
    val scope = rememberCoroutineScope()
    val vault = remember(context) { VaultRepository(context) }

    var devices by remember { mutableStateOf<List<BleDeviceRow>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var connected by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var payload by remember { mutableStateOf("") }
    var writeUuid by remember { mutableStateOf("") }
    var notifyUuid by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var path by remember { mutableStateOf("/ext/subghz") }
    var files by remember { mutableStateOf<List<FlipperRpcCodec.StorageFile>>(emptyList()) }
    var filesDirectory by remember { mutableStateOf<String?>(null) }
    var screenFrame by remember { mutableStateOf<FlipperRpcCodec.ScreenFrame?>(null) }
    var streaming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun log(line: String) {
        lines = (lines + line.take(300)).takeLast(100)
    }

    val client = remember(context) {
        FlipperRpcClient(context, object : FlipperRpcClient.Listener {
            override fun onDevice(device: BluetoothDevice, name: String?, address: String, rssi: Int) {
                handler.post {
                    devices = (devices.filterNot { it.address == address } +
                        BleDeviceRow(device, name ?: address, address, rssi))
                        .sortedByDescending { it.rssi }
                }
            }

            override fun onScanning(scanningNow: Boolean) {
                handler.post {
                    scanning = scanningNow
                    if (!scanningNow && status == "Scanning…") status = ""
                }
            }

            override fun onState(state: String) {
                handler.post {
                    status = state
                    val nowConnected = state.startsWith("Ready")
                    if (!nowConnected) {
                        // Stream state belongs to the session that just ended.
                        streaming = false
                        screenFrame = null
                    }
                    connected = nowConnected
                    log("STATE: $state")
                }
            }

            override fun onScreenFrame(frame: FlipperRpcCodec.ScreenFrame) {
                handler.post { screenFrame = frame }
            }

            override fun onLog(line: String) {
                handler.post { log(line) }
            }

            override fun onError(message: String) {
                handler.post {
                    status = message
                    log("ERR: $message")
                }
            }
        })
    }

    DisposableEffect(client) {
        onDispose {
            runCatching { client.stopScan() }
            runCatching { client.close() }
        }
    }

    fun connect(row: BleDeviceRow) {
        val parsedWrite = writeUuid.trim().takeIf { it.isNotEmpty() }
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val parsedNotify = notifyUuid.trim().takeIf { it.isNotEmpty() }
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (writeUuid.isNotBlank() && parsedWrite == null) {
            status = "Write UUID is not a valid UUID."
            return
        }
        if (notifyUuid.isNotBlank() && parsedNotify == null) {
            status = "Notify UUID is not a valid UUID."
            return
        }
        client.stopScan()
        scanning = false
        // Never carry a previous session's stream/file state into a replacement connection.
        streaming = false
        screenFrame = null
        files = emptyList()
        filesDirectory = null
        val accepted = client.connect(row.device, parsedWrite, parsedNotify)
        status = if (accepted) "Connecting to ${row.name}…" else "Could not start the connection."
    }

    fun rpc(action: suspend () -> Unit) {
        if (!connected) return
        scope.launch { action() }
    }

    fun listDirectory(target: String) {
        rpc {
            busy = true
            try {
                client.list(target).onSuccess {
                    files = it.sortedWith(
                        compareByDescending<FlipperRpcCodec.StorageFile> { f -> f.directory }
                            .thenBy { f -> f.name.lowercase() },
                    )
                    // Keep the directory that produced this listing, even if the path field was
                    // edited while the request was in flight.
                    filesDirectory = target
                    status = "${it.size} entries in $target"
                }.onFailure { status = it.localizedMessage ?: it.javaClass.simpleName }
            } finally {
                busy = false
            }
        }
    }

    fun download(file: FlipperRpcCodec.StorageFile, sourcePath: String) {
        val extension = file.name.substringAfterLast('.', "").lowercase()
        if (extension !in CAPTURE_EXTENSIONS) {
            status = "Only Flipper capture files can be stored in the vault."
            return
        }
        val category = CaptureCategory.fromExtension(extension)
        if (category == null) {
            status = "Unsupported capture extension: .$extension"
            return
        }
        rpc {
            busy = true
            try {
                val fullPath = if (sourcePath.endsWith("/")) sourcePath + file.name
                else "$sourcePath/${file.name}"
                val read = client.readFile(fullPath)
                if (read.isFailure) {
                    status = read.exceptionOrNull()?.localizedMessage
                        ?: read.exceptionOrNull()?.javaClass?.simpleName
                        ?: "Could not read ${file.name}."
                    return@rpc
                }
                val text = read.getOrThrow().toString(Charsets.UTF_8)
                // vault.save() touches the filesystem and can throw; keep that failure inside
                // this coroutine so the screen reports it and `busy` is always cleared.
                val saved = withContext(Dispatchers.IO) {
                    runCatching { vault.save(category, file.name, text) }
                }
                saved.onSuccess {
                    status = "Saved ${file.name} to the Capture Vault."
                }.onFailure {
                    status = it.localizedMessage ?: it.javaClass.simpleName
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                status = error.localizedMessage ?: error.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }

    fun syncPresets() {
        rpc {
            busy = true
            try {
                var saved = 0
                var attempted = 0
                for (directory in SD_PRESETS) {
                    val listed = client.list(directory).getOrNull() ?: continue
                    for (file in listed.filter { !it.directory }.take(60)) {
                        val extension = file.name.substringAfterLast('.', "").lowercase()
                        val category = CaptureCategory.fromExtension(extension) ?: continue
                        attempted++
                        val wrote = withContext(Dispatchers.IO) {
                            try {
                                val bytes = client
                                    .readFile("$directory/${file.name}")
                                    .getOrThrow()
                                vault.save(category, file.name, bytes.toString(Charsets.UTF_8))
                                true
                            } catch (error: CancellationException) {
                                // Cancellation must stop the loop, not count as a failed file.
                                throw error
                            } catch (error: Exception) {
                                false
                            }
                        }
                        if (wrote) saved++
                    }
                }
                status = "SD sync: $saved of $attempted captures saved."
            } catch (error: CancellationException) {
                throw error
            } finally {
                busy = false
            }
        }
    }

    fun replay(file: FlipperRpcCodec.StorageFile, directory: String) {
        val app = when (file.name.substringAfterLast('.', "").lowercase()) {
            "sub" -> "Sub-GHz"
            "ir" -> "Infrared"
            "nfc" -> "NFC"
            "rfid" -> "125 kHz RFID"
            "ibtn" -> "iButton"
            else -> return
        }
        rpc {
            client.startApp(app, "$directory/${file.name}").onSuccess {
                status = "Asked the Flipper to open $app with ${file.name}."
            }.onFailure { status = it.localizedMessage ?: it.javaClass.simpleName }
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.ble_bridge_title),
        onBack = { navController.popBackStack() },
        accentColor = MaterialTheme.colorScheme.primary,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.ble_bridge_desc), style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    devices = emptyList()
                                    status = "Scanning…"
                                    if (!client.startScan()) scanning = false
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.ble_scan)) }
                            Button(
                                onClick = {
                                    client.stopScan()
                                    status = ""
                                },
                                enabled = scanning,
                                modifier = Modifier.weight(1f),
                            ) { Text("Stop") }
                        }
                        Text(
                            if (connected) stringResource(R.string.ble_connected)
                            else stringResource(R.string.ble_disconnected),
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
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), containerType = "low") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Characteristic override (optional)", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Blank selects the Flipper Zero UART pair or the first writable + notify pair. Paste UUIDs to pin a specific pair.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = writeUuid,
                            onValueChange = { writeUuid = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Write characteristic UUID") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = notifyUuid,
                            onValueChange = { notifyUuid = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Notify characteristic UUID") },
                            singleLine = true,
                        )
                    }
                }
            }

            if (devices.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.ble_no_devices),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(devices, key = { it.address }) { row ->
                    MaterialCard(
                        modifier = Modifier.fillMaxWidth(),
                        containerType = "low",
                        onClick = { connect(row) },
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
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("RPC", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    rpc {
                                        client.ping()
                                            .onSuccess { log("PING ok (${it.size} bytes)") }
                                            .onFailure { status = it.localizedMessage ?: "Ping failed" }
                                    }
                                },
                                enabled = connected,
                                modifier = Modifier.weight(1f),
                            ) { Text("Ping") }
                            Button(
                                onClick = {
                                    rpc {
                                        client.deviceInfo()
                                            .onSuccess { info = it; status = "Device info received." }
                                            .onFailure { status = it.localizedMessage ?: "Device info failed" }
                                    }
                                },
                                enabled = connected,
                                modifier = Modifier.weight(1f),
                            ) { Text("Device info") }
                        }
                        info.forEach { (key, value) ->
                            Text("$key: $value", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Flipper SD → Capture Vault", fontWeight = FontWeight.Bold)
                        Text(
                            "List a capture directory, download files into the vault, or ask the Flipper to open a capture in its own app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SD_PRESETS.forEach { preset ->
                                FilterChip(
                                    selected = path == preset,
                                    onClick = {
                                        path = preset
                                        files = emptyList()
                                        filesDirectory = null
                                    },
                                    label = { Text(preset.removePrefix("/ext/")) },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = path,
                            onValueChange = { path = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Flipper path") },
                            singleLine = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { listDirectory(path.trim()) },
                                enabled = connected && !busy,
                                modifier = Modifier.weight(1f),
                            ) { Text("List") }
                            Button(
                                onClick = { syncPresets() },
                                enabled = connected && !busy,
                                modifier = Modifier.weight(1f),
                            ) { Text("Sync captures") }
                        }
                        files.forEach { file ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        (if (file.directory) "📁 " else "") + file.name,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    if (!file.directory) {
                                        Text(
                                            "${file.size} bytes",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (!file.directory) {
                                    val listingDirectory = filesDirectory ?: path.trim()
                                    Button(
                                        onClick = { download(file, listingDirectory) },
                                        enabled = !busy,
                                    ) { Text("Save") }
                                    Button(
                                        onClick = { replay(file, listingDirectory) },
                                        enabled = !busy,
                                    ) { Text("Open") }
                                }
                            }
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Remote screen", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    rpc {
                                        client.startScreenStream().onSuccess {
                                            streaming = true
                                            status = "Screen stream started."
                                        }.onFailure {
                                            status = it.localizedMessage ?: "Stream failed"
                                        }
                                    }
                                },
                                enabled = connected && !streaming,
                                modifier = Modifier.weight(1f),
                            ) { Text("Start") }
                            Button(
                                onClick = {
                                    client.stopScreenStream()
                                    streaming = false
                                    screenFrame = null
                                    status = "Screen stream stopped."
                                },
                                enabled = streaming,
                                modifier = Modifier.weight(1f),
                            ) { Text("Stop") }
                        }
                        val frame = screenFrame
                        if (frame != null) {
                            val bitmap = remember(frame) { frame.toImageBitmap() }
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = "Flipper screen",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp),
                                    contentScale = ContentScale.Fit,
                                )
                            } else {
                                Text(
                                    "Frame is not a 128×64 1-bit buffer.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        } else {
                            Text(
                                "Start the stream to mirror the Flipper display. Input events use the RPC virtual display.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Button(onClick = { client.sendInput(3, 2) }, enabled = streaming) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Left")
                            }
                            Button(onClick = { client.sendInput(0, 2) }, enabled = streaming) {
                                Icon(Icons.Default.ArrowUpward, contentDescription = "Up")
                            }
                            Button(onClick = { client.sendInput(1, 2) }, enabled = streaming) {
                                Icon(Icons.Default.ArrowDownward, contentDescription = "Down")
                            }
                            Button(onClick = { client.sendInput(2, 2) }, enabled = streaming) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Right")
                            }
                            Button(onClick = { client.sendInput(4, 2) }, enabled = streaming) {
                                Text("OK")
                            }
                        }
                    }
                }
            }

            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Raw command", fontWeight = FontWeight.Bold)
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
                                    val accepted = client.sendRaw((payload + "\r\n").toByteArray())
                                    accepted
                                        .onSuccess {
                                            log("TX: $payload")
                                            payload = ""
                                        }
                                        .onFailure {
                                            status = it.localizedMessage ?: it.javaClass.simpleName
                                        }
                                },
                                enabled = connected && payload.isNotBlank(),
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.ble_send)) }
                            Button(
                                onClick = {
                                    client.disconnect()
                                    connected = false
                                    streaming = false
                                    status = "Disconnected"
                                },
                                enabled = connected,
                                modifier = Modifier.weight(1f),
                            ) { Text(stringResource(R.string.ble_disconnect)) }
                        }
                    }
                }
            }

            item {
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
}

private fun FlipperRpcCodec.ScreenFrame.toImageBitmap(): androidx.compose.ui.graphics.ImageBitmap? {
    val width = 128
    val height = 64
    val pixels = FlipperRpcCodec.decodeScreenPixels(this) ?: return null
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    return bitmap.asImageBitmap()
}
