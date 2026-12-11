package com.erikraft.tool.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

@Composable
fun WifiAnalyzerScreen(navController: NavController) {
    val context = LocalContext.current
    val wifiManager = remember(context) {
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
    }
    var results by remember { mutableStateOf<List<ScanResult>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }

    fun requestLocationPermission() {
        permission.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
        )
    }

    fun startScan() {
        // A COARSE-only grant is not enough for scan results; require FINE explicitly.
        if (!granted) {
            requestLocationPermission()
            return
        }
        val started = wifiManager?.startScanCompat() == true
        scanning = started
        scanError = if (started) null else context.getString(R.string.wifi_scan_failed)
    }

    val receiver = remember(wifiManager) {
        object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action != WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) return
                scanning = false
                val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
                if (updated) {
                    results = wifiManager?.readScanResults(context).orEmpty()
                        .sortedByDescending { it.level }
                    scanError = null
                } else {
                    // Keep the last successful listing instead of blanking the screen.
                    scanError = context.getString(R.string.wifi_scan_failed)
                }
            }
        }
    }

    DisposableEffect(granted, receiver) {
        if (granted) {
            val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    LaunchedEffect(granted) {
        if (granted) {
            startScan()
        } else {
            requestLocationPermission()
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.wifi_analyzer_title),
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
                    Text(stringResource(R.string.wifi_analyzer_desc), style = MaterialTheme.typography.bodyMedium)
                    if (!granted) {
                        Text(
                            stringResource(R.string.wifi_permission),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        onClick = {
                            if (!granted) {
                                requestLocationPermission()
                            } else {
                                startScan()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(
                                if (scanning) R.string.wifi_scanning else R.string.wifi_scan,
                            ),
                        )
                    }
                    scanError?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            if (results.isEmpty()) {
                Text(
                    stringResource(R.string.wifi_no_results),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            results.forEach { result ->
                MaterialCard(modifier = Modifier.fillMaxWidth(), containerType = "low") {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(result.SSID.ifBlank { "<hidden>" }, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("RSSI ${result.level} dBm", style = MaterialTheme.typography.bodySmall)
                            Text("CH ${frequencyToChannel(result.frequency)}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(result.BSSID ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(result.capabilities ?: "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun WifiManager.readScanResults(context: Context): List<ScanResult> {
    // Runtime gate kept next to the suppressed platform call: scan results require FINE.
    val granted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    if (!granted) return emptyList()
    return scanResults.orEmpty()
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun WifiManager.startScanCompat(): Boolean = startScan()

private fun frequencyToChannel(frequency: Int): Int = when {
    frequency == 2484 -> 14
    frequency in 2412..2472 -> (frequency - 2407) / 5
    frequency in 5000..5900 -> (frequency - 5000) / 5
    // 5935 MHz is channel 2 in the 6 GHz band (5955 MHz is channel 1); handle it before the
    // general 6 GHz conversion.
    frequency == 5935 -> 2
    frequency in 5955..7115 -> (frequency - 5950) / 5
    else -> 0
}
