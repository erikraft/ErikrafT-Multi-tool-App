package com.erikraft.tool.network.httpstress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DnsQueryTest {
    @Test
    fun `query encodes header question and edns record`() {
        val query = DnsQuery.build("example.com", id = 0x1234)
        assertEquals(0x12, query[0].toInt() and 0xFF)
        assertEquals(0x34, query[1].toInt() and 0xFF)
        assertEquals(0x01, query[2].toInt() and 0xFF)     // RD
        assertEquals(0, query[4].toInt() and 0xFF)        // QDCOUNT high byte
        assertEquals(1, query[5].toInt() and 0xFF)
        assertEquals(1, query[11].toInt() and 0xFF)       // ARCOUNT low byte
        assertEquals(7, query[12].toInt() and 0xFF)       // len("example")
        var index = 13
        while (query[index].toInt() != 0) index++
        assertEquals(0x00FF, ((query[index + 1].toInt() and 0xFF) shl 8) or (query[index + 2].toInt() and 0xFF))
        assertEquals(0x29, query[index + 7].toInt() and 0xFF) // OPT type low byte
        assertEquals(0x10, query[index + 8].toInt() and 0xFF) // 4096 payload high byte
    }

    @Test
    fun `domain with trailing dot is accepted`() {
        val query = DnsQuery.build("example.com.", id = 1)
        assertEquals(0, query.last().toInt())
    }

    @Test
    fun `bad domains are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { DnsQuery.build("") }
        assertThrows(IllegalArgumentException::class.java) { DnsQuery.build("bad domain.com") }
        assertThrows(IllegalArgumentException::class.java) { DnsQuery.build("a..b") }
        assertThrows(IllegalArgumentException::class.java) { DnsQuery.build("x".repeat(64) + ".com") }
    }
}
