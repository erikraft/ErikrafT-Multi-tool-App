package com.droid.dolphy.hardware.usb

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import java.io.IOException
import java.nio.BufferOverflowException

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
        const val MAX_PENDING_WRITE_BYTES = 16 * 1024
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

/**
 * USB Host serial transport for supported Arduino boards and USB-UART bridges.
 *
 * The caller must request Android's per-device USB permission before connect().
 * Listener callbacks run on the serial I/O worker thread. DTR/RTS are not changed
 * automatically because doing so can reset or change the state of development boards.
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

        try {
            port.open(connection)
            port.setParameters(
                settings.baudRate,
                settings.dataBits,
                settings.stopBits.libraryValue,
                settings.parity.libraryValue
            )
            val manager = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
                override fun onNewData(data: ByteArray) {
                    listener.onBytesReceived(data.copyOf())
                }

                override fun onRunError(error: Exception) {
                    listener.onConnectionError(error)
                }
            })
            manager.setWriteBufferSize(UsbSerialSettings.MAX_PENDING_WRITE_BYTES)
            manager.start()

            activePort = port
            activeConnection = connection
            ioManager = manager
        } catch (error: Exception) {
            try {
                port.close()
            } catch (_: Exception) {
                connection.close()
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
        try {
            manager.writeAsync(bytes.copyOf())
        } catch (error: BufferOverflowException) {
            throw IOException("The USB-Serial transmit queue is full. Wait for pending data to drain.", error)
        }
    }

    @Synchronized
    fun isConnected(): Boolean = ioManager?.getState() == SerialInputOutputManager.State.RUNNING

    @Synchronized
    override fun close() {
        val manager = ioManager
        val port = activePort
        val connection = activeConnection

        ioManager = null
        activePort = null
        activeConnection = null

        manager?.stop()
        try {
            port?.close()
        } catch (_: Exception) {
            connection?.close()
        }
    }
}
