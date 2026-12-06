package com.erikraft.tool.network.httpstress

import java.io.ByteArrayOutputStream

/**
 * Minimal DNS query for the amplification probe: one ANY question plus an EDNS0 OPT record
 * announcing a 4096-byte payload. ANY is the type that historically produced the largest
 * reflector responses; the probe only measures what a resolver actually returns.
 */
object DnsQuery {
    fun build(domain: String, id: Int = (Math.random() * 65_535).toInt()): ByteArray {
        require(domain.isNotBlank() && domain.length <= 253) { "Domain must be 1..253 characters." }
        require(domain.matches(Regex("^[A-Za-z0-9.-]+$"))) { "Domain contains invalid characters." }
        val labels = domain.trimEnd('.').split('.')
        require(labels.all { it.isNotEmpty() && it.length <= 63 }) { "Domain label is invalid." }

        val output = ByteArrayOutputStream()
        output.write((id ushr 8) and 0xFF)
        output.write(id and 0xFF)
        output.write(0x01); output.write(0x00)          // flags: recursion desired
        output.write(0x00); output.write(0x01)          // QDCOUNT
        output.write(0x00); output.write(0x00)          // ANCOUNT
        output.write(0x00); output.write(0x00)          // NSCOUNT
        output.write(0x00); output.write(0x01)          // ARCOUNT: one OPT record
        labels.forEach { label ->
            output.write(label.length)
            output.write(label.toByteArray(Charsets.US_ASCII))
        }
        output.write(0x00)
        output.write(0x00); output.write(0xFF.toInt())  // QTYPE ANY
        output.write(0x00); output.write(0x01)          // QCLASS IN

        output.write(0x00)                              // root name for OPT
        output.write(0x00); output.write(0x29)          // TYPE OPT
        output.write(0x10); output.write(0x00)          // CLASS: 4096 byte UDP payload
        output.write(0x00); output.write(0x00); output.write(0x00); output.write(0x00)
        output.write(0x00); output.write(0x00)          // RDLEN 0
        return output.toByteArray()
    }
}
