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
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.ArrayDeque
import java.util.UUID

/**
 * Serial-over-BLE transport for the Flipper Zero BLE profile and generic BLE-UART boards.
 *
 * The transport owns a single GATT session at a time. Every callback is matched against the
 * session that produced it, so a late disconnect or descriptor callback from an old connection
 * can never tear down or mutate a replacement connection. Writes are serialized: acknowledged
 * writes wait for [BluetoothGattCallback.onCharacteristicWrite] before the next chunk is
 * submitted, and write-without-response chunks are paced. Payloads larger than the negotiated
 * MTU are split into MTU-sized chunks instead of being silently truncated.
 *
 * Characteristic selection prefers the Flipper Zero UART pair when it is present, then falls
 * back to the first writable and first notify/indicate characteristic. The caller can also
 * pin explicit UUIDs, which the screen exposes as advanced fields.
 */
class FlipperBleBridge(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onDevice(device: BluetoothDevice, name: String?, address: String, rssi: Int)
        fun onScanning(scanning: Boolean)
        fun onState(state: String)
        fun onData(bytes: ByteArray)
        fun onError(message: String)
    }

    private val manager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = manager?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    private class Session(val gatt: BluetoothGatt, val id: Long) {
        var preferredWriteUuid: UUID? = null
        var preferredNotifyUuid: UUID? = null
        var writeCharacteristic: BluetoothGattCharacteristic? = null
        var notifyCharacteristic: BluetoothGattCharacteristic? = null
        var mtu = DEFAULT_MTU
        var ready = false
        var cccdPending = false
        var closed = false
        val pendingChunks = ArrayDeque<ByteArray>()
        var pumping = false
        var queuedBytes = 0
    }

    private var activeSession: Session? = null
    private var sessionCounter = 0L

    @SuppressLint("MissingPermission")
    fun isReady(): Boolean {
        if (adapter?.isEnabled != true) return false
        val permissionGranted = if (Build.VERSION.SDK_INT >= 31) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
        return permissionGranted
    }

    /** Starts scanning. Returns false when the platform rejected the request. */
    @SuppressLint("MissingPermission")
    fun startScan(): Boolean {
        val adapter = adapter ?: run {
            listener.onError("Bluetooth is unavailable.")
            return false
        }
        if (!adapter.isEnabled) {
            listener.onError("Bluetooth is off.")
            return false
        }
        if (!isReady()) {
            listener.onError("Bluetooth scan permission is not granted.")
            return false
        }
        val scanner = adapter.bluetoothLeScanner ?: run {
            listener.onError("BLE scanner is unavailable.")
            return false
        }
        return try {
            scanner.startScan(scanCallback)
            listener.onScanning(true)
            true
        } catch (error: SecurityException) {
            listener.onError(error.localizedMessage ?: "BLE scan permission denied.")
            false
        } catch (error: RuntimeException) {
            listener.onError(error.localizedMessage ?: "BLE scan could not start.")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        listener.onScanning(false)
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!isReady()) return
            val name = result.scanRecord?.deviceName
                ?: runCatching { result.device.name }.getOrNull()
            listener.onDevice(result.device, name, result.device.address, result.rssi)
        }

        override fun onScanFailed(errorCode: Int) {
            listener.onScanning(false)
            listener.onError("BLE scan failed: $errorCode")
        }
    }

    /** Connects to a peripheral, replacing any previous session. */
    @SuppressLint("MissingPermission")
    fun connect(
        device: BluetoothDevice,
        writeUuidParam: UUID? = null,
        notifyUuidParam: UUID? = null,
    ): Boolean {
        stopScan()
        close()
        val gatt = try {
            device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        } catch (error: SecurityException) {
            listener.onError(error.localizedMessage ?: "Bluetooth connect permission denied.")
            return false
        } catch (error: RuntimeException) {
            listener.onError(error.localizedMessage ?: "Could not connect to the device.")
            return false
        } ?: run {
            listener.onError("Could not connect to the device.")
            return false
        }
        synchronized(lock) {
            sessionCounter += 1
            activeSession = Session(gatt, sessionCounter).apply {
                preferredWriteUuid = writeUuidParam
                preferredNotifyUuid = notifyUuidParam
            }
        }
        return true
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val session = sessionFor(gatt) ?: return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail(session, "Connection error $status")
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    listener.onState("Connected; discovering services")
                    runCatching { gatt.requestMtu(517) }
                    if (!runCatching { gatt.discoverServices() }.getOrDefault(false)) {
                        fail(session, "Service discovery could not start.")
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    teardown(session)
                    listener.onScanning(false)
                    listener.onState("Disconnected")
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val session = sessionFor(gatt) ?: return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail(session, "Service discovery failed: $status")
                return
            }
            val characteristics = gatt.services.flatMap { it.characteristics }
            val write = session.preferredWriteUuid?.let { uuid ->
                characteristics.firstOrNull { it.uuid == uuid }
            } ?: characteristics.firstOrNull { it.uuid == FLIPPER_WRITE_UUID && isWritable(it) }
                ?: characteristics.firstOrNull { isWritable(it) }
            val notify = session.preferredNotifyUuid?.let { uuid ->
                characteristics.firstOrNull { it.uuid == uuid }
            } ?: characteristics.firstOrNull {
                it.uuid == FLIPPER_NOTIFY_UUID && it !== write && isNotifiable(it)
            } ?: characteristics.firstOrNull { it !== write && isNotifiable(it) }

            if (write == null) {
                fail(session, "No writable characteristic found; connection released.")
                return
            }
            if (notify == null) {
                fail(session, "No notify/indicate characteristic found; connection released.")
                return
            }

            synchronized(lock) {
                if (activeSession !== session) return
                session.writeCharacteristic = write
                session.notifyCharacteristic = notify
            }

            if (!runCatching { gatt.setCharacteristicNotification(notify, true) }
                    .getOrDefault(false)) {
                fail(session, "Could not enable notifications; connection released.")
                return
            }
            val descriptor = notify.getDescriptor(CLIENT_CONFIG_UUID)
            if (descriptor == null) {
                fail(session, "Notify characteristic has no CCCD descriptor; connection released.")
                return
            }
            val value = when {
                notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ->
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                notify.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 ->
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                else -> null
            }
            if (value == null) {
                fail(session, "Notify characteristic supports neither notifications nor indications.")
                return
            }
            session.cccdPending = true
            val submitted = if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
            if (!submitted) {
                fail(session, "CCCD descriptor write was not submitted; connection released.")
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            val session = sessionFor(gatt) ?: return
            if (descriptor.uuid != CLIENT_CONFIG_UUID || !session.cccdPending) return
            session.cccdPending = false
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail(session, "CCCD descriptor write failed: $status")
                return
            }
            synchronized(lock) {
                if (activeSession !== session) return
                session.ready = true
            }
            val writeUuid = session.writeCharacteristic?.uuid
            val notifyUuid = session.notifyCharacteristic?.uuid
            listener.onState(
                "Ready; write=$writeUuid notify=$notifyUuid mtu=${session.mtu}",
            )
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            val session = sessionFor(gatt) ?: return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                synchronized(lock) {
                    if (activeSession === session) session.mtu = mtu.coerceAtLeast(DEFAULT_MTU)
                }
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            val session = sessionFor(gatt) ?: return
            if (characteristic.uuid != session.notifyCharacteristic?.uuid) return
            val value = characteristic.value ?: return
            listener.onData(value.copyOf())
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            val session = sessionFor(gatt) ?: return
            if (characteristic.uuid != session.notifyCharacteristic?.uuid) return
            listener.onData(value.copyOf())
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            val session = sessionFor(gatt) ?: return
            if (characteristic.uuid != session.writeCharacteristic?.uuid) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail(session, "Write failed: $status")
                return
            }
            synchronized(lock) {
                if (activeSession !== session) return
                if (session.pendingChunks.isNotEmpty()) {
                    session.queuedBytes -= session.pendingChunks.removeFirst().size
                }
                // Keep `pumping` asserted: the queue may still hold chunks and a concurrent
                // send() must not start a second pump. pump() clears it when the queue drains.
            }
            pump(session)
        }
    }

    /**
     * Queues [payload] for transmission. Returns a failure when no ready session exists, the
     * payload is too large, or the bounded queue is full; the screen must not log a TX line in
     * that case.
     */
    @SuppressLint("MissingPermission")
    fun send(payload: ByteArray): Result<Unit> {
        if (payload.isEmpty()) return Result.failure(IllegalArgumentException("Empty payload."))
        if (payload.size > MAX_SEND_BYTES) {
            return Result.failure(
                IllegalArgumentException("Payload exceeds $MAX_SEND_BYTES bytes."),
            )
        }
        val session = synchronized(lock) { activeSession }
            ?: return Result.failure(IllegalStateException("Not connected."))
        if (!session.ready || session.closed) {
            return Result.failure(IllegalStateException("BLE session is not ready."))
        }
        val chunkSize = (session.mtu - ATT_OVERHEAD).coerceIn(MIN_CHUNK_BYTES, MAX_CHUNK_BYTES)
        return synchronized(lock) {
            if (activeSession !== session || !session.ready) {
                return@synchronized Result.failure(IllegalStateException("BLE session closed."))
            }
            if (session.queuedBytes + payload.size > MAX_QUEUED_BYTES) {
                return@synchronized Result.failure(
                    IllegalStateException("BLE write queue is full; wait for the pending write."),
                )
            }
            var offset = 0
            while (offset < payload.size) {
                val end = minOf(offset + chunkSize, payload.size)
                val chunk = payload.copyOfRange(offset, end)
                session.pendingChunks.addLast(chunk)
                session.queuedBytes += chunk.size
                offset = end
            }
            val start = !session.pumping
            if (start) session.pumping = true
            if (start) mainHandler.post { pump(session) }
            Result.success(Unit)
        }
    }

    @SuppressLint("MissingPermission")
    private fun pump(session: Session) {
        val submission = synchronized(lock) {
            if (activeSession !== session || session.closed || !session.ready) return
            val chunk = session.pendingChunks.peekFirst()
                ?: run {
                    session.pumping = false
                    return
                }
            val characteristic = session.writeCharacteristic
                ?: run {
                    session.pumping = false
                    return
                }
            val writeType = if (
                (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
            ) {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            }
            if (!submitWrite(session.gatt, characteristic, chunk, writeType)) {
                session.pendingChunks.clear()
                session.queuedBytes = 0
                session.pumping = false
                null
            } else {
                WriteSubmission(writeType)
            }
        } ?: run {
            fail(session, "Write submission failed; connection released.")
            return
        }

        if (submission.writeType == BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
            // There is no completion callback for write-without-response. Pace the next chunk so
            // the controller buffer cannot overflow, and keep the session blocked until the queue
            // drains.
            val more = synchronized(lock) {
                if (activeSession !== session) return
                if (session.pendingChunks.isNotEmpty()) {
                    session.queuedBytes -= session.pendingChunks.removeFirst().size
                }
                val hasMore = session.pendingChunks.isNotEmpty()
                if (!hasMore) session.pumping = false
                hasMore
            }
            if (more) mainHandler.postDelayed({ pump(session) }, NO_RESPONSE_PACING_MS)
        }
    }

    @SuppressLint("MissingPermission")
    private fun submitWrite(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        chunk: ByteArray,
        writeType: Int,
    ): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 33) {
            gatt.writeCharacteristic(characteristic, chunk, writeType) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = writeType
            @Suppress("DEPRECATION")
            characteristic.value = chunk
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }
    }.getOrDefault(false)

    private data class WriteSubmission(val writeType: Int)

    private fun sessionFor(gatt: BluetoothGatt): Session? =
        synchronized(lock) { activeSession?.takeIf { it.gatt === gatt && !it.closed } }

    private fun isWritable(characteristic: BluetoothGattCharacteristic): Boolean =
        (characteristic.properties and (
            BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
            )) != 0

    private fun isNotifiable(characteristic: BluetoothGattCharacteristic): Boolean =
        (characteristic.properties and (
            BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                BluetoothGattCharacteristic.PROPERTY_INDICATE
            )) != 0

    private fun fail(session: Session, message: String) {
        teardown(session)
        listener.onError(message)
        listener.onState("Failed: $message")
    }

    @SuppressLint("MissingPermission")
    private fun teardown(session: Session) {
        val owned = synchronized(lock) {
            if (activeSession !== session) return
            activeSession = null
            session.closed = true
            session.ready = false
            session.pendingChunks.clear()
            session.queuedBytes = 0
            session.pumping = false
            true
        }
        if (!owned) return
        runCatching { session.gatt.disconnect() }
        runCatching { session.gatt.close() }
    }

    @SuppressLint("MissingPermission")
    fun close() {
        val session = synchronized(lock) {
            val current = activeSession
            activeSession = null
            current?.let {
                it.closed = true
                it.ready = false
                it.pendingChunks.clear()
                it.queuedBytes = 0
                it.pumping = false
            }
            current
        }
        session ?: return
        runCatching { session.gatt.disconnect() }
        runCatching { session.gatt.close() }
        listener.onScanning(false)
    }

    companion object {
        private val CLIENT_CONFIG_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private val FLIPPER_WRITE_UUID =
            UUID.fromString("19ed82ae-ed21-4c9d-4145-228e62fe000a")
        private val FLIPPER_NOTIFY_UUID =
            UUID.fromString("19ed82ae-ed21-4c9d-4145-228e62fe000b")
        const val MAX_SEND_BYTES = 4096
        const val MAX_QUEUED_BYTES = 8192
        private const val DEFAULT_MTU = 23
        private const val ATT_OVERHEAD = 3
        private const val MIN_CHUNK_BYTES = 20
        private const val MAX_CHUNK_BYTES = 512
        private const val NO_RESPONSE_PACING_MS = 25L
    }
}
