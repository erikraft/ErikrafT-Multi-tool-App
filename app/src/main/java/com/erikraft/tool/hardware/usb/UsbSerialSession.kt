package com.erikraft.tool.hardware.usb

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class UsbSerialSettings(
    val baudRate: Int = 115200,
    val dataBits: Int = 8,
    val stopBits: StopBits = StopBits.ONE,
    val parity: Parity = Parity.NONE
) {
    init {
        require(baudRate in MIN_BAUD_RATE..MAX_BAUD_RATE) {
            "Baud rate must be between $MIN_BAUD_RATE and $MAX_BAUD_RATE."
        }
        require(dataBits in MIN_DATA_BITS..MAX_DATA_BITS) {
            "Data bits must be between $MIN_DATA_BITS and $MAX_DATA_BITS."
        }
    }

    enum class StopBits(val libraryValue: Int) {
        ONE(UsbSerialPort.STOPBITS_1),
        ONE_POINT_FIVE(UsbSerialPort.STOPBITS_1_5),
        TWO(UsbSerialPort.STOPBITS_2)
    }

    enum class Parity(val libraryValue: Int) {
        NONE(UsbSerialPort.PARITY_NONE),
        ODD(UsbSerialPort.PARITY_ODD),
        EVEN(UsbSerialPort.PARITY_EVEN),
        MARK(UsbSerialPort.PARITY_MARK),
        SPACE(UsbSerialPort.PARITY_SPACE)
    }

    companion object {
        const val MIN_BAUD_RATE = 300
        const val MAX_BAUD_RATE = 2_000_000
        const val MIN_DATA_BITS = 5
        const val MAX_DATA_BITS = 8
        const val MAX_WRITE_BYTES = 4096
        const val MAX_PENDING_WRITE_BYTES = 4096
    }
}

data class UsbSerialDeviceInfo(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturerName: String?,
    val productName: String?,
    val portCount: Int
)

interface UsbSerialSessionListener {
    fun onBytesReceived(bytes: ByteArray)
    fun onConnectionError(error: Exception)
}

/** Raised when accepting a write would exceed the session's aggregate pending-byte limit. */
class UsbSerialWriteQueueFullException(capacityBytes: Int) :
    IOException("The USB-Serial transmit queue is full. Pending data is limited to $capacityBytes bytes.")

/**
 * Thread-safe, byte-bounded queue. The pending count includes both queued payloads and the
 * payload currently being written, and is released only after the port write completes.
 */
internal class BoundedWriteQueue(private val capacityBytes: Int) {
    private val lock = ReentrantLock()
    private val notEmpty = lock.newCondition()
    private val queue = ArrayDeque<ByteArray>()
    private var pendingBytes = 0
    private var closed = false

    init {
        require(capacityBytes > 0) { "Queue capacity must be positive." }
    }

    val pendingByteCount: Int
        get() = lock.withLock { pendingBytes }

    fun offer(bytes: ByteArray): Boolean = lock.withLock {
        if (closed || bytes.isEmpty() || bytes.size > capacityBytes - pendingBytes) {
            return@withLock false
        }

        val payload = bytes.copyOf()
        queue.addLast(payload)
        pendingBytes += payload.size
        notEmpty.signal()
        true
    }

    @Throws(InterruptedException::class)
    fun take(): ByteArray? = lock.withLock {
        while (queue.isEmpty() && !closed) {
            notEmpty.await()
        }
        if (closed) null else queue.removeFirst()
    }

    fun complete(byteCount: Int) = lock.withLock {
        require(byteCount >= 0) { "Completed byte count cannot be negative." }
        pendingBytes = (pendingBytes - byteCount).coerceAtLeast(0)
    }

    fun close() = lock.withLock {
        closed = true
        queue.clear()
        pendingBytes = 0
        notEmpty.signalAll()
    }
}

/**
 * USB Host serial transport for supported Arduino boards and USB-UART bridges.
 *
 * The caller must request Android's per-device USB permission before connect().
 * Listener callbacks run on worker threads. This session does not explicitly toggle DTR/RTS;
 * driver initialization while opening a port may change those lines and potentially reset a board.
 */
