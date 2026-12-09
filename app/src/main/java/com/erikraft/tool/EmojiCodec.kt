package com.erikraft.tool

import java.io.ByteArrayOutputStream

/*
 * Adapted from emoji-encoder by Paul Butler.
 * Copyright (c) 2025 Paul Butler
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

object EmojiCodec {
    private const val PAYLOAD_START_MARKER = '\u2063'
    private const val VARIATION_SELECTOR_START = 0xFE00
    private const val VARIATION_SELECTOR_END = 0xFE0F
    private const val VARIATION_SELECTOR_SUPPLEMENT_START = 0xE0100
    private const val VARIATION_SELECTOR_SUPPLEMENT_END = 0xE01EF

    fun encode(emoji: String, text: String): String {
        require(emoji.isNotBlank()) { "An emoji or prefix is required." }
        val encoded = StringBuilder(emoji).append(PAYLOAD_START_MARKER)
        text.toByteArray(Charsets.UTF_8).forEach { byte ->
            encoded.appendCodePoint(toVariationSelector(byte.toInt() and 0xFF)!!)
        }
        return encoded.toString()
    }

    fun decode(text: String): String {
        val markerIndex = text.indexOf(PAYLOAD_START_MARKER)
        return if (markerIndex >= 0) {
            decodePayload(text, markerIndex + PAYLOAD_START_MARKER.length, skipPresentationSelectors = false)
        } else {
            decodePayload(text, 0, skipPresentationSelectors = true)
        }
    }

    /**
     * Decodes a legacy, unframed payload beginning at [payloadStartIndex].
     * Use this overload when a prefix could end with a variation selector that is also a valid payload byte.
     */
    fun decode(text: String, payloadStartIndex: Int): String {
        require(payloadStartIndex in 0..text.length) { "Payload start is outside the input." }
        return decodePayload(text, payloadStartIndex, skipPresentationSelectors = false)
    }

    private fun decodePayload(
        text: String,
        startIndex: Int,
        skipPresentationSelectors: Boolean,
    ): String {
        val bytes = ByteArrayOutputStream()
        var decodingStarted = false
        var offset = startIndex

        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            val decodedByte = fromVariationSelector(codePoint)
            if (decodedByte == null) {
                if (decodingStarted) break
            } else if (
                !decodingStarted &&
                skipPresentationSelectors &&
                (codePoint == 0xFE0E || codePoint == 0xFE0F) &&
                offset > 0 &&
                Character.getType(text.codePointBefore(offset)) == Character.OTHER_SYMBOL.toInt()
            ) {
                // A presentation selector attached to a symbol is part of the prefix, not the payload.
            } else {
                decodingStarted = true
                bytes.write(decodedByte)
            }
            offset += Character.charCount(codePoint)
        }

        return bytes.toByteArray().toString(Charsets.UTF_8)
    }

    internal fun toVariationSelector(byte: Int): Int? = when (byte) {
        in 0..15 -> VARIATION_SELECTOR_START + byte
        in 16..255 -> VARIATION_SELECTOR_SUPPLEMENT_START + byte - 16
        else -> null
    }

    internal fun fromVariationSelector(codePoint: Int): Int? = when (codePoint) {
        in VARIATION_SELECTOR_START..VARIATION_SELECTOR_END -> codePoint - VARIATION_SELECTOR_START
        in VARIATION_SELECTOR_SUPPLEMENT_START..VARIATION_SELECTOR_SUPPLEMENT_END ->
            codePoint - VARIATION_SELECTOR_SUPPLEMENT_START + 16
        else -> null
    }
}
