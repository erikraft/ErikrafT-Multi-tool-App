package com.erikraft.tool.network.httpstress

import com.erikraft.tool.BuildConfig
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.Collections
import java.util.Locale
import java.util.Random
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Application-layer load profiles driven by the HTTP lab. */
enum class HttpStressProfile {
    HTTP_FLOOD,
    SLOWLORIS,
    SLOW_POST,
    VOLUMETRIC,
    AMPLIFICATION,
    CDN_TSUNAMI,
}

data class HttpStressConfig(
    val url: String,
    val profile: HttpStressProfile,
    val workers: Int = 8,
    val durationSeconds: Int = 30,
    val requestsPerSecond: Int = 0,
    val bodyBytes: Int = 65_536,
    val domain: String = "",
) {
    fun validationErrors(): List<String> {
        val errors = mutableListOf<String>()
        val uri = runCatching { URI(url.trim()) }.getOrNull()
        if (uri == null) {
            errors += "Target URL is not a valid URI."
        } else {
            if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) errors += "Only http and https targets are supported."
            if (uri.host.isNullOrBlank()) errors += "Target URL needs a host."
            if (uri.userInfo != null) errors += "Credentials in the URL are not supported."
            if (uri.port == 0 || uri.port < -1 || uri.port > 65_535) errors += "Target port is out of range."
        }
        if (workers !in 1..64) errors += "Workers must be 1..64."
        if (durationSeconds !in 0..3_600) errors += "Duration must be 0..3600 seconds."
        if (requestsPerSecond !in 0..100_000) errors += "Rate must be 0..100000 requests per second."
        if (bodyBytes !in 0..1_048_576) errors += "Body size must be 0..1048576 bytes."
        if (profile == HttpStressProfile.AMPLIFICATION) {
            if (domain.isBlank() || !domain.matches(DOMAIN_PATTERN)) errors += "Amplification probe needs a valid domain."
        }
        return errors
    }

    companion object {
        private val DOMAIN_PATTERN = Regex("^[A-Za-z0-9.-]{1,253}$")
    }
}

data class HttpStressStats(
    val requests: Long = 0,
    val bytesSent: Long = 0,
    val bytesReceived: Long = 0,
    val errors: Long = 0,
    val heldConnections: Int = 0,
    val activeWorkers: Int = 0,
    val elapsedMs: Long = 0,
    val requestsPerSecond: Long = 0,
    val finished: Boolean = false,
    val lastError: String? = null,
)

/**
 * Socket-level load generator. Every profile shares one teardown path: flip the run flag,
 * close every open socket so blocked reads return, then join the workers.
 *
 * Counters are monotonic and the rate limiter is a shared slot clock, so `requestsPerSecond`
 * is a ceiling for the whole run rather than a per-worker ceiling.
 */
