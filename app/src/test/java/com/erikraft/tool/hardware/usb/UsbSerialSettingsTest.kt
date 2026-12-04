package com.erikraft.tool.hardware.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class UsbSerialSettingsTest {
    @Test
    fun acceptsCommonArduinoSerialConfiguration() {
        val settings = UsbSerialSettings(baudRate = 115200, dataBits = 8)

        assertEquals(115200, settings.baudRate)
        assertEquals(8, settings.dataBits)
        assertEquals(UsbSerialSettings.StopBits.ONE, settings.stopBits)
        assertEquals(UsbSerialSettings.Parity.NONE, settings.parity)
    }

    @Test
    fun rejectsBaudRateOutsideSupportedBounds() {
        assertThrows(IllegalArgumentException::class.java) {
            UsbSerialSettings(baudRate = UsbSerialSettings.MIN_BAUD_RATE - 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            UsbSerialSettings(baudRate = UsbSerialSettings.MAX_BAUD_RATE + 1)
        }
    }

    @Test
    fun rejectsInvalidDataBitCounts() {
        assertThrows(IllegalArgumentException::class.java) {
            UsbSerialSettings(dataBits = UsbSerialSettings.MIN_DATA_BITS - 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            UsbSerialSettings(dataBits = UsbSerialSettings.MAX_DATA_BITS + 1)
        }
    }
}