class UsbSerialSession(
    context: Context,
    private val listener: UsbSerialSessionListener
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
        ?: throw IllegalStateException("Android USB Host service is unavailable.")

    private var activePort: UsbSerialPort? = null
    private var activeConnection: UsbDeviceConnection? = null
    private var ioManager: SerialInputOutputManager? = null
    private var pendingWriteQueue: BoundedWriteQueue? = null
    private var writeWorker: Thread? = null

    @Synchronized
    fun discoverSupportedDevices(): List<UsbSerialDeviceInfo> {
        return UsbSerialProber.getDefaultProber()
            .findAllDrivers(usbManager)
            .map { driver ->
                val device = driver.device
                UsbSerialDeviceInfo(
                    deviceName = device.deviceName,
                    vendorId = device.vendorId,
                    productId = device.productId,
                    manufacturerName = device.manufacturerName,
                    productName = device.productName,
                    portCount = driver.ports.size
                )
            }
    }

    @Synchronized
    @Throws(IOException::class, SecurityException::class, IllegalArgumentException::class)
    fun connect(device: UsbDevice, settings: UsbSerialSettings = UsbSerialSettings()) {
        close()

        val attachedDevice = usbManager.deviceList[device.deviceName]
            ?: throw IllegalArgumentException("The selected USB device is no longer connected.")
        require(attachedDevice.deviceId == device.deviceId) {
            "The selected USB device changed. Discover connected devices again."
        }
        if (!usbManager.hasPermission(attachedDevice)) {
            throw SecurityException("Android USB permission has not been granted for this device.")
        }

        val driver = UsbSerialProber.getDefaultProber().probeDevice(attachedDevice)
            ?: throw IllegalArgumentException("No supported USB-Serial driver was found for this device.")
        val port = driver.ports.firstOrNull()
            ?: throw IllegalArgumentException("The USB-Serial driver did not expose a serial port.")
        val connection = usbManager.openDevice(attachedDevice)
            ?: throw IOException("Android could not open the selected USB device.")

        var manager: SerialInputOutputManager? = null
        try {
            port.open(connection)
            port.setParameters(
                settings.baudRate,
                settings.dataBits,
                settings.stopBits.libraryValue,
                settings.parity.libraryValue
            )

            val queue = BoundedWriteQueue(UsbSerialSettings.MAX_PENDING_WRITE_BYTES)
            val managerHolder = arrayOfNulls<SerialInputOutputManager>(1)
            val newManager = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) {
                    listener.onBytesReceived(data.copyOf())
                }

                override fun onRunError(error: Exception) {
                    managerHolder[0]?.let { handleRunError(it, error) }
                }
            })
            managerHolder[0] = newManager
            // Publish the session before starting worker threads so an early error callback can
            // identify and invalidate this exact manager.
            manager = newManager
            activePort = port
            activeConnection = connection
            ioManager = newManager
            pendingWriteQueue = queue

            // The library's writeAsync buffer has no completion callback. Writes therefore use
            // our own byte-bounded queue and a single port writer instead of that internal buffer.
            newManager.start()
            if (newManager.getState() != SerialInputOutputManager.State.RUNNING) {
                throw IOException("The USB-Serial I/O manager did not enter the running state.")
            }

            val worker = Thread(
                { runWriteLoop(newManager, port, queue) },
                "UsbSerialSession_write"
            )
            writeWorker = worker
            worker.start()
        } catch (error: Exception) {
            if (manager != null) {
                close()
            } else {
                closePort(port, connection)
            }
            throw error
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun write(bytes: ByteArray) {
        require(bytes.isNotEmpty()) { "Serial data must not be empty." }
        require(bytes.size <= UsbSerialSettings.MAX_WRITE_BYTES) {
            "A single serial write cannot exceed ${UsbSerialSettings.MAX_WRITE_BYTES} bytes."
        }

        val manager = ioManager ?: throw IllegalStateException("No USB-Serial session is connected.")
        if (manager.getState() != SerialInputOutputManager.State.RUNNING) {
            throw IllegalStateException("The USB-Serial session is not running.")
        }

        val queue = pendingWriteQueue ?: throw IllegalStateException("The USB-Serial session is not accepting writes.")
        if (!queue.offer(bytes)) {
            throw UsbSerialWriteQueueFullException(UsbSerialSettings.MAX_PENDING_WRITE_BYTES)
        }
    }

    private fun runWriteLoop(
        manager: SerialInputOutputManager,
        port: UsbSerialPort,
        queue: BoundedWriteQueue
    ) {
        while (!Thread.currentThread().isInterrupted) {
            val bytes = try {
                queue.take()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            } ?: return

            try {
                val isActive = synchronized(this) { ioManager === manager }
                if (!isActive) return
                port.write(bytes, 0)
            } catch (error: Exception) {
                handleRunError(manager, error)
                return
            } finally {
                queue.complete(bytes.size)
            }
        }
    }

    private fun handleRunError(manager: SerialInputOutputManager, error: Exception) {
        val resources = synchronized(this) {
            // A delayed callback from a previous manager must not tear down a replacement session.
            if (ioManager !== manager) return

            val failedResources = Triple(activePort, activeConnection, writeWorker)
            ioManager = null
            activePort = null
            activeConnection = null
            pendingWriteQueue?.close()
            pendingWriteQueue = null
            writeWorker = null
            failedResources
        }

        manager.stop()
        resources.third?.interrupt()
        closePort(resources.first, resources.second)
        runCatching { listener.onConnectionError(error) }
    }

    @Synchronized
    fun isConnected(): Boolean = ioManager?.getState() == SerialInputOutputManager.State.RUNNING

    @Synchronized
    override fun close() {
        val manager = ioManager
        val port = activePort
        val connection = activeConnection
        val queue = pendingWriteQueue
        val worker = writeWorker

        ioManager = null
        activePort = null
        activeConnection = null
        pendingWriteQueue = null
        writeWorker = null

        queue?.close()
        manager?.stop()
        worker?.interrupt()
        closePort(port, connection)
    }

    private fun closePort(port: UsbSerialPort?, connection: UsbDeviceConnection?) {
        try {
            port?.close()
        } catch (_: Exception) {
            connection?.close()
        }
    }
}
