package com.erikraft.tool.vulnerabilities

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val KRACK_FIX_PATCH = "2017-11-06"
private const val BLUEBORNE_FIX_PATCH = "2017-09-05"

private enum class PatchState { PATCHED, EXPOSED, UNKNOWN }

private data class Advisory(
    val severity: String,
    val title: String,
    val cve: String,
    val mechanism: String,
    val patch: String,
    val state: PatchState,
    val testRequirement: String,
)

private fun parsePatch(value: String): Date? = runCatching {
    SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(value)
}.getOrNull()

private fun assess(patchLevel: String, fixedAt: String): PatchState {
    val device = parsePatch(patchLevel) ?: return PatchState.UNKNOWN
    val fixed = parsePatch(fixedAt) ?: return PatchState.UNKNOWN
    return if (device.before(fixed)) PatchState.EXPOSED else PatchState.PATCHED
}

private fun buildAdvisories(context: Context): List<Advisory> {
    val patch = Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "unknown" }
    return listOf(
        Advisory(
            severity = "HIGH",
            title = "KRACK",
            cve = "CVE-2017-13077 … 13088",
            mechanism = "Key Reinstallation Attack against the WPA2 4-way handshake. The client reinstalls the PTK/GTK under a forced retransmission, resetting the nonce and packet counters, so an on-path attacker can replay, decrypt or inject frames on a network the device already trusts.",
            patch = patch,
            state = assess(patch, KRACK_FIX_PATCH),
            testRequirement = "A live check needs monitor-mode frame injection and a second radio acting as the rogue AP. Android apps cannot enter monitor mode or inject raw 802.11 frames, so this screen can only read the patch level, not replay the handshake.",
        ),
        Advisory(
            severity = "CRITICAL",
            title = "BlueBorne",
            cve = "CVE-2017-1000246 · CVE-2017-0781/0782/0783/0785",
            mechanism = "A set of Bluetooth stack flaws reachable without pairing. crafted L2CAP/SDP traffic overflows the Android Bluetooth daemon and can run code in the Bluetooth process, which holds broad system access on affected builds.",
            patch = patch,
            state = assess(patch, BLUEBORNE_FIX_PATCH),
            testRequirement = "A live check needs raw L2CAP sockets and a purpose-built Bluetooth stack. The public SDK only exposes RFCOMM/GATT, so this screen reports the patch level and the local adapter state instead of attempting the overflow.",
        ),
    )
}

private fun describeWifi(context: Context): String = runCatching {
    val manager = context.getSystemService(Context.WIFI_SERVICE) as WifiManager
    val info = manager.connectionInfo
    val security = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        when (info.currentSecurityType) {
            android.net.wifi.WifiInfo.SECURITY_TYPE_OPEN -> "Open"
            android.net.wifi.WifiInfo.SECURITY_TYPE_WEP -> "WEP"
            android.net.wifi.WifiInfo.SECURITY_TYPE_PSK -> "WPA2-PSK"
            android.net.wifi.WifiInfo.SECURITY_TYPE_EAP -> "WPA2-EAP"
            android.net.wifi.WifiInfo.SECURITY_TYPE_SAE -> "WPA3-SAE"
            android.net.wifi.WifiInfo.SECURITY_TYPE_OWE -> "OWE"
            else -> "Unknown"
        }
    } else {
        "Security type unavailable below Android 12"
    }
    val ssid = info.ssid?.trim('"').orEmpty().ifBlank { "not connected" }
    "$ssid · $security"
}.getOrDefault("unavailable")

@SuppressLint("MissingPermission")
private fun describeBluetooth(context: Context): String = runCatching {
    val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    val adapter = manager.adapter ?: return "no adapter"
    val state = if (adapter.isEnabled) "enabled" else "disabled"
    val bonded = bondedDeviceCount(context, adapter)
    if (bonded == null) "$state · bonded: unavailable" else "$state · $bonded bonded"
}.getOrDefault("unavailable")

/**
 * Bonded-device count, or null when BLUETOOTH_CONNECT is not granted on API 31+ or the
 * query throws. 0 is reserved for a successful query that finds no bonded devices.
 */
@SuppressLint("MissingPermission")
private fun bondedDeviceCount(context: Context, adapter: BluetoothAdapter): Int? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
    ) {
        return null
    }
    return try {
        adapter.bondedDevices?.size ?: 0
    } catch (error: SecurityException) {
        null
    }
}

@Composable
fun ProtocolAdvisoriesScreen(navController: NavController) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    var tick by remember { mutableIntStateOf(0) }
    val advisories = remember(tick) { buildAdvisories(context) }
    val wifi = remember(tick) { describeWifi(context) }
    val bluetooth = remember(tick) { describeBluetooth(context) }

    BlurHeaderBox(
        title = stringResource(R.string.advisories_title),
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
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            stringResource(R.string.advisories_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            stringResource(R.string.advisories_patch_level, Build.VERSION.SECURITY_PATCH.ifBlank { "unknown" }),
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Wifi, null, tint = accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(wifi, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Bluetooth, null, tint = accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(bluetooth, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { tick++ }) {
                            Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.advisories_rerun))
                        }
                    }
                }
            }

            advisories.forEach { advisory ->
                item(key = advisory.title) {
                    MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = accent) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    advisory.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = when (advisory.state) {
                                        PatchState.PATCHED -> accent.copy(alpha = 0.18f)
                                        PatchState.EXPOSED -> MaterialTheme.colorScheme.error.copy(alpha = 0.18f)
                                        PatchState.UNKNOWN -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                ) {
                                    Text(
                                        stringResource(
                                            when (advisory.state) {
                                                PatchState.PATCHED -> R.string.advisories_patched
                                                PatchState.EXPOSED -> R.string.advisories_exposed
                                                PatchState.UNKNOWN -> R.string.advisories_unknown
                                            },
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = when (advisory.state) {
                                            PatchState.EXPOSED -> MaterialTheme.colorScheme.error
                                            else -> accent
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                "${advisory.severity} · ${advisory.cve}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                advisory.mechanism,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                stringResource(R.string.advisories_test_requirement),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                advisory.testRequirement,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
