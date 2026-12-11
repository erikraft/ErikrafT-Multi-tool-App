package com.erikraft.tool.hardware.bridge

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareBridgeStreamDecoderTest {

    @Test
    fun reassemblesFramesSplitAcrossReadsAndKeepsSuffix() {
        val first = HardwareBridgeFrames.encode(
            sequence = 1,
            command = HardwareBridgeFrames.Command.CC1101_RX_START,
            payload = HardwareBridgeFrames.cc1101RxStartPayload(
                433_920_000L,
                HardwareBridgeFrames.MODULATION_OOK,
            ),
        )
        val second = HardwareBridgeFrames.encode(
            2,
            HardwareBridgeFrames.Command.ONEWIRE_READ,
        )
        val stream = first + second
        val decoder = HardwareBridgeStreamDecoder()

        assertTrue(decoder.append(stream.copyOfRange(0, 4)).isEmpty())
        val afterFirst = decoder.append(stream.copyOfRange(4, first.size + 3))
        assertEquals(1, afterFirst.size)
        assertEquals(HardwareBridgeFrames.Command.CC1101_RX_START, afterFirst.first().command)
        val afterSecond = decoder.append(stream.copyOfRange(first.size + 3, stream.size))
        assertEquals(1, afterSecond.size)
        assertEquals(HardwareBridgeFrames.Command.ONEWIRE_READ, afterSecond.first().command)
    }

    @Test
    fun skipsAsciiTextBeforeMagic() {
        val frame = HardwareBridgeFrames.encode(5, HardwareBridgeFrames.Command.PING)
        val decoder = HardwareBridgeStreamDecoder()
        val decoded = decoder.append("boot: ok\r\n".toByteArray() + frame)
        assertEquals(1, decoded.size)
    }

    @Test
    fun preservesPartialMagicAcrossReads() {
        val frame = HardwareBridgeFrames.encode(5, HardwareBridgeFrames.Command.PING)
        val decoder = HardwareBridgeStreamDecoder()
        assertTrue(decoder.append(byteArrayOf('x'.code.toByte(), 'E'.code.toByte())).isEmpty())
        assertTrue(decoder.hasPendingData)
        assertEquals(1, decoder.append(frame).size)
    }

    @Test
    fun cc1101PayloadsUseLittleEndianFrequencyAndModulation() {
        val payload = HardwareBridgeFrames.cc1101RxStartPayload(
            868_000_000L,
            HardwareBridgeFrames.MODULATION_2FSK,
        )
        assertEquals(5, payload.size)
        assertEquals(0x00, payload[0].toInt() and 0xFF)
        assertEquals(0xA1, payload[1].toInt() and 0xFF)
        assertEquals(0xBC, payload[2].toInt() and 0xFF)
        assertEquals(0x33, payload[3].toInt() and 0xFF)
        assertEquals(1, payload[4].toInt())
        assertEquals(868_000_000L, HardwareBridgeFrames.readLe32(payload, 0))
    }

    @Test
    fun parsesRawCapturePayload() {
        val timings = intArrayOf(350, 1050, 350, 350, 700)
        val payload = ByteArray(7 + timings.size * 2)
        HardwareBridgeFrames.cc1101RxStartPayload(433_920_000L, 0).copyInto(payload, 0, 0, 4)
        payload[4] = 0
        payload[5] = (timings.size and 0xFF).toByte()
        payload[6] = ((timings.size ushr 8) and 0xFF).toByte()
        timings.forEachIndexed { index, value ->
            payload[7 + index * 2] = (value and 0xFF).toByte()
            payload[8 + index * 2] = ((value ushr 8) and 0xFF).toByte()
        }

        val capture = HardwareBridgeFrames.parseRawCapture(payload)

        assertNotNull(capture)
        assertEquals(433_920_000L, capture!!.frequencyHz)
        assertArrayEquals(timings, capture.timingsUs)
    }

    @Test
    fun rejectsHugePayloadAndBadCrc() {
        val oversized = HardwareBridgeFrames.encode(1, HardwareBridgeFrames.Command.PING)
        oversized[7] = 0xFF.toByte()
        oversized[8] = 0xFF.toByte()
        assertNull(HardwareBridgeFrames.decode(oversized))

        val badCrc = HardwareBridgeFrames.encode(1, HardwareBridgeFrames.Command.PING)
        badCrc[badCrc.lastIndex] = (badCrc.last().toInt() xor 0x55).toByte()
        assertNull(HardwareBridgeFrames.decode(badCrc))
    }

    @Test
    fun txPayloadUsesEightBytePrefixAndExplicitCount() {
        val timings = intArrayOf(500, 1000, 500)
        val payload = HardwareBridgeFrames.cc1101TxPayload(
            433_920_000L,
            HardwareBridgeFrames.MODULATION_OOK,
            repeat = 3,
            timingsUs = timings,
        )

        assertEquals(8 + timings.size * 2, payload.size)
        assertEquals(433_920_000L, HardwareBridgeFrames.readLe32(payload, 0))
        assertEquals(0, payload[4].toInt())
        assertEquals(3, payload[5].toInt())
        assertEquals(timings.size, (payload[6].toInt() and 0xFF) or
            ((payload[7].toInt() and 0xFF) shl 8))
        timings.forEachIndexed { index, value ->
            val stored = (payload[8 + index * 2].toInt() and 0xFF) or
                ((payload[9 + index * 2].toInt() and 0xFF) shl 8)
            assertEquals(value, stored)
        }
    }

    @Test
    fun rejectsFrequenciesInCc1101Gap() {
        assertThrows(IllegalArgumentException::class.java) {
            HardwareBridgeFrames.cc1101RxStartPayload(500_000_000L, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            HardwareBridgeFrames.cc1101RxStartPayload(433_920_000L, 3)
        }
    }

    @Test
    fun streamDecoderResynchronisesAfterInvalidCandidate() {
        val inner = HardwareBridgeFrames.encode(2, HardwareBridgeFrames.Command.PING)
        val payload = ByteArray(20)
        inner.copyInto(payload, 4)
        val outer = HardwareBridgeFrames.encode(
            1,
            HardwareBridgeFrames.Command.CC1101_TX,
            payload,
        )
        // Corrupt only the outer CRC so the embedded frame must be found by rescanning.
        outer[outer.lastIndex] = (outer.last().toInt() xor 0xFF).toByte()

        val decoded = HardwareBridgeStreamDecoder().append(outer)

        assertEquals(1, decoded.size)
        assertEquals(HardwareBridgeFrames.Command.PING, decoded.first().command)
    }
}
