package com.erikraft.tool.network.httpstress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.nio.charset.StandardCharsets

class HttpRequestsTest {
    private fun text(bytes: ByteArray) = String(bytes, StandardCharsets.US_ASCII)

    @Test
    fun `flood request uses path query host and close`() {
        val request = text(HttpRequests.flood(URI("https://example.com/api?x=1"), "?r=abc"))
        assertTrue(request.startsWith("GET /api?x=1&r=abc HTTP/1.1\r\n"))
        assertTrue(request.contains("Host: example.com\r\n"))
        assertTrue(request.contains("Connection: close\r\n"))
        assertTrue(request.endsWith("\r\n\r\n"))
    }

    @Test
    fun `non default port is kept in the host header`() {
        val request = text(HttpRequests.flood(URI("http://192.168.1.1:8080/"), ""))
        assertTrue(request.contains("Host: 192.168.1.1:8080\r\n"))
    }

    @Test
    fun `default port is stripped from the host header`() {
        val request = text(HttpRequests.flood(URI("https://example.com:443/"), ""))
        assertTrue(request.contains("Host: example.com\r\n"))
    }

    @Test
    fun `empty path becomes slash`() {
        val request = text(HttpRequests.flood(URI("http://example.com"), ""))
        assertTrue(request.startsWith("GET / HTTP/1.1\r\n"))
    }

    @Test
    fun `volumetric declares the body length`() {
        val request = text(HttpRequests.volumetric(URI("http://example.com/upload"), 4096, ""))
        assertTrue(request.startsWith("POST /upload HTTP/1.1\r\n"))
        assertTrue(request.contains("Content-Length: 4096\r\n"))
        assertTrue(request.contains("Content-Type: application/octet-stream\r\n"))
    }

    @Test
    fun `cdn profile sets every cache busting header`() {
        val request = text(HttpRequests.cdnTsunami(URI("http://cdn.example.com/img.png")))
        assertTrue(request.contains("Cache-Control: no-cache, no-store, max-age=0\r\n"))
        assertTrue(request.contains("Pragma: no-cache\r\n"))
        assertTrue(request.contains("Range: bytes=0-\r\n"))
        assertTrue(request.contains("X-Forwarded-For: "))
        assertTrue(request.lineSequence().first().contains("?cb="))
    }

    @Test
    fun `slow header leaves the request unfinished`() {
        val request = text(HttpRequests.slowHeader(URI("http://example.com/"), "?r=1"))
        assertTrue(request.startsWith("GET /?r=1 HTTP/1.1\r\n"))
        assertTrue(request.endsWith("Connection: keep-alive\r\n"))
        assertTrue(!request.endsWith("\r\n\r\n"))
    }

    @Test
    fun `slow post header carries a large declared length`() {
        val request = text(HttpRequests.slowPostHeader(URI("http://example.com/form"), 1_000_000, ""))
        assertTrue(request.startsWith("POST /form HTTP/1.1\r\n"))
        assertTrue(request.contains("Content-Length: 1000000\r\n"))
        assertTrue(request.endsWith("\r\n\r\n"))
    }

    @Test
    fun `volume body is bounded`() {
        assertThrows(IllegalArgumentException::class.java) {
            HttpRequests.volumetric(URI("http://example.com/"), 2_000_000, "")
        }
    }

    @Test
    fun `invalid config is rejected before start`() {
        val errors = HttpStressConfig(url = "ftp://example.com", profile = HttpStressProfile.HTTP_FLOOD).validationErrors()
        assertTrue(errors.any { it.contains("http") })
    }

    @Test
    fun `amplification requires a domain`() {
        val errors = HttpStressConfig(
            url = "http://1.1.1.1",
            profile = HttpStressProfile.AMPLIFICATION,
            domain = "",
        ).validationErrors()
        assertTrue(errors.any { it.contains("domain", ignoreCase = true) })
    }

    @Test
    fun `worker and duration bounds are enforced`() {
        val errors = HttpStressConfig(
            url = "https://example.com",
            profile = HttpStressProfile.SLOWLORIS,
            workers = 0,
            durationSeconds = 10_000,
        ).validationErrors()
        assertEquals(2, errors.size)
    }
}
