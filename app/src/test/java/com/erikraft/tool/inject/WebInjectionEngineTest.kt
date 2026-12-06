package com.erikraft.tool.inject

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Exercises the probe engine against a throw-away loopback HTTP server. The
 * server reflects the `q` parameter and optionally emits a SQL error string.
 */
class WebInjectionEngineTest {
    private lateinit var server: MiniHttpServer
    private var reflectRaw = true

    @Before
    fun setUp() {
        server = MiniHttpServer(reflectRaw = { reflectRaw })
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun detectsSqlErrorSignature() = runBlocking {
        val report = WebInjectionEngine.run(
            InjectionOptions(url = "http://127.0.0.1:${server.port}/search", parameter = "q"),
            InjectionKind.SQLI,
        )
        assertTrue(report.findings > 0)
        assertTrue(report.probes.any { it.severity == "HIGH" })
    }

    @Test
    fun detectsRawXssReflection() = runBlocking {
        val payload = "<script>alert('Hacked')</script>"
        val report = WebInjectionEngine.run(
            InjectionOptions(url = "http://127.0.0.1:${server.port}/search", parameter = "q"),
            InjectionKind.XSS,
        )
        val probe = report.probes.first { it.payload == payload }
        assertTrue(probe.reflectedRaw)
        assertEquals("HIGH", probe.severity)
        assertTrue(report.findings > 0)
    }

    @Test
    fun flagsEncodedReflectionAsLow() = runBlocking {
        reflectRaw = false
        val payload = "<script>alert('Hacked')</script>"
        val report = WebInjectionEngine.run(
            InjectionOptions(url = "http://127.0.0.1:${server.port}/search", parameter = "q"),
            InjectionKind.XSS,
        )
        val probe = report.probes.first { it.payload == payload }
        assertTrue(probe.reflectedEncoded)
        assertEquals("LOW", probe.severity)
    }

    private class MiniHttpServer(private val reflectRaw: () -> Boolean) : AutoCloseable {
        private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        private val worker = thread(start = false, isDaemon = true) { loop() }

        @Volatile
        private var running = true

        val port: Int get() = socket.localPort

        fun start() {
            worker.start()
        }

        private fun loop() {
            while (running) {
                try {
                    socket.accept().use { client ->
                        client.soTimeout = 5_000
                        val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.ISO_8859_1))
                        val requestLine = reader.readLine() ?: return@use
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val target = requestLine.split(' ').getOrNull(1) ?: "/"
                        val query = runCatching { URI("http://127.0.0.1$target").rawQuery }.getOrNull()
                        val value = query.orEmpty().split('&')
                            .firstOrNull { it.substringBefore('=') == "q" }
                            ?.substringAfter('=', "")
                            ?.let { URLDecoder.decode(it, Charsets.UTF_8.name()) }
                            .orEmpty()
                        val reflected = if (reflectRaw()) {
                            value
                        } else {
                            value.replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
                        }
                        val body = buildString {
                            append("<html><body><div>").append(reflected).append("</div>")
                            if (value.contains("'")) {
                                append("<p>You have an error in your SQL syntax near</p>")
                            }
                            append("</body></html>")
                        }.toByteArray(Charsets.UTF_8)
                        val head = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: text/html; charset=utf-8\r\n" +
                            "Content-Length: ${body.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        val output = client.getOutputStream()
                        output.write(head.toByteArray(Charsets.ISO_8859_1))
                        output.write(body)
                        output.flush()
                    }
                } catch (_: Exception) {
                    if (!running) return
                }
            }
        }

        override fun close() {
            running = false
            runCatching { socket.close() }
            worker.join(1_000)
        }
    }
}
