package com.erikraft.tool.ble.contacts

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeAdvertiser
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import java.util.UUID

private const val DEFAULT_CONTACT_SERVICE_UUID = "12345678-1234-5678-1234-56789abcdef0"

@SuppressLint("MissingPermission")
@Composable
fun BleContactShareScreen(navController: NavController) {
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.ble_contact_share_share)
    val handler = remember { Handler(Looper.getMainLooper()) }
    val bluetoothManager = remember(context) {
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    }
    var activeAdvertiser by remember { mutableStateOf<BluetoothLeAdvertiser?>(null) }

    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var website by remember { mutableStateOf("") }
    var uuidInput by remember { mutableStateOf(DEFAULT_CONTACT_SERVICE_UUID) }
    var vCard by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var beaconStatus by remember { mutableStateOf<String?>(null) }
    var advertising by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        beaconStatus = if (grants.values.all { it }) "Permission granted. Tap Start BLE beacon again."
        else context.getString(R.string.ble_contact_share_permission)
    }

    val callback = remember(handler) {
        object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                handler.post {
                    advertising = true
                    beaconStatus = context.getString(R.string.ble_contact_share_advertising)
                }
            }
            override fun onStartFailure(errorCode: Int) {
                handler.post {
                    advertising = false
                    beaconStatus = context.getString(R.string.ble_contact_share_advertising_failed, errorCode)
                }
            }
        }
    }

    DisposableEffect(activeAdvertiser, callback) {
        onDispose { runCatching { activeAdvertiser?.stopAdvertising(callback) } }
    }

    fun makeVCard(): String = BleContactPayload.encode(
        BleContact(name, phone, email, website)
    ).toString(Charsets.UTF_8)

    fun startBeacon() {
        if (Build.VERSION.SDK_INT >= 31) {
            val missing = listOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT
            ).filter { ActivityCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isNotEmpty()) {
                permissionLauncher.launch(missing.toTypedArray())
                return
            }
        }
        val uuid = runCatching { UUID.fromString(uuidInput.trim()) }.getOrNull()
        val advertiser = runCatching { bluetoothManager?.adapter?.bluetoothLeAdvertiser }.getOrNull()
        if (uuid == null || advertiser == null) {
            beaconStatus = context.getString(R.string.ble_contact_share_unavailable)
            return
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW)
            .setConnectable(false)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .addServiceUuid(android.os.ParcelUuid(uuid))
            .setIncludeDeviceName(false)
            .build()
        runCatching {
            advertiser.startAdvertising(settings, data, callback)
            activeAdvertiser = advertiser
        }.onFailure { beaconStatus = it.localizedMessage ?: it.javaClass.simpleName }
    }

    fun stopBeacon() {
        runCatching { activeAdvertiser?.stopAdvertising(callback) }
        activeAdvertiser = null
        advertising = false
        beaconStatus = null
    }

    val qrBitmap = remember(vCard) {
        vCard?.let { payload ->
            runCatching {
                val matrix = MultiFormatWriter().encode(payload, BarcodeFormat.QR_CODE, 480, 480)
                Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888).also { bitmap ->
                    for (x in 0 until 480) for (y in 0 until 480) {
                        bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
                    }
                }
            }.getOrNull()
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.ble_contact_share_title),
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
                    Text(stringResource(R.string.ble_contact_share_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(name, { name = it.take(80) }, label = { Text(stringResource(R.string.ble_contact_share_name)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(phone, { phone = it.take(32) }, label = { Text(stringResource(R.string.ble_contact_share_phone)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(email, { email = it.take(254) }, label = { Text(stringResource(R.string.ble_contact_share_email)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(website, { website = it.take(2048) }, label = { Text(stringResource(R.string.ble_contact_share_website)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(
                        onClick = {
                            runCatching { makeVCard() }.onSuccess { vCard = it; error = null }
                                .onFailure { vCard = null; error = context.getString(R.string.ble_contact_share_invalid) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.ble_contact_share_generate)) }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    vCard?.let { payload ->
                        Text(stringResource(R.string.ble_contact_share_ready), color = MaterialTheme.colorScheme.primary)
                        qrBitmap?.let {
                            Image(it.asImageBitmap(), contentDescription = "Contact QR code", modifier = Modifier.fillMaxWidth())
                        }
                        Button(
                            onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/vcard"
                                    putExtra(Intent.EXTRA_TEXT, payload)
                                }
                                context.startActivity(Intent.createChooser(intent, shareTitle))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(shareTitle) }
                    }
                }
            }
            MaterialCard(modifier = Modifier.fillMaxWidth(), accentColor = MaterialTheme.colorScheme.primary) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("BLE advertisement", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = uuidInput, onValueChange = { uuidInput = it.take(36) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.ble_contact_share_uuid)) },
                        singleLine = true,
                    )
                    Text(stringResource(R.string.ble_contact_share_beacon_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { startBeacon() }, enabled = !advertising, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ble_contact_share_start))
                    }
                    Button(onClick = { stopBeacon() }, enabled = advertising, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ble_contact_share_stop))
                    }
                    beaconStatus?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}
