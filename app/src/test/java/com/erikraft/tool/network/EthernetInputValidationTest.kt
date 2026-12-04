package com.erikraft.tool.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EthernetInputValidationTest {
    @Test
    fun acceptsHostnamesAndIpv4Addresses() {
        assertEquals("example.com", normalizeEthernetHost("Example.COM"))
        assertEquals("192.168.1.1", normalizeEthernetHost("192.168.1.1"))
        assertEquals("example.com", normalizeEthernetHost("example.com."))
    }

    @Test
    fun rejectsUrlsAndMalformedHostInput() {
        assertNull(normalizeEthernetHost(""))
        assertNull(normalizeEthernetHost("https://example.com"))
        assertNull(normalizeEthernetHost("example.com:443"))
        assertNull(normalizeEthernetHost("bad host.example"))
        assertNull(normalizeEthernetHost("example..com"))
        assertNull(normalizeEthernetHost("-invalid.example"))
    }

    @Test
    fun acceptsOnlyValidDecimalTcpPorts() {
        assertEquals(1, parseEthernetPort("1"))
        assertEquals(443, parseEthernetPort("443"))
        assertEquals(65_535, parseEthernetPort("65535"))
    }

    @Test
    fun rejectsInvalidTcpPorts() {
        assertNull(parseEthernetPort(""))
        assertNull(parseEthernetPort("0"))
        assertNull(parseEthernetPort("65536"))
        assertNull(parseEthernetPort("-1"))
        assertNull(parseEthernetPort("+443"))
        assertNull(parseEthernetPort("443/tcp"))
    }
}
