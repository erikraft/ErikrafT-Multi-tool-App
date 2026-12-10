package com.erikraft.tool.flipper

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/**
 * Stateful UTF-8 decoder for BLE notifications. A multi-byte code point can be split across two
 * notifications; the trailing bytes that do not yet form a complete sequence are kept and
 * completed by the next chunk instead of being rendered as replacement characters.
 */
class Utf8StreamDecoder {
    private val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)

    /** Bytes left over from the previous chunk that still need continuation bytes. */
    private var pending = ByteArray(0)

    fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty() && pending.isEmpty()) return ""
        val combined = if (pending.isEmpty()) bytes else pending + bytes
        if (combined.isEmpty()) return ""

        val input = ByteBuffer.wrap(combined)
        // UTF-8 never produces more chars than input bytes, so this is always enough.
        val output = CharBuffer.allocate(combined.size + 2)
        decoder.decode(input, output, false)

        pending = ByteArray(input.remaining()).also { input.get(it) }
        output.flip()
        return output.toString()
    }

    fun reset() {
        decoder.reset()
        pending = ByteArray(0)
    }
}
