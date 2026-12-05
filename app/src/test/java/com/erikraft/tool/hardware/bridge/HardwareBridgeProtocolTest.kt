package com.erikraft.tool.hardware.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class HardwareBridgeProtocolTest {
    @Test fun encodesSupportedArduinoCommand() {
        assertArrayEquals("LED_ON\r\n".toByteArray(Charsets.US_ASCII),
            HardwareBridgeProtocol.encodeCommand(HardwareBridgeTarget.ARDUINO, "led_on"))
    }

    @Test fun mapsFlipperCommandToCliSyntax() {
        assertEquals("device_info\r\n",
            HardwareBridgeProtocol.encodeCommand(HardwareBridgeTarget.FLIPPER_ZERO, "DEVICE_INFO").toString(Charsets.US_ASCII))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsArbitraryArduinoInput() {
        HardwareBridgeProtocol.encodeCommand(HardwareBridgeTarget.ARDUINO, "LED_ON; rm -rf /")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnlistedFlipperCommand() {
        HardwareBridgeProtocol.encodeCommand(HardwareBridgeTarget.FLIPPER_ZERO, "gpio set PA7 1")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsControlCharacters() {
        HardwareBridgeProtocol.encodeCommand(HardwareBridgeTarget.ARDUINO, "LED_ON\nGET_STATUS")
    }

    @Test fun mapsFlipperOneInspectionCommand() {
        assertEquals("uname -a\r\n",
            HardwareBridgeProtocol.encodeCommand(HardwareBridgeTarget.FLIPPER_ONE, "UNAME").toString(Charsets.US_ASCII))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsArbitraryFlipperOneShell() {
        HardwareBridgeProtocol.encodeCommand(HardwareBridgeTarget.FLIPPER_ONE, "rm -rf /")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsChainedFlipperOneCommand() {
        HardwareBridgeProtocol.encodeCommand(HardwareBridgeTarget.FLIPPER_ONE, "UNAME; reboot")
    }
}
