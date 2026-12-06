package com.erikraft.tool.crypto

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Minimal DER encoder used to build a self-signed X.509 v3 certificate without pulling a
 * full ASN.1 library into the APK. Only the primitives required by the certificate and
 * PBES2 structures are implemented.
 */
internal object Der {
    fun sequence(vararg parts: ByteArray): ByteArray = tagged(0x30, concat(parts))

    fun set(vararg parts: ByteArray): ByteArray = tagged(0x31, concat(parts))

    fun explicit(tagNumber: Int, content: ByteArray): ByteArray = tagged(0xA0 or tagNumber, content)

    fun integer(value: BigInteger): ByteArray = tagged(0x02, value.toByteArray())

    fun integer(value: Long): ByteArray = integer(BigInteger.valueOf(value))

    fun oid(dotted: String): ByteArray = tagged(0x06, oidBody(dotted))

    fun utf8(value: String): ByteArray = tagged(0x0C, value.toByteArray(Charsets.UTF_8))

    fun printable(value: String): ByteArray = tagged(0x13, value.toByteArray(Charsets.US_ASCII))

    fun ia5String(value: String): ByteArray = tagged(0x16, value.toByteArray(Charsets.US_ASCII))

    fun contextPrimitive(tagNumber: Int, content: ByteArray): ByteArray = tagged(0x80 or tagNumber, content)

    fun utcTime(date: Date): ByteArray = tagged(0x17, formatUtc(date).toByteArray(Charsets.US_ASCII))

    fun nullValue(): ByteArray = byteArrayOf(0x05, 0x00)

    fun boolean(value: Boolean): ByteArray =
        byteArrayOf(0x01, 0x01, if (value) 0xFF.toByte() else 0x00)

    fun octetString(value: ByteArray): ByteArray = tagged(0x04, value)

    fun bitString(value: ByteArray, unusedBits: Int = 0): ByteArray =
        tagged(0x03, byteArrayOf(unusedBits.toByte()) + value)

    private fun formatUtc(date: Date): String {
        val format = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(date)
    }

    private fun oidBody(dotted: String): ByteArray {
        val arcs = dotted.split('.').map { it.toLong() }
        require(arcs.size >= 2) { "OID needs at least two arcs" }
        val out = ByteArrayOutputStream()
        out.write((arcs[0] * 40 + arcs[1]).toInt())
        for (arc in arcs.drop(2)) {
            var value = arc
            val stack = ArrayList<Int>()
            stack.add((value and 0x7FL).toInt())
            value = value shr 7
            while (value > 0) {
                stack.add(((value and 0x7FL) or 0x80L).toInt())
                value = value shr 7
            }
            for (index in stack.indices.reversed()) out.write(stack[index])
        }
        return out.toByteArray()
    }

    private fun tagged(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(content.size + 6)
        out.write(tag)
        out.write(encodedLength(content.size))
        out.write(content)
        return out.toByteArray()
    }

    private fun encodedLength(length: Int): ByteArray {
        require(length >= 0) { "Length must be positive" }
        if (length < 0x80) return byteArrayOf(length.toByte())
        var value = length
        val bytes = ArrayList<Byte>()
        while (value > 0) {
            bytes.add((value and 0xFF).toByte())
            value = value shr 8
        }
        val out = ByteArray(bytes.size + 1)
        out[0] = (0x80 or bytes.size).toByte()
        for (index in bytes.indices) {
            out[index + 1] = bytes[bytes.size - 1 - index]
        }
        return out
    }

    private fun concat(parts: Array<out ByteArray>): ByteArray {
        val total = parts.sumOf { it.size }
        val out = ByteArray(total)
        var index = 0
        for (part in parts) {
            part.copyInto(out, index)
            index += part.size
        }
        return out
    }
}
