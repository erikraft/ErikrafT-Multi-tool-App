package com.erikraft.tool.flipper

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperRpcCodecTest {

    @Test
    fun encodesStorageListRequestWithSchemaFieldNumbers() {
        val encoded = FlipperRpcCodec.storageList(42, "/ext/subghz", includeMd5 = true)
        val messages = FlipperFramingDecoder().append(encoded)
        assertEquals(1, messages.size)

        val main = FlipperRpcCodec.decodeMain(messages.first())
        assertNotNull(main)
        assertEquals(42, main!!.commandId)
        assertEquals(FlipperRpcCodec.CONTENT_STORAGE_LIST_REQUEST, main.contentField)

        val fields = Proto.decode(main.content)!!
        assertEquals("/ext/subghz", (fields.first { it.number == 1 }.value as Proto.Value.Bytes)
            .value.toString(Charsets.UTF_8))
        assertEquals(1L, (fields.first { it.number == 2 }.value as Proto.Value.Varint).value)
    }

    @Test
    fun decodesDeviceInfoPair() {
        val content = Proto.stringField(1, "firmware_version") +
            Proto.stringField(2, "1.2.3")
        val frame = FlipperRpcCodec.RpcFrame(
            commandId = 7,
            status = 0,
            hasNext = false,
            contentField = FlipperRpcCodec.CONTENT_DEVICE_INFO_RESPONSE,
            content = content,
        )

        val pair = FlipperRpcCodec.decodeDeviceInfo(frame)

        assertEquals("firmware_version" to "1.2.3", pair)
    }

    @Test
    fun decodesScreenFrameAndOrientation() {
        val pixels = ByteArray(1024) { if (it % 3 == 0) 0x7F else 0 }
        val content = Proto.bytesField(1, pixels) + Proto.varintField(2, 1)
        val frame = FlipperRpcCodec.RpcFrame(
            commandId = 9,
            status = 0,
            hasNext = false,
            contentField = FlipperRpcCodec.CONTENT_GUI_SCREEN_FRAME,
            content = content,
        )

        val screen = FlipperRpcCodec.decodeScreenFrame(frame)

        assertNotNull(screen)
        assertArrayEquals(pixels, screen!!.data)
        assertEquals(1, screen.orientation)
    }

    @Test
    fun framingDecoderReassemblesSplitAndConcatenatedMessages() {
        val first = FlipperRpcCodec.ping(1, byteArrayOf(1, 2, 3))
        val second = FlipperRpcCodec.ping(2, byteArrayOf(4, 5))
        val stream = first + second
        val decoder = FlipperFramingDecoder()

        val head = decoder.append(stream.copyOfRange(0, 3))
        assertTrue(head.isEmpty())
        val middle = decoder.append(stream.copyOfRange(3, first.size + 2))
        assertEquals(1, middle.size)
        val tail = decoder.append(stream.copyOfRange(first.size + 2, stream.size))
        assertEquals(1, tail.size)
        assertEquals(2, FlipperRpcCodec.decodeMain(tail.first())!!.commandId)
    }

    @Test
    fun utf8DecoderPreservesCodePointSplitAcrossChunks() {
        val decoder = Utf8StreamDecoder()
        val bytes = "ação".toByteArray(Charsets.UTF_8)
        // Split in the middle of the two-byte sequence for "ç".
        val split = 2
        val first = decoder.decode(bytes.copyOfRange(0, split))
        val second = decoder.decode(bytes.copyOfRange(split, bytes.size))
        assertEquals("ação", first + second)
    }

    @Test
    fun screenFrameWithoutCommandIdDefaultsToZero() {
        val pixels = ByteArray(1024) { if (it == 0) 0x01 else 0 }
        val message = Proto.messageField(
            FlipperRpcCodec.CONTENT_GUI_SCREEN_FRAME,
            Proto.bytesField(1, pixels),
        )

        val main = FlipperRpcCodec.decodeMain(message)

        assertNotNull(main)
        assertEquals(0, main!!.commandId)
        assertEquals(FlipperRpcCodec.CONTENT_GUI_SCREEN_FRAME, main.contentField)
    }

    @Test
    fun expandsVerticalPageFramebufferLsbFirst() {
        val data = ByteArray(1024)
        data[0] = 0x01 // page 0, x=0, bit 0 -> (0, 0)
        data[1] = 0x80.toByte() // page 0, x=1, bit 7 -> (1, 7)
        data[128] = 0x02 // page 1, x=0, bit 1 -> (0, 9)
        val pixels = FlipperRpcCodec.decodeScreenPixels(
            FlipperRpcCodec.ScreenFrame(data, 0),
        )

        assertNotNull(pixels)
        val white = 0xFFFFFFFF.toInt()
        assertEquals(white, pixels!![0])
        assertEquals(white, pixels[7 * 128 + 1])
        assertEquals(white, pixels[9 * 128 + 0])
        // Horizontal-row or MSB-first decoding would light these instead.
        assertNotEquals(white, pixels[1])
        assertNotEquals(white, pixels[8 * 128 + 0])
    }

    @Test
    fun rejectsCommandIdWithWrongWireType() {
        val message = Proto.bytesField(1, byteArrayOf(1)) +
            Proto.messageField(FlipperRpcCodec.CONTENT_GUI_SCREEN_FRAME, ByteArray(0))

        assertNull(FlipperRpcCodec.decodeMain(message))
    }

    @Test
    fun gpioValueDefaultsToLowWhenFieldTwoIsAbsent() {
        val response = FlipperRpcCodec.RpcFrame(
            commandId = 3,
            status = FlipperRpcCodec.STATUS_OK,
            hasNext = false,
            contentField = FlipperRpcCodec.CONTENT_GPIO_READ_RESPONSE,
            content = ByteArray(0),
        )
        val malformed = response.copy(content = Proto.bytesField(2, byteArrayOf(1)))

        assertEquals(0, FlipperRpcCodec.decodeGpioValue(response))
        assertNull(FlipperRpcCodec.decodeGpioValue(malformed))
    }
}
