package com.erikraft.tool.flipper

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.UUID

/**
 * Minimal BLE UART client. It connects to any peripheral that exposes a writable characteristic
 * and a notify/indicate characteristic — which covers the Flipper Zero BLE serial profile and
 * generic BLE-UART boards. It does not assume a vendor-specific RPC schema; it moves bytes.
 */
class FlipperBleBridge(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onDevice(device: BluetoothDevice, name: String?, address: String, rssi: Int)
        fun onState(state: String)
        fun onData(bytes: ByteArray)
        fun onError(message: String)
    }

    private val manager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = manager?.adapter

    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var notifyCharacteristic: BluetoothGattCharacteristic? = null

    @SuppressLint("MissingPermission")
    fun isReady(): Boolean {
        val permissionGranted = if (Build.VERSION.SDK_INT >= 31) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
        return adapter?.isEnabled == true && permissionGranted
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        val adapter = adapter ?: run {
            listener.onError("Bluetooth is unavailable.")
            return
        }
        if (!adapter.isEnabled) {
            listener.onError("Bluetooth is off.")
            return
        }
        adapter.bluetoothLeScanner?.startScan(scanCallback)
            ?: listener.onError("BLE scanner is unavailable.")
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            listener.onDevice(result.device, name, result.device.address, result.rssi)
        }

        override fun onScanFailed(errorCode: Int) {
            listener.onError("BLE scan failed: $errorCode")
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        stopScan()
        close()
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    listener.onState("Connected; discovering services")
                    gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    listener.onState("Disconnected")
                    close()
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                listener.onError("Service discovery failed: $status")
                return
            }
            writeCharacteristic = null
            notifyCharacteristic = null
            for (service in gatt.services) {
                for (characteristic in service.characteristics) {
                    val properties = characteristic.properties
                    if (writeCharacteristic == null &&
                        properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                    ) {
                        writeCharacteristic = characteristic
                    }
                    if (notifyCharacteristic == null &&
                        properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                            BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                    ) {
                        notifyCharacteristic = characteristic
                    }
                }
            }
            notifyCharacteristic?.let { enableNotifications(gatt, it) }
            listener.onState(
                if (writeCharacteristic != null) "Ready" else "No writable characteristic found",
            )
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            listener.onData(characteristic.value ?: ByteArray(0))
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS) listener.onError("Write failed: $status")
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(CLIENT_CONFIG_UUID) ?: return
        if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }

    @SuppressLint("MissingPermission")
    fun send(payload: ByteArray) {
        val gatt = gatt ?: run {
            listener.onError("Not connected.")
            return
        }
        val characteristic = writeCharacteristic ?: run {
            listener.onError("No writable characteristic.")
            return
        }
        require(payload.size <= MAX_WRITE_BYTES) { "Payload exceeds $MAX_WRITE_BYTES bytes." }
        if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeCharacteristic(
                characteristic,
                payload,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            )
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = payload
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }
    }

    @SuppressLint("MissingPermission")
    fun close() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        writeCharacteristic = null
        notifyCharacteristic = null
    }

    companion object {
        private val CLIENT_CONFIG_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val MAX_WRITE_BYTES = 512
    }
}