class HttpStressEngine(
    private val config: HttpStressConfig,
    private val listener: (HttpStressStats) -> Unit = {},
) : Closeable {
    private val running = AtomicBoolean(false)
    private val requests = AtomicLong(0)
    private val bytesSent = AtomicLong(0)
    private val bytesReceived = AtomicLong(0)
    private val errors = AtomicLong(0)
    private val activeWorkers = AtomicInteger(0)
    private val openSockets: MutableSet<Socket> = Collections.synchronizedSet(HashSet())
    private val nextSlot = AtomicLong(0)
    private val teardownDone = AtomicBoolean(false)
    private var executor: ExecutorService? = null
    private var monitor: Thread? = null
    private var startedAt = System.nanoTime()
    private val target = URI(config.url.trim())

    @Volatile
    private var lastError: String? = null

    fun isRunning(): Boolean = running.get()

    fun start() {
        val errors = config.validationErrors()
        check(errors.isEmpty()) { errors.joinToString(" ") }
        check(executor == null) { "Engine has already been started." }
        check(!teardownDone.get()) { "Engine has already been used; create a new instance." }
        running.set(true)
        startedAt = System.nanoTime()
        val pool = Executors.newFixedThreadPool(config.workers) { runnable ->
            Thread(runnable, "httplab-worker").apply { isDaemon = true }
        }
        executor = pool
        repeat(config.workers) { pool.execute { worker() } }
        monitor = Thread({ monitor() }, "httplab-monitor").apply {
            isDaemon = true
            start()
        }
    }

    override fun close() = stop()

    fun stop() {
        running.set(false)
        teardown()
    }

    private fun teardown() {
        if (!teardownDone.compareAndSet(false, true)) return
        synchronized(openSockets) {
            openSockets.forEach { runCatching { it.close() } }
            openSockets.clear()
        }
        executor?.shutdownNow()
        runCatching { executor?.awaitTermination(2, TimeUnit.SECONDS) }
        executor = null
        listener(snapshot(startedAt, finished = true))
    }

    private fun worker() {
        activeWorkers.incrementAndGet()
        val startedAt = System.nanoTime()
        val deadline = if (config.durationSeconds == 0) Long.MAX_VALUE
        else startedAt + config.durationSeconds * 1_000_000_000L
        try {
            while (running.get() && System.nanoTime() < deadline) {
                rateLimit()
                when (config.profile) {
                    HttpStressProfile.SLOWLORIS -> slowLoris(deadline)
                    HttpStressProfile.SLOW_POST -> slowPost(deadline)
                    HttpStressProfile.AMPLIFICATION -> amplificationProbe()
                    else -> singleRequest()
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            activeWorkers.decrementAndGet()
        }
    }

    private fun rateLimit() {
        if (config.requestsPerSecond <= 0) return
        val interval = 1_000_000_000L / config.requestsPerSecond
        val now = System.nanoTime()
        val slot = nextSlot.updateAndGet { previous -> maxOf(previous + interval, now) }
        val wait = slot - now
        if (wait > 0) LockSupport.parkNanos(wait.coerceAtMost(interval))
    }

    private fun singleRequest() {
        val socket = connect()
        var sent = 0L
        var received = 0L
        try {
            val request = when (config.profile) {
                HttpStressProfile.HTTP_FLOOD -> HttpRequests.flood(target, randomPathSuffix())
                HttpStressProfile.VOLUMETRIC -> HttpRequests.volumetric(target, config.bodyBytes, randomPathSuffix())
                HttpStressProfile.CDN_TSUNAMI -> HttpRequests.cdnTsunami(target)
                else -> HttpRequests.flood(target, randomPathSuffix())
            }
            val out = socket.getOutputStream()
            out.write(request)
            out.flush()
            sent += request.size
            if (config.profile == HttpStressProfile.VOLUMETRIC) {
                val body = ByteArray(config.bodyBytes)
                out.write(body)
                out.flush()
                sent += body.size
            }
            received += drain(socket.getInputStream())
            requests.incrementAndGet()
        } catch (error: IOException) {
            errors.incrementAndGet()
            lastError = error.message ?: error.javaClass.simpleName
        } finally {
            bytesSent.addAndGet(sent)
            bytesReceived.addAndGet(received)
            release(socket)
        }
    }

    /**
     * Sends one DNS ANY query per iteration and records the response size. This measures the
     * resolver's amplification factor honestly: the query leaves from this device's address,
     * so nothing is reflected at a third party. Spoofed reflection is an L2 job and lives in
     * the wired lab, behind the raw sink.
     */
    private fun amplificationProbe() {
        val resolver = java.net.InetAddress.getByName(target.host)
        val query = DnsQuery.build(config.domain)
        java.net.DatagramSocket().use { socket ->
            socket.soTimeout = READ_TIMEOUT_MS
            val packet = java.net.DatagramPacket(query, query.size, resolver, DNS_PORT)
            socket.send(packet)
            bytesSent.addAndGet(query.size.toLong())
            val buffer = ByteArray(DNS_BUFFER_BYTES)
            val response = java.net.DatagramPacket(buffer, buffer.size)
            runCatching { socket.receive(response) }
                .onSuccess {
                    bytesReceived.addAndGet(response.length.toLong())
                    requests.incrementAndGet()
                }
                .onFailure {
                    errors.incrementAndGet()
                    lastError = it.message ?: it.javaClass.simpleName
                }
        }
    }

    private fun slowLoris(deadline: Long) {
        val socket = connect()
        try {
            val out = socket.getOutputStream()
            val header = HttpRequests.slowHeader(target, randomPathSuffix())
            out.write(header)
            out.flush()
            bytesSent.addAndGet(header.size.toLong())
            val holdUntil = System.nanoTime() + SLOW_HOLD_NANOS
            while (running.get() && System.nanoTime() < deadline && System.nanoTime() < holdUntil) {
                val extra = "X-${randomToken()}: ${randomToken()}\r\n".toByteArray(Charsets.US_ASCII)
                out.write(extra)
                out.flush()
                bytesSent.addAndGet(extra.size.toLong())
                requests.incrementAndGet()
                LockSupport.parkNanos(SLOW_TRICKLE_NANOS)
            }
        } catch (error: IOException) {
            errors.incrementAndGet()
            lastError = error.message ?: error.javaClass.simpleName
        } finally {
            release(socket)
        }
    }

    private fun slowPost(deadline: Long) {
        val socket = connect()
        try {
            val out = socket.getOutputStream()
            val header = HttpRequests.slowPostHeader(target, config.bodyBytes, randomPathSuffix())
            out.write(header)
            out.flush()
            bytesSent.addAndGet(header.size.toLong())
            var written = 0
            while (running.get() && System.nanoTime() < deadline && written < config.bodyBytes) {
                out.write(0x20)
                out.flush()
                written += 1
                bytesSent.addAndGet(1)
                LockSupport.parkNanos(SLOW_TRICKLE_NANOS)
            }
        } catch (error: IOException) {
            errors.incrementAndGet()
            lastError = error.message ?: error.javaClass.simpleName
        } finally {
            release(socket)
        }
    }

    private fun connect(): Socket {
        val port = if (target.port > 0) target.port else if (target.scheme == "https") 443 else 80
        val plain = Socket()
        plain.connect(InetSocketAddress(target.host, port), CONNECT_TIMEOUT_MS)
        plain.soTimeout = READ_TIMEOUT_MS
        plain.tcpNoDelay = true
        try {
            val socket: Socket = if (target.scheme == "https") {
                val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(plain, target.host, port, true) as SSLSocket
                tls.startHandshake()
                tls
            } else {
                plain
            }
            synchronized(openSockets) { openSockets.add(socket) }
            return socket
        } catch (error: Exception) {
            runCatching { plain.close() }
            throw if (error is IOException) error else IOException(error)
        }
    }

    private fun release(socket: Socket) {
        synchronized(openSockets) { openSockets.remove(socket) }
        runCatching { socket.close() }
    }

    private fun drain(input: InputStream): Long {
        val buffer = ByteArray(8_192)
        var total = 0L
        while (total < MAX_RESPONSE_BYTES) {
            val read = try {
                input.read(buffer)
            } catch (_: IOException) {
                break
            }
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun monitor() {
        while (running.get() && !Thread.currentThread().isInterrupted) {
            LockSupport.parkNanos(MONITOR_INTERVAL_NANOS)
            if (!running.get()) break
            listener(snapshot(startedAt, finished = false))
            // Workers stop on their own when the duration expires; the monitor is what
            // notices and performs the single teardown.
            if (activeWorkers.get() == 0) break
        }
        if (activeWorkers.get() == 0) stop()
    }

    private fun snapshot(startedAt: Long, finished: Boolean): HttpStressStats {
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
        val rate = if (elapsedMs <= 0) 0 else requests.get() * 1_000L / elapsedMs
        return HttpStressStats(
            requests = requests.get(),
            bytesSent = bytesSent.get(),
            bytesReceived = bytesReceived.get(),
            errors = errors.get(),
            heldConnections = openSockets.size,
            activeWorkers = activeWorkers.get(),
            elapsedMs = elapsedMs,
            requestsPerSecond = rate,
            finished = finished,
            lastError = lastError,
        )
    }

    private fun randomPathSuffix(): String = "?r=${randomToken()}"

    private fun randomToken(): String = buildString {
        val random = Random()
        repeat(12) { append(HEX[random.nextInt(HEX.length)]) }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 8_000
        private const val MAX_RESPONSE_BYTES = 262_144L
        private const val SLOW_TRICKLE_NANOS = 1_000_000_000L
        private const val SLOW_HOLD_NANOS = 60_000_000_000L
        private const val MONITOR_INTERVAL_NANOS = 250_000_000L
        private const val HEX = "0123456789abcdef"
        private const val DNS_PORT = 53
        private const val DNS_BUFFER_BYTES = 4096
    }
}

/** Pure request builders, kept separate so the byte layouts are unit-testable. */
object HttpRequests {
    fun flood(target: URI, suffix: String): ByteArray = common(target, requestLine = "GET", body = null, suffix = suffix)

    fun volumetric(target: URI, bodyBytes: Int, suffix: String): ByteArray {
        require(bodyBytes in 0..1_048_576) { "Body size out of range." }
        return common(
            target,
            requestLine = "POST",
            body = bodyBytes,
            suffix = suffix,
            extraHeaders = listOf("Content-Type: application/octet-stream"),
        )
    }

    fun cdnTsunami(target: URI): ByteArray = common(
        target,
        requestLine = "GET",
        body = null,
        suffix = "?cb=${System.nanoTime()}",
        extraHeaders = listOf(
            "Cache-Control: no-cache, no-store, max-age=0",
            "Pragma: no-cache",
            "Range: bytes=0-",
            "X-Forwarded-For: ${randomIp()}",
        ),
    )

    fun slowHeader(target: URI, suffix: String): ByteArray {
        val host = hostHeader(target)
        val path = pathWithSuffix(target, suffix)
        return buildString {
            append("GET $path HTTP/1.1\r\n")
            append("Host: $host\r\n")
            append("User-Agent: ${USER_AGENT}\r\n")
            append("Accept: */*\r\n")
            append("Connection: keep-alive\r\n")
        }.toByteArray(Charsets.US_ASCII)
    }

    fun slowPostHeader(target: URI, contentLength: Int, suffix: String): ByteArray {
        val host = hostHeader(target)
        val path = pathWithSuffix(target, suffix)
        return buildString {
            append("POST $path HTTP/1.1\r\n")
            append("Host: $host\r\n")
            append("User-Agent: ${USER_AGENT}\r\n")
            append("Content-Type: application/x-www-form-urlencoded\r\n")
            append("Content-Length: $contentLength\r\n")
            append("Connection: keep-alive\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
    }

    private fun common(
        target: URI,
        requestLine: String,
        body: Int?,
        suffix: String,
        extraHeaders: List<String> = emptyList(),
    ): ByteArray {
        val host = hostHeader(target)
        val path = pathWithSuffix(target, suffix)
        return buildString {
            append("$requestLine $path HTTP/1.1\r\n")
            append("Host: $host\r\n")
            append("User-Agent: ${USER_AGENT}\r\n")
            append("Accept: */*\r\n")
            append("Connection: close\r\n")
            extraHeaders.forEach { append(it).append("\r\n") }
            if (body != null) append("Content-Length: $body\r\n")
            append("\r\n")
        }.toByteArray(Charsets.US_ASCII)
    }

    private fun hostHeader(target: URI): String {
        val host = target.host ?: throw IllegalArgumentException("Host is missing.")
        return if (target.port > 0 && target.port != defaultPort(target.scheme)) "$host:${target.port}" else host
    }

    private fun defaultPort(scheme: String?): Int = if (scheme == "https") 443 else 80

    private fun pathWithSuffix(target: URI, suffix: String): String {
        val path = target.rawPath?.ifBlank { "/" } ?: "/"
        if (suffix.isEmpty()) return path
        if (suffix.startsWith("?")) {
            val existing = target.rawQuery
            return if (existing.isNullOrBlank()) "$path$suffix" else "$path?$existing&${suffix.drop(1)}"
        }
        return path
    }

    private fun randomIp(): String = "${1 + (Math.random() * 223).toInt()}.${(Math.random() * 255).toInt()}." +
        "${(Math.random() * 255).toInt()}.${1 + (Math.random() * 254).toInt()}"

    val USER_AGENT = "ErikrafT-Lab/${BuildConfig.VERSION_NAME} (authorised load test)"
}
