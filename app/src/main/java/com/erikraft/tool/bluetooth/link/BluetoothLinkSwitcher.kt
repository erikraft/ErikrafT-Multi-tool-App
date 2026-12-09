package com.erikraft.tool.bluetooth.link

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ProfileOutcome(val message: String, val unsupported: Boolean)

private data class LinkOutcome(val summary: String, val manualHfp: Boolean)

private class BluetoothLinkController(context: Context) {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = manager?.adapter
    private var headset: BluetoothHeadset? = null
    private var a2dp: BluetoothA2dp? = null

    @Volatile
    private var released = false

    /** Invoked when a profile proxy attaches or detaches, so the caller can refresh. */
    var onProxyChanged: (() -> Unit)? = null

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (released) {
                runCatching { adapter?.closeProfileProxy(profile, proxy) }
                return
            }
            when (profile) {
                BluetoothProfile.HEADSET -> headset = proxy as? BluetoothHeadset
                BluetoothProfile.A2DP -> a2dp = proxy as? BluetoothA2dp
            }
            onProxyChanged?.invoke()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.HEADSET -> headset = null
                BluetoothProfile.A2DP -> a2dp = null
            }
            onProxyChanged?.invoke()
        }
    }

    init {
        adapter?.getProfileProxy(appContext, listener, BluetoothProfile.HEADSET)
        adapter?.getProfileProxy(appContext, listener, BluetoothProfile.A2DP)
    }

    @SuppressLint("MissingPermission")
    fun bondedDevices(): List<BluetoothDevice> = runCatching {
        adapter?.bondedDevices?.sortedBy { it.name ?: it.address }.orEmpty()
    }.getOrDefault(emptyList())

    @SuppressLint("MissingPermission")
    fun nameOf(device: BluetoothDevice): String? = device.name

    /** Connected addresses per profile: HFP first, A2DP second. */
    @SuppressLint("MissingPermission")
    fun connectedByProfile(): Pair<Set<String>, Set<String>> = runCatching {
        val hfp = headset?.connectedDevices?.map { it.address }?.toSet().orEmpty()
        val a2dp = a2dp?.connectedDevices?.map { it.address }?.toSet().orEmpty()
        hfp to a2dp
    }.getOrDefault(emptySet<String>() to emptySet())

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice): LinkOutcome {
        if (device.bondState != BluetoothDevice.BOND_BONDED) return LinkOutcome("Device is not bonded", false)
        val a2dpOutcome = invokeProfile("A2DP", a2dp, "connect", device)
        val hfpOutcome = invokeProfile("HFP", headset, "connect", device)
        return LinkOutcome(
            summary = listOf(a2dpOutcome.message, hfpOutcome.message).joinToString(" · "),
            manualHfp = hfpOutcome.unsupported,
        )
    }

    @SuppressLint("MissingPermission")
    fun disconnect(device: BluetoothDevice): String {
        val results = mutableListOf<String>()
        results += invokeProfile("HFP", headset, "disconnect", device).message
        results += invokeProfile("A2DP", a2dp, "disconnect", device).message
        return results.joinToString(" · ")
    }

    private fun invokeProfile(label: String, proxy: BluetoothProfile?, method: String, device: BluetoothDevice): ProfileOutcome {
        if (proxy == null) return ProfileOutcome("$label proxy not ready", false)
        return runCatching {
            val call = proxy.javaClass.getMethod(method, BluetoothDevice::class.java)
            val accepted = call.invoke(proxy, device) as? Boolean ?: false
            ProfileOutcome(if (accepted) "$label $method accepted" else "$label $method refused", false)
        }.getOrElse { error ->
            val cause = error.cause ?: error
            val unsupported = cause is NoSuchMethodException || cause is SecurityException ||
                cause is UnsupportedOperationException
            ProfileOutcome("$label $method unavailable: ${cause.javaClass.simpleName}", unsupported)
        }
    }

    fun release() {
        released = true
        onProxyChanged = null
        runCatching { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, headset) }
        runCatching { adapter?.closeProfileProxy(BluetoothProfile.A2DP, a2dp) }
        headset = null
        a2dp = null
    }
}

