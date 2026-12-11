package com.erikraft.tool.flipper

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
}
