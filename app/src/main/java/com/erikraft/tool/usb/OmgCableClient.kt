package com.erikraft.tool.usb

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import java.util.Locale
import java.util.Random

/**
 * Minimal client for the O.MG cable management API (and any device exposing the same
 * esp82xx WebSocket interface).
 *
 * The cable serves an unencrypted WebSocket at `ws://<host>/d/ws/issue` with tab-separated
 * ASCII commands. The ones used here are documented by the `nmap-omg-cable` project:
 *
 *  - `FR<addr>\t<len>` read flash (8-digit zero-padded decimal address, 4-digit length)
 *  - `CN1`             erase the sensitive data regions
 *  - `CD1`             full erase (the cable's self-destruct)
 *
 * Reads and erases are raw: this client only exposes what the device itself documents, it
 * does not invent a payload encoder. Useful flash addresses: boot-enabled `0x7f800`,
 * boot slot `0x7f810`, payload slots `0xa9000`/`0xaa000`/`0xab000`, external IP `0xb0000`.
 *
 * No third-party dependency is used: the WebSocket handshake and framing are implemented
 * here with java.net + java.util.Base64 so it also builds on Chaquopy-free Android.
 */
class OmgCableClient(
    private val host: String,
    private val port: Int = 80,
    private val timeoutMs: Int = 5000,
) : Closeable {

    private var socket: Socket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    fun connect() {
        val sock = Socket()
        sock.connect(InetSocketAddress(host, port), timeoutMs)
        sock.soTimeout = timeoutMs
        input = sock.getInputStream()
        output = sock.getOutputStream()
        socket = sock

        val keyBytes = ByteArray(16).also { Random().nextBytes(it) }
        val key = Base64.getEncoder().encodeToString(keyBytes)
        val request = buildString {
            append("GET /d/ws/issue HTTP/1.1\r\n")
            append("Host: ").append(host).append(':').append(port).append("\r\n")
            append("Upgrade: websocket\r\n")
            append("Connection: Upgrade\r\n")
            append("Sec-WebSocket-Key: ").append(key).append("\r\n")
            append("Sec-WebSocket-Version: 13\r\n")
            append("\r\n")
        }
        output!!.write(request.toByteArray(Charsets.ISO_8859_1))
        output!!.flush()

        val statusLine = readHttpLine() ?: throw IOException("No response from $host")
        if (!statusLine.contains("101")) {
            throw IOException("WebSocket upgrade refused: $statusLine")
        }
        while (true) {
            val line = readHttpLine() ?: break
            if (line.isEmpty()) break
        }
    }

    fun isConnected(): Boolean = socket?.isConnected == true

    /** The cable answers an echo request with the same byte, confirming the API is live. */
    fun echoTest(): Boolean = runCatching {
        sendFrame("e".toByteArray(Charsets.ISO_8859_1))
        String(recvFrame(), Charsets.ISO_8859_1) == "e"
    }.getOrDefault(false)

    fun readFlash(address: Long, length: Int): ByteArray {
        val payload = String.format(Locale.US, "FR%08d", address) + "\t" + String.format(Locale.US, "%04d", length)
        sendFrame(payload.toByteArray(Charsets.ISO_8859_1))
        val response = recvFrame()
        val text = String(response, Charsets.ISO_8859_1)
        val index = text.indexOf(payload)
        if (index < 0) return ByteArray(0)
        val start = index + payload.length + 1 // skip the echoed command and its tab
        return if (start in 0 until response.size) response.copyOfRange(start, response.size) else ByteArray(0)
    }

    /** Erases the sensitive data regions (payloads, WiFi settings). Irreversible. */
    fun eraseSensitive() {
        sendFrame("CN1".toByteArray(Charsets.ISO_8859_1))
    }

    /** Full flash erase / self-destruct. Irreversible. */
    fun destroy() {
        sendFrame("CD1".toByteArray(Charsets.ISO_8859_1))
    }

    fun readIpAddress(): ByteArray = runCatching { readFlash(0xb0000L, 4) }.getOrDefault(ByteArray(0))

    private fun sendFrame(payload: ByteArray) {
        val out = ByteArrayOutputStream()
        out.write(0x81) // FIN + text frame
        val length = payload.size
        if (length <= 125) {
            out.write(0x80 or length)
        } else {
            out.write(0x80 or 126)
            out.write((length ushr 8) and 0xFF)
            out.write(length and 0xFF)
        }
        out.write(0); out.write(0); out.write(0); out.write(0) // 0x00 mask (kept simple)
        out.write(payload)
        output!!.write(out.toByteArray())
        output!!.flush()
    }

    private fun recvFrame(): ByteArray {
        val stream = input ?: throw IOException("not connected")
        val b0 = stream.read()
        if (b0 < 0) throw IOException("connection closed")
        val b1 = stream.read()
        if (b1 < 0) throw IOException("connection closed")
        val masked = (b1 and 0x80) != 0
        var length = b1 and 0x7F
        if (length == 126) {
            length = (stream.read() shl 8) or stream.read()
        } else if (length == 127) {
            throw IOException("unsupported 64-bit frame length")
        }
        val mask = if (masked) readFully(stream, 4) else null
        val data = readFully(stream, length)
        if (mask != null) {
            for (i in data.indices) data[i] = (data[i].toInt() xor mask[i % 4].toInt()).toByte()
        }
        return data
    }

    private fun readHttpLine(): String? {
        val builder = StringBuilder()
        var sawByte = false
        while (true) {
            val value = input!!.read()
            if (value < 0) return if (sawByte) builder.toString() else null
            sawByte = true
            if (value == '\n'.code) break
            if (value != '\r'.code) builder.append(value.toChar())
        }
        return builder.toString()
    }

    private fun readFully(stream: InputStream, count: Int): ByteArray {
        val data = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = stream.read(data, read, count - read)
            if (n < 0) throw IOException("connection closed")
            read += n
        }
        return data
    }

    override fun close() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null; output = null; socket = null
    }
}
