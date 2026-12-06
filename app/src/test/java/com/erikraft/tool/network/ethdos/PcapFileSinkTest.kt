package com.erikraft.tool.network.ethdos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PcapFileSinkTest {
    @Test
    fun `capture starts with a classical pcap header and records frames`() {
        val file = File.createTempFile("ethdos-test", ".pcap")
        try {
            PcapFileSink(file).use { sink ->
                sink.send(ByteArray(60) { 0x41 })
                sink.send(ByteArray(64) { 0x42 })
            }
            val bytes = file.readBytes()
            assertEquals(24 + (16 + 60) + (16 + 64), bytes.size)
            assertEquals(0xA1B2C3D4.toInt(), readInt(bytes, 0))
            assertEquals(1, readInt(bytes, 20))     // LINKTYPE_ETHERNET
            assertEquals(60, readInt(bytes, 24 + 8))
            assertEquals(64, readInt(bytes, 24 + 16 + 60 + 8))
            assertTrue(bytes.copyOfRange(24 + 16, 24 + 16 + 60).all { it == 0x41.toByte() })
        } finally {
            file.delete()
        }
    }

    @Test
    fun `send after close fails`() {
        val file = File.createTempFile("ethdos-test", ".pcap")
        try {
            val sink = PcapFileSink(file)
            sink.close()
            sink.close()
            try {
                sink.send(ByteArray(60))
                throw AssertionError("expected IllegalStateException")
            } catch (_: IllegalStateException) {
                // expected
            }
        } finally {
            file.delete()
        }
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
}