/**
 * Lists bonded devices and asks the Bluetooth stack to move the HFP/A2DP links.
 * Android owns the hand-off: connecting the target drops the previous sink. Where the
 * platform refuses the HFP connect (for example Android 16), the row offers the system
 * Bluetooth settings so the link can be made manually; A2DP is attempted independently.
 */
@Composable
fun BluetoothLinkSwitcherScreen(navController: NavController) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val controller = remember { BluetoothLinkController(context) }
    val scope = rememberCoroutineScope()
    var permissionGranted by remember { mutableStateOf(hasConnectPermission(context)) }
    var devices by remember { mutableStateOf(emptyList<BluetoothDevice>()) }
    var hfpConnected by remember { mutableStateOf(emptySet<String>()) }
    var a2dpConnected by remember { mutableStateOf(emptySet<String>()) }
    var busyAddress by remember { mutableStateOf<String?>(null) }
    var manualHfpDevice by remember { mutableStateOf<String?>(null) }
    val log = remember { mutableStateListOf<String>() }

    fun log(line: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        log.add(0, "[$stamp] $line")
        if (log.size > 60) log.removeAt(log.lastIndex)
    }

    fun refresh() {
        if (!hasConnectPermission(context)) {
            permissionGranted = false
            return
        }
        permissionGranted = true
        devices = controller.bondedDevices()
        val (hfp, a2dp) = controller.connectedByProfile()
        hfpConnected = hfp
        a2dpConnected = a2dp
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionGranted = granted
        if (granted) refresh() else log("BLUETOOTH_CONNECT denied")
    }

    DisposableEffect(Unit) {
        controller.onProxyChanged = { scope.launch { refresh() } }
        refresh()
        onDispose { controller.release() }
    }

    BlurHeaderBox(
        title = stringResource(R.string.link_title),
        onBack = { navController.popBackStack() },
        accentColor = accent,
    ) { headerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = headerPadding + 12.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.link_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (permissionGranted) {
                                        refresh()
                                        log("Bonded devices refreshed")
                                    } else {
                                        permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(if (permissionGranted) R.string.link_refresh else R.string.link_grant))
                            }
                        }
                        Text(
                            stringResource(R.string.link_active, (hfpConnected + a2dpConnected).size),
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                        )
                    }
                }
            }

            manualHfpDevice?.let { name ->
                item {
                    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.link_manual_hint, name),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.link_open_settings))
                            }
                        }
                    }
                }
            }

            if (devices.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.link_no_devices),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(devices, key = { it.address }) { device ->
                    val connectedToHfp = device.address in hfpConnected
                    val connectedToA2dp = device.address in a2dpConnected
                    val isConnected = connectedToHfp || connectedToA2dp
                    val fullyConnected = connectedToHfp && connectedToA2dp
                    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Bluetooth, null, tint = accent, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        controller.nameOf(device) ?: stringResource(R.string.link_unknown_device),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        device.address,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    stringResource(if (isConnected) R.string.link_connected else R.string.link_disconnected),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isConnected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        busyAddress = device.address
                                        scope.launch {
                                            val outcome = controller.connect(device)
                                            log("${controller.nameOf(device) ?: device.address}: ${outcome.summary}")
                                            manualHfpDevice = if (outcome.manualHfp) controller.nameOf(device) ?: device.address else null
                                            delay(1500)
                                            val (hfp, a2dp) = controller.connectedByProfile()
                                            hfpConnected = hfp
                                            a2dpConnected = a2dp
                                            busyAddress = null
                                        }
                                    },
                                    enabled = busyAddress == null && !fullyConnected,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.link_connect))
                                }
                                OutlinedButton(
                                    onClick = {
                                        busyAddress = device.address
                                        scope.launch {
                                            val result = controller.disconnect(device)
                                            log("${controller.nameOf(device) ?: device.address}: $result")
                                            delay(1200)
                                            val (hfp, a2dp) = controller.connectedByProfile()
                                            hfpConnected = hfp
                                            a2dpConnected = a2dp
                                            busyAddress = null
                                        }
                                    },
                                    enabled = busyAddress == null && isConnected,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Default.LinkOff, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.link_disconnect))
                                }
                            }
                        }
                    }
                }
            }

            if (log.isNotEmpty()) {
                item {
                    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.link_log), style = MaterialTheme.typography.titleSmall)
                            log.forEach { line ->
                                Text(
                                    line,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun hasConnectPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
