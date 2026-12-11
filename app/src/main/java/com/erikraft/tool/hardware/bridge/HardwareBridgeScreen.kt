package com.erikraft.tool.hardware.bridge

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import com.erikraft.tool.flipper.Utf8StreamDecoder
import com.erikraft.tool.hardware.usb.UsbSerialSession
import com.erikraft.tool.hardware.usb.UsbSerialSessionListener
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val USB_PERMISSION_ACTION = "com.erikraft.tool.action.USB_SERIAL_PERMISSION"

@Composable
fun HardwareBridgeScreen(navController: NavController) {
    val context = LocalContext.current
    val usbManager = remember(context) { context.getSystemService(Context.USB_SERVICE) as UsbManager }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val logs = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<UsbDevice>>(emptyList()) }
    var selectedDevice by remember { mutableStateOf<UsbDevice?>(null) }
    var connected by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(HardwareBridgeTarget.ARDUINO) }
    var command by remember { mutableStateOf("GET_STATUS") }
    var status by remember { mutableStateOf<String?>(null) }
    var frameSequence by remember { mutableStateOf(0) }
    var rxFrequency by remember { mutableStateOf(433_920_000L) }
    var rxModulation by remember { mutableStateOf(HardwareBridgeFrames.MODULATION_OOK) }
    val captures = remember { mutableStateListOf<String>() }
    var oneWireRom by remember { mutableStateOf<String?>(null) }
    val frameDecoder = remember { HardwareBridgeStreamDecoder() }
    // USB serial reads are arbitrary chunks; this keeps split UTF-8 sequences intact for the
    // plain-text fallback path below.
    val textDecoder = remember { Utf8StreamDecoder() }

    fun appendLog(line: String) {
        if (logs.size >= 80) logs.removeAt(0)
        logs.add(line.take(512))
    }

    val session = remember(context) {
        UsbSerialSession(context, object : UsbSerialSessionListener {
            override fun onBytesReceived(bytes: ByteArray) {
                val frames = frameDecoder.append(bytes)
                if (frames.isNotEmpty()) {
                    mainHandler.post {
                        frames.forEach { frame ->
                            when (frame.command) {
                                HardwareBridgeFrames.Command.CC1101_RX_EVENT -> {
                                    val capture = HardwareBridgeFrames.parseRawCapture(frame.payload)
                                    if (capture == null) {
                                        appendLog("EPH1 RX capture payload was malformed.")
                                    } else {
                                        val summary =
                                            "${capture.frequencyHz} Hz, ${capture.timingsUs.size} edges"
                                        captures.add(0, summary)
                                        if (captures.size > 20) captures.removeAt(captures.lastIndex)
                                        appendLog("EPH1 RX $summary")
                                    }
                                }
                                HardwareBridgeFrames.Command.ONEWIRE_READ -> {
                                    val rom = frame.payload.joinToString(":") {
                                        "%02X".format(it.toInt() and 0xFF)
                                    }
                                    oneWireRom = rom
                                    appendLog("EPH1 1-Wire ROM: $rom")
                                }
                                HardwareBridgeFrames.Command.DEVICE_INFO -> {
                                    appendLog(
                                        "EPH1 info: " +
                                            frame.payload.toString(Charsets.UTF_8),
                                    )
                                }
                                else -> {
                                    val payload = frame.payload.joinToString(" ") {
                                        "%02X".format(it.toInt() and 0xFF)
                                    }
                                    appendLog(
                                        "EPH1 RX ${frame.command.name} seq=${frame.sequence} payload=[$payload]",
                                    )
                                }
                            }
                        }
                    }
                    return
                }
                if (frameDecoder.hasPendingData) return
                val received = textDecoder.decode(bytes).replace("\u0000", "").trim()
                if (received.isNotEmpty()) mainHandler.post { appendLog("RX: $received") }
            }
            override fun onConnectionError(error: Exception) {
                frameDecoder.reset()
                textDecoder.reset()
                mainHandler.post {
                    connected = false
                    status = error.localizedMessage ?: error.javaClass.simpleName
                    appendLog("USB error: ${status.orEmpty()}")
                }
            }
        })
    }

    val permissionReceiver = remember(session) {
        object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.action != USB_PERMISSION_ACTION) return
                @Suppress("DEPRECATION")
                val device = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }
                if (device == null) {
                    status = context.getString(R.string.hardware_bridge_permission_denied)
                } else if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { session.connect(device) } }
                            .onSuccess {
                                connected = true
                                status = context.getString(R.string.hardware_bridge_connected)
                                appendLog("Connected: ${device.deviceName}")
                            }
                            .onFailure {
                                connected = false
                                status = it.localizedMessage ?: it.javaClass.simpleName
                            }
                    }
                } else {
                    status = context.getString(R.string.hardware_bridge_permission_denied)
                }
            }
        }
    }

    DisposableEffect(context, permissionReceiver, session) {
        val filter = IntentFilter(USB_PERMISSION_ACTION)
        ContextCompat.registerReceiver(context, permissionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            runCatching { context.unregisterReceiver(permissionReceiver) }
            frameDecoder.reset()
            textDecoder.reset()
            session.close()
        }
    }

    fun discoverDevices() {
        val supportedNames = runCatching {
            UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
                .map { it.device.deviceName }.toSet()
        }.getOrDefault(emptySet())
        devices = usbManager.deviceList.values.filter { it.deviceName in supportedNames }
        selectedDevice = devices.firstOrNull()
        status = if (devices.isEmpty()) context.getString(R.string.hardware_bridge_no_devices)
        else context.getString(R.string.hardware_bridge_select_device)
    }

    fun requestUsbPermission(device: UsbDevice) {
        val intent = Intent(USB_PERMISSION_ACTION).setPackage(context.packageName)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        usbManager.requestPermission(
            device,
            PendingIntent.getBroadcast(context, device.deviceId, intent, flags)
        )
    }

    fun sendCommand() {
        if (!session.isConnected()) {
            status = context.getString(R.string.hardware_bridge_not_connected)
            return
        }
        runCatching {
            val bytes = HardwareBridgeProtocol.encodeCommand(target, command)
            session.write(bytes)
            appendLog("TX: ${bytes.toString(Charsets.US_ASCII).trim()}")
        }.onSuccess { status = null }
            .onFailure { status = it.localizedMessage ?: it.javaClass.simpleName }
    }

    fun sendFrame(
        frameCommand: HardwareBridgeFrames.Command,
        framePayload: ByteArray = ByteArray(0),
    ) {
        if (!session.isConnected()) {
            status = context.getString(R.string.hardware_bridge_not_connected)
            return
        }
        runCatching {
            val sequence = frameSequence and 0xFF
            val frame = HardwareBridgeFrames.encode(sequence, frameCommand, framePayload)
            frameSequence = (frameSequence + 1) and 0xFF
            session.write(frame)
            appendLog(
                "EPH1 TX ${frameCommand.name} seq=$sequence" +
                    if (framePayload.isEmpty()) "" else " payload=${framePayload.size}B",
            )
        }.onSuccess { status = null }
            .onFailure { status = it.localizedMessage ?: it.javaClass.simpleName }
    }

    BlurHeaderBox(
        title = stringResource(R.string.hardware_bridge_title),
        onBack = { navController.popBackStack() },
        accentColor = MaterialTheme.colorScheme.primary,
    ) { headerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)
                .padding(top = headerPadding + 12.dp, bottom = 112.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.hardware_bridge_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Button(onClick = { discoverDevices() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.hardware_bridge_discover))
                    }
                    if (devices.isEmpty()) Text(stringResource(R.string.hardware_bridge_no_devices))
                    devices.forEach { device ->
                        Button(onClick = { selectedDevice = device }, modifier = Modifier.fillMaxWidth()) {
                            Text((if (selectedDevice?.deviceId == device.deviceId) "✓ " else "") + (device.productName ?: device.deviceName))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { selectedDevice?.let(::requestUsbPermission) },
                            enabled = selectedDevice != null && !connected,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.hardware_bridge_connect)) }
                        Button(
                            onClick = {
                                frameDecoder.reset()
                                textDecoder.reset()
                                session.close()
                                connected = false
                                appendLog("Disconnected")
                            },
                            enabled = connected,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.hardware_bridge_disconnect)) }
                    }
                    Text(
                        if (connected) stringResource(R.string.hardware_bridge_connected)
                        else stringResource(R.string.hardware_bridge_not_connected),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Target", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { target = HardwareBridgeTarget.ARDUINO; command = "GET_STATUS" }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.hardware_bridge_target_arduino))
                        }
                        Button(onClick = { target = HardwareBridgeTarget.FLIPPER_ZERO; command = "DEVICE_INFO" }, modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.hardware_bridge_target_flipper))
                        }
                    }
                    Button(onClick = { target = HardwareBridgeTarget.FLIPPER_ONE; command = "UNAME" }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.hardware_bridge_target_flipper_one))
                    }
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it.take(64) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.hardware_bridge_command)) },
                        singleLine = true,
                    )
                    Button(onClick = { sendCommand() }, enabled = connected, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.hardware_bridge_send))
                    }
                    status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text(stringResource(R.string.hardware_bridge_safety), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("EPH1 bridge (ESP32/RPi)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Framed commands for the companion board that provides Sub-GHz (CC1101), 1-Wire/iButton and SDR. Requires the matching firmware on the device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { sendFrame(HardwareBridgeFrames.Command.PING) },
                            enabled = connected,
                            modifier = Modifier.weight(1f),
                        ) { Text("Ping") }
                        Button(
                            onClick = { sendFrame(HardwareBridgeFrames.Command.DEVICE_INFO) },
                            enabled = connected,
                            modifier = Modifier.weight(1f),
                        ) { Text("Device info") }
                    }
                    Text("Sub-GHz frequency", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(315_000_000L, 433_920_000L, 868_000_000L, 915_000_000L).forEach { hz ->
                            FilterChip(
                                selected = rxFrequency == hz,
                                onClick = { rxFrequency = hz },
                                label = {
                                    val mhz = String.format(Locale.US, "%.3f", hz / 1_000_000.0)
                                        .trimEnd('0')
                                        .trimEnd('.')
                                    Text("$mhz MHz")
                                },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = rxModulation == HardwareBridgeFrames.MODULATION_OOK,
                            onClick = { rxModulation = HardwareBridgeFrames.MODULATION_OOK },
                            label = { Text("OOK") },
                        )
                        FilterChip(
                            selected = rxModulation == HardwareBridgeFrames.MODULATION_2FSK,
                            onClick = { rxModulation = HardwareBridgeFrames.MODULATION_2FSK },
                            label = { Text("2-FSK") },
                        )
                        FilterChip(
                            selected = rxModulation == HardwareBridgeFrames.MODULATION_GFSK,
                            onClick = { rxModulation = HardwareBridgeFrames.MODULATION_GFSK },
                            label = { Text("GFSK") },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                sendFrame(
                                    HardwareBridgeFrames.Command.CC1101_RX_START,
                                    HardwareBridgeFrames.cc1101RxStartPayload(
                                        rxFrequency,
                                        rxModulation,
                                    ),
                                )
                            },
                            enabled = connected,
                            modifier = Modifier.weight(1f),
                        ) { Text("Start RX") }
                        Button(
                            onClick = { sendFrame(HardwareBridgeFrames.Command.CC1101_RX_STOP) },
                            enabled = connected,
                            modifier = Modifier.weight(1f),
                        ) { Text("Stop RX") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { sendFrame(HardwareBridgeFrames.Command.ONEWIRE_READ) },
                            enabled = connected,
                            modifier = Modifier.weight(1f),
                        ) { Text("1-Wire read") }
                        Button(
                            onClick = {
                                sendFrame(
                                    HardwareBridgeFrames.Command.CC1101_TX,
                                    HardwareBridgeFrames.cc1101TxPayload(
                                        rxFrequency,
                                        rxModulation,
                                        3,
                                        intArrayOf(500, 1000, 500, 1000),
                                    ),
                                )
                            },
                            enabled = connected,
                            modifier = Modifier.weight(1f),
                        ) { Text("Test TX") }
                    }
                    oneWireRom?.let {
                        Text("iButton ROM: $it", style = MaterialTheme.typography.bodySmall)
                    }
                    if (captures.isNotEmpty()) {
                        Text("Captured bursts", fontWeight = FontWeight.SemiBold)
                        captures.forEach {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.hardware_bridge_log), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (logs.isEmpty()) Text("No serial data received yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else logs.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
