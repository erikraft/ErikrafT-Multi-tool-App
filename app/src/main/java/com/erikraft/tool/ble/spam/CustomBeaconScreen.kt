package com.erikraft.tool.ble.spam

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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import com.erikraft.tool.BluetoothHelper
import com.erikraft.tool.BluetoothPermissionGate
import com.erikraft.tool.ContinuitySpam
import com.erikraft.tool.ContinuityType
import com.erikraft.tool.EasySetupDevice
import com.erikraft.tool.EasySetupSpam
import com.erikraft.tool.FastPairSpam
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import com.erikraft.tool.Spammer
import com.erikraft.tool.SwiftPairSingleSpam

/** Beacon families the custom-name screen can drive. */
private enum class BeaconFamily { SWIFT_PAIR, APPLE_PROXIMITY, SAMSUNG_BUDS, SAMSUNG_WATCH, FAST_PAIR }

@Composable
fun CustomBeaconScreen(navController: NavController) {
    BluetoothPermissionGate(advertise = true, onBack = { navController.popBackStack() }) {
        CustomBeaconContent(navController)
    }
}

@Composable
private fun CustomBeaconContent(navController: NavController) {
    val context = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    val adapter = remember { BluetoothHelper.bluetoothAdapter }

    var family by remember { mutableStateOf(BeaconFamily.SWIFT_PAIR) }
    var name by remember { mutableStateOf("") }
    var renameAdapter by remember { mutableStateOf(false) }
    var spammer by remember { mutableStateOf<Spammer?>(null) }
    var counter by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var originalName by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { spammer?.stop() }
            try {
                originalName?.let { adapter?.name = it }
            } catch (_: SecurityException) {
                // Permission can be revoked while the screen is running.
            }
        }
    }

    fun start() {
        if (spammer != null) return
        val trimmed = name.trim().take(48)
        if (family == BeaconFamily.SWIFT_PAIR && trimmed.isEmpty()) {
            error = context.getString(R.string.ble_custom_name_required)
            return
        }
        error = null
        val created: Spammer = when (family) {
            BeaconFamily.SWIFT_PAIR -> SwiftPairSingleSpam(trimmed, isHeadphone = false)
            BeaconFamily.APPLE_PROXIMITY -> ContinuitySpam(ContinuityType.DEVICE)
            BeaconFamily.SAMSUNG_BUDS -> EasySetupSpam(EasySetupDevice.Type.BUDS)
            BeaconFamily.SAMSUNG_WATCH -> EasySetupSpam(EasySetupDevice.Type.WATCH)
            BeaconFamily.FAST_PAIR -> FastPairSpam()
        }
        created.setBlinkRunnable { main.post { counter++ } }
        if (renameAdapter && trimmed.isNotEmpty()) {
            try {
                if (originalName == null) originalName = adapter?.name
                adapter?.name = trimmed
            } catch (_: SecurityException) {
                // BLUETOOTH_CONNECT may have been revoked; beaconing still works.
            }
        }
        created.start()
        spammer = created
        status = context.getString(R.string.ble_custom_running)
    }

    fun stop() {
        runCatching { spammer?.stop() }
        spammer = null
        try {
            originalName?.let { adapter?.name = it }
        } catch (_: SecurityException) {
            // Permission can be revoked while the screen is running.
        }
        originalName = null
        status = context.getString(R.string.ble_custom_stopped)
    }

    BlurHeaderBox(
        title = stringResource(R.string.ble_custom_title),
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
                    Text(stringResource(R.string.ble_custom_target), fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BeaconFamily.entries.forEach { candidate ->
                            FilterChip(
                                selected = family == candidate,
                                onClick = { family = candidate },
                                enabled = spammer == null,
                                label = { Text(stringResource(candidate.labelRes())) },
                            )
                        }
                    }
                    Text(stringResource(family.helpRes()), style = MaterialTheme.typography.bodySmall)
                }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(48) },
                        enabled = spammer == null && family == BeaconFamily.SWIFT_PAIR,
                        label = { Text(stringResource(R.string.ble_custom_name)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.ble_custom_rename), fontWeight = FontWeight.Medium)
                            Text(
                                stringResource(R.string.ble_custom_rename_body),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = renameAdapter,
                            enabled = spammer == null,
                            onCheckedChange = { renameAdapter = it },
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = ::start,
                    enabled = spammer == null,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.ble_custom_start)) }
                OutlinedButton(
                    onClick = ::stop,
                    enabled = spammer != null,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.ble_custom_stop)) }
            }

            MaterialCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.ble_custom_count, counter), fontWeight = FontWeight.Bold)
                    status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }

            Text(stringResource(R.string.ble_custom_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun BeaconFamily.labelRes(): Int = when (this) {
    BeaconFamily.SWIFT_PAIR -> R.string.ble_custom_family_swift
    BeaconFamily.APPLE_PROXIMITY -> R.string.ble_custom_family_apple
    BeaconFamily.SAMSUNG_BUDS -> R.string.ble_custom_family_buds
    BeaconFamily.SAMSUNG_WATCH -> R.string.ble_custom_family_watch
    BeaconFamily.FAST_PAIR -> R.string.ble_custom_family_fast
}

private fun BeaconFamily.helpRes(): Int = when (this) {
    BeaconFamily.SWIFT_PAIR -> R.string.ble_custom_family_swift_body
    BeaconFamily.APPLE_PROXIMITY -> R.string.ble_custom_family_apple_body
    BeaconFamily.SAMSUNG_BUDS -> R.string.ble_custom_family_buds_body
    BeaconFamily.SAMSUNG_WATCH -> R.string.ble_custom_family_watch_body
    BeaconFamily.FAST_PAIR -> R.string.ble_custom_family_fast_body
}
