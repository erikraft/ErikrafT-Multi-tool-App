package com.erikraft.tool.hardware.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class HardwareBridgeFramesTest {

    @Test
    fun roundTripsFrame() {
        val payload = byteArrayOf(0x43, 0x39, 0x00, 0x7F)
        val encoded = HardwareBridgeFrames.encode(
            sequence = 7,
            command = HardwareBridgeFrames.Command.CC1101_TX,
            payload = payload,
        )

        val decoded = HardwareBridgeFrames.decode(encoded)

        assertNotNull(decoded)
        assertEquals(7, decoded!!.sequence)
        assertEquals(HardwareBridgeFrames.Command.CC1101_TX, decoded.command)
        assertArrayEquals(payload, decoded.payload)
    }

    @Test
    fun roundTripsEmptyPayload() {
        val encoded = HardwareBridgeFrames.encode(0, HardwareBridgeFrames.Command.PING)
        val decoded = HardwareBridgeFrames.decode(encoded)

        assertNotNull(decoded)
        assertEquals(HardwareBridgeFrames.Command.PING, decoded!!.command)
        assertEquals(0, decoded.payload.size)
    }

    @Test
    fun rejectsCorruptedCrc() {
        val encoded = HardwareBridgeFrames.encode(1, HardwareBridgeFrames.Command.DEVICE_INFO)
        encoded[encoded.lastIndex] = (encoded.last().toInt() xor 0xFF).toByte()

        assertNull(HardwareBridgeFrames.decode(encoded))
    }

    @Test
    fun rejectsWrongMagic() {
        val encoded = HardwareBridgeFrames.encode(1, HardwareBridgeFrames.Command.PING)
        encoded[0] = 'X'.code.toByte()

        assertNull(HardwareBridgeFrames.decode(encoded))
    }

    @Test
    fun rejectsTruncatedFrame() {
        val encoded = HardwareBridgeFrames.encode(
            sequence = 3,
            command = HardwareBridgeFrames.Command.ONEWIRE_READ,
            payload = byteArrayOf(1, 2, 3),
        )

        assertNull(HardwareBridgeFrames.decode(encoded.copyOf(encoded.size - 1)))
    }

    @Test
    fun rejectsUnknownCommand() {
        val encoded = HardwareBridgeFrames.encode(1, HardwareBridgeFrames.Command.PING)
        encoded[6] = 0x7F
        // Recompute a valid CRC for the tampered command so only the command lookup can fail.
        val body = encoded.copyOfRange(0, encoded.size - 2)
        val crc = HardwareBridgeFrames.crc16(body)
        encoded[encoded.size - 2] = (crc and 0xFF).toByte()
        encoded[encoded.size - 1] = ((crc ushr 8) and 0xFF).toByte()

        assertNull(HardwareBridgeFrames.decode(encoded))
    }
}