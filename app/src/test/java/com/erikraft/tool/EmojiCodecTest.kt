package com.erikraft.tool

import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiCodecTest {
    @Test
    fun encodesAndDecodesAscii() {
        val source = "Hello, World! 123"
        assertEquals(source, EmojiCodec.decode(EmojiCodec.encode("😀", source)))
    }

    @Test
    fun encodesAndDecodesUtf8Text() {
        val source = "Olá, mundo! 你好 🌎"
        assertEquals(source, EmojiCodec.decode(EmojiCodec.encode("🥰", source)))
    }

    @Test
    fun emptyInputRoundTrips() {
        assertEquals("", EmojiCodec.decode(EmojiCodec.encode("🚀", "")))
    }

    @Test
    fun decoderCanFindPayloadAfterAVisiblePrefix() {
        val encoded = EmojiCodec.encode("😀", "secret")
        assertEquals("secret", EmojiCodec.decode("Mensagem: $encoded"))
    }

    @Test
    fun framedPayloadIsFoundAfterAnEmojiPresentationPrefix() {
        val encoded = EmojiCodec.encode("😀", "secret")
        assertEquals("secret", EmojiCodec.decode("❤️ $encoded"))
    }

    @Test
    fun explicitlySelectedLegacyPayloadPreservesBasicSelectorBytes() {
        val prefix = "❤️😀"
        val legacyPayload = buildString {
            appendCodePoint(EmojiCodec.toVariationSelector(15)!!)
            appendCodePoint(EmojiCodec.toVariationSelector('A'.code)!!)
        }
        assertEquals("\u000FA", EmojiCodec.decode(prefix + legacyPayload, prefix.length))
    }

    @Test
    fun decoderAcceptsBasicSelectorByteAtTheStartOfAnUnframedPayload() {
        val selector = String(Character.toChars(EmojiCodec.toVariationSelector(15)!!))
        assertEquals("\u000F", EmojiCodec.decode(selector))
    }

    @Test
    fun decoderStopsAtFirstNonVariationSelectorAfterPayload() {
        val encoded = EmojiCodec.encode("😀", "hello")
        assertEquals("hello", EmojiCodec.decode(encoded + " texto adicional"))
    }

    @Test
    fun fixedBytesKeepTheirPublishedVariationSelectorCodePoints() {
        assertEquals(0xFE00, EmojiCodec.toVariationSelector(0))
        assertEquals(0xFE0F, EmojiCodec.toVariationSelector(15))
        assertEquals(0xE0100, EmojiCodec.toVariationSelector(16))
        assertEquals(0xE01EF, EmojiCodec.toVariationSelector(255))
    }

    @Test
    fun decodesLiteralVariationSelectorSequenceNotProducedByEncoder() {
        val literalSelectors = "\uDB40\uDD38\uDB40\uDD59"
        assertEquals("Hi", EmojiCodec.decode(literalSelectors))
    }

    @Test
    fun mapsEveryByteRangeToVariationSelectors() {
        for (byte in 0..255) {
            val codePoint = EmojiCodec.toVariationSelector(byte)
            assertEquals(byte, EmojiCodec.fromVariationSelector(codePoint!!))
        }
        assertEquals(null, EmojiCodec.toVariationSelector(-1))
        assertEquals(null, EmojiCodec.toVariationSelector(256))
    }
}
