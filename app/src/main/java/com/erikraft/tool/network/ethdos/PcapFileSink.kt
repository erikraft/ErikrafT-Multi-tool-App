package com.erikraft.tool.network.ethdos

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Writes generated frames into a libpcap file instead of transmitting them.
 *
 * The global header is classic pcap (microsecond timestamps, Ethernet link type) so the result
 * opens in Wireshark and tcpdump without conversion. Useful for reviewing exactly what a run
 * would put on the wire before pointing it at a switch.
 */
class PcapFileSink(file: File) : FrameSink, Closeable {
    private val stream = DataOutputStream(BufferedOutputStream(FileOutputStream(file)))
    private var closed = false

    override val description: String = "pcap capture at ${file.absolutePath}"

    init {
        require(file.parentFile?.exists() != false) { "Parent directory does not exist: ${file.absolutePath}" }
        stream.writeInt(0xA1B2C3D4.toInt())     // magic
        stream.writeShort(2)                    // major
        stream.writeShort(4)                    // minor
        stream.writeInt(0)                      // thiszone
        stream.writeInt(0)                      // sigfigs
        stream.writeInt(262_144)                // snaplen
        stream.writeInt(1)                      // LINKTYPE_ETHERNET
    }

    override fun send(frame: ByteArray) {
        check(!closed) { "Sink is closed." }
        val now = System.currentTimeMillis()
        val micros = ((now % 1_000) * 1_000).toInt()
        stream.writeInt((now / 1_000).toInt())
        stream.writeInt(micros)
        stream.writeInt(frame.size)
        stream.writeInt(frame.size)
        stream.write(frame)
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { stream.flush() }
        runCatching { stream.close() }
    }
}
