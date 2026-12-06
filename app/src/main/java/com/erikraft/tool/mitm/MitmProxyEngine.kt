package com.erikraft.tool.mitm

import android.content.Context
import com.erikraft.tool.crypto.LabCertificateAuthority
import com.erikraft.tool.crypto.LabLeafCertificate
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Small HTTP/HTTPS interception proxy that runs inside the app.
 *
 * - Plain HTTP is parsed and rebuilt so headers/body can be edited.
 * - HTTPS is terminated with an on-device root CA and a per-host leaf certificate.
 * - Matching rules can add/remove headers and replace body text.
 * - When interception is enabled the request is held until the operator forwards it.
 *
 * Every flow stays in memory only. This is a laboratory tool: it is not a
 * transparent VPN proxy and it does not bypass certificate pinning.
 */
object MitmProxyEngine {
    private const val MAX_HEADER_BYTES = 128 * 1024
    private const val MAX_BODY_BYTES = 8 * 1024 * 1024
    private const val CAPTURE_PREVIEW_BYTES = 256 * 1024
    private const val MAX_FLOWS = 200
    private const val MAX_LOGS = 200
    private const val SOCKET_TIMEOUT_MS = 30_000
    private const val INTERCEPT_TIMEOUT_MS = 120_000L
    private val KEY_PASSWORD = "erikraft-mitm".toCharArray()
    private val MAX_LINE = 16 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(MitmUiState())
    val state: StateFlow<MitmUiState> = _state.asStateFlow()

    private val flowIds = AtomicLong(1)
    private val connections = ConcurrentHashMap.newKeySet<Socket>()
    private val serverContexts = ConcurrentHashMap<String, SSLContext>()
    private val trustAllContext: SSLContext by lazy { buildTrustAllContext() }

    private var authority: LabCertificateAuthority? = null
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    fun start(context: Context, port: Int) {
        stop()
        val app = context.applicationContext
        val safePort = port.coerceIn(1024, 65535)
        _state.update {
            it.copy(
                starting = true,
                running = false,
                port = safePort,
                error = null,
                caFingerprint = null,
            )
        }
        acceptJob = scope.launch {
            try {
                val ca = LabCertificateAuthority(app.getDir("mitm-ca", Context.MODE_PRIVATE))
                authority = ca
                val fingerprint = ca.fingerprint()
                val socket = ServerSocket()
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(safePort))
                serverSocket = socket
                _state.update {
                    it.copy(
                        starting = false,
                        running = true,
                        port = safePort,
                        caFingerprint = fingerprint,
                        error = null,
                    )
                }
                log("proxy ouvindo em 0.0.0.0:$safePort")
                log("CA local pronta para instalação no cliente")
                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (err: SocketException) {
                        break
                    } catch (err: Exception) {
                        log("accept falhou: ${err.message ?: err.javaClass.simpleName}")
                        continue
                    }
                    connections += client
                    scope.launch { handleClient(client) }
                }
            } catch (err: Exception) {
                _state.update {
                    it.copy(
                        starting = false,
                        running = false,
                        error = err.message ?: err.javaClass.simpleName,
                    )
                }
                log("falha ao iniciar: ${err.message ?: err.javaClass.simpleName}")
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        connections.forEach { runCatching { it.close() } }
        connections.clear()
        _state.value.pending?.decision?.complete(null)
        _state.update {
            it.copy(running = false, starting = false, pending = null)
        }
    }

    fun setRules(rules: List<MitmRule>) {
        _state.update { it.copy(rules = rules) }
    }

    fun setInterceptAll(enabled: Boolean) {
        _state.update { it.copy(interceptAll = enabled) }
    }

    fun clearFlows() {
        _state.update { it.copy(flows = emptyList(), bytesIn = 0, bytesOut = 0) }
    }

    fun resolvePending(decision: InterceptDecision?) {
        val pending = _state.value.pending ?: return
        _state.update { it.copy(pending = null) }
        pending.decision.complete(decision)
        log(if (decision?.drop == true) "requisição descartada" else "requisição liberada")
    }

    fun caPem(): String? = runCatching { authority?.caPem() }.getOrNull()

    fun caDer(): ByteArray? = runCatching { authority?.ca()?.certificateDer }.getOrNull()

    fun caFingerprint(): String? = _state.value.caFingerprint

    private suspend fun handleClient(client: Socket) {
        var current: Socket = client
        try {
            client.soTimeout = SOCKET_TIMEOUT_MS
            val input = client.getInputStream()
            val output = client.getOutputStream()
            val head = readHead(input) ?: return
            val request = ParsedHead.parse(head) ?: return

            if (request.method.equals("CONNECT", ignoreCase = true)) {
                val target = splitHostPort(request.target, defaultPort = 443)
                    ?: run {
                        writeSimpleResponse(output, 400, "Bad Request", "CONNECT sem host")
                        return
                    }
                writeAll(output, "HTTP/1.1 200 Connection Established\r\nProxy-Agent: ErikrafT-MITM\r\n\r\n".toByteArray())
                output.flush()

                val ca = authority ?: return
                val leaf = ca.leaf(target.first)
                val context = serverContexts.computeIfAbsent(target.first) { buildServerContext(leaf, ca.ca()) }
                val ssl = context.socketFactory.createSocket(
                    client,
                    target.first,
                    target.second,
                    false,
                ) as SSLSocket
                current = ssl
                ssl.useClientMode = false
                ssl.soTimeout = SOCKET_TIMEOUT_MS
                ssl.startHandshake()

                val tlsInput = ssl.getInputStream()
                val tlsOutput = ssl.getOutputStream()
                val innerHead = readHead(tlsInput) ?: return
                val inner = ParsedHead.parse(innerHead) ?: return
                handleHttpRequest(
                    input = tlsInput,
                    output = tlsOutput,
                    request = inner,
                    scheme = "https",
                    defaultHost = target.first,
                    defaultPort = target.second,
                )
            } else {
                val target = targetFor(request)
                if (target == null) {
                    writeSimpleResponse(output, 400, "Bad Request", "Destino inválido")
                    return
                }
                handleHttpRequest(
                    input = input,
                    output = output,
                    request = request,
                    scheme = "http",
                    defaultHost = target.first,
                    defaultPort = target.second,
                    explicitPath = target.third,
                )
            }
        } catch (err: SocketTimeoutException) {
            log("timeout de conexão")
        } catch (err: Exception) {
            if (err !is SocketException) {
                log("conexão encerrada: ${err.message ?: err.javaClass.simpleName}")
            }
        } finally {
            runCatching { current.close() }
            if (current !== client) runCatching { client.close() }
            connections -= client
        }
    }

    private suspend fun handleHttpRequest(
        input: InputStream,
        output: OutputStream,
        request: ParsedHead,
        scheme: String,
        defaultHost: String,
        defaultPort: Int,
        explicitPath: String? = null,
    ) {
        val startedAt = System.currentTimeMillis()
        val flowId = flowIds.getAndIncrement()
        var method = request.method
        var host = defaultHost
        var port = defaultPort
        var path = explicitPath ?: request.target
        if (path.isBlank()) path = "/"
        if (!path.startsWith("/")) path = "/$path"

        val headerHost = headerValue(request.headers, "Host")
        if (headerHost != null && scheme == "http") {
            splitHostPort(headerHost, defaultPort)?.let {
                host = it.first
                port = it.second
            }
        }
        val requestBytes = readBody(input, request.headers)
        var headers = request.headers
        var body = requestBytes
        var bodyText = body.toString(Charsets.UTF_8)
        var modified = false

        val rules = _state.value.rules.filter { it.matches(host, path) }
        for (rule in rules) {
            if (rule.setHeaderName.isNotBlank()) {
                headers = setHeader(headers, rule.setHeaderName, rule.setHeaderValue)
                modified = true
            }
            if (rule.removeHeaderName.isNotBlank()) {
                headers = removeHeader(headers, rule.removeHeaderName)
                modified = true
            }
            if (rule.bodySearch.isNotBlank() && bodyText.contains(rule.bodySearch)) {
                bodyText = bodyText.replace(rule.bodySearch, rule.bodyReplace)
                body = bodyText.toByteArray(Charsets.UTF_8)
                headers = removeHeader(headers, "Content-Encoding")
                modified = true
            }
        }

        val flowUrl = "$scheme://$host${if ((scheme == "https" && port == 443) || (scheme == "http" && port == 80)) "" else ":$port"}$path"
        val flow = CapturedFlow(
            id = flowId,
            startedAtMillis = startedAt,
            scheme = scheme,
            method = method,
            host = host,
            port = port,
            path = path,
            requestHeaders = headers,
            requestBody = preview(body, headers),
            modified = modified,
        )
        addFlow(flow)
        log("$method $flowUrl")

        val shouldIntercept = _state.value.interceptAll || rules.any { it.intercept }
        if (shouldIntercept) {
            val pending = awaitIntercept(flowId, method, flowUrl, headers, bodyText)
            if (pending != null) {
                if (pending.drop) {
                    updateFlow(flowId) {
                        it.copy(dropped = true, error = "descartada pelo operador", durationMillis = System.currentTimeMillis() - startedAt)
                    }
                    writeSimpleResponse(
                        output,
                        403,
                        "Forbidden",
                        "Requisição descartada no laboratório MitM.\n",
                    )
                    log("DROP $flowUrl")
                    return
                }
                method = pending.method.ifBlank { method }
                path = pending.path.ifBlank { path }
                headers = pending.headers
                body = pending.body.toByteArray(Charsets.UTF_8)
                bodyText = pending.body
                modified = true
                updateFlow(flowId) {
                    it.copy(
                        method = method,
                        path = path,
                        requestHeaders = headers,
                        requestBody = preview(body, headers),
                        modified = true,
                    )
                }
            }
        }

        var upstream: Socket? = null
        try {
            upstream = openUpstream(host, port, scheme)
            val upOut = upstream.getOutputStream()
            val upIn = upstream.getInputStream()

            val outgoing = buildList {
                addAll(
                    headers.filterNot {
                        it.name.equals("Proxy-Connection", true) ||
                            it.name.equals("Connection", true) ||
                            it.name.equals("Content-Length", true) ||
                            it.name.equals("Transfer-Encoding", true) ||
                            it.name.equals("Host", true)
                    }
                )
                add(MitmHeader("Host", hostHeader(host, port, scheme)))
                add(MitmHeader("Content-Length", body.size.toString()))
                add(MitmHeader("Connection", "close"))
            }

            val headOut = StringBuilder()
            headOut.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
            outgoing.forEach { headOut.append(it.name).append(": ").append(it.value).append("\r\n") }
            headOut.append("\r\n")
            writeAll(upOut, headOut.toString().toByteArray(Charsets.ISO_8859_1))
            if (body.isNotEmpty()) writeAll(upOut, body)
            upOut.flush()

            val responseHead = readHead(upIn) ?: throw IllegalStateException("resposta vazia do destino")
            val response = ParsedHead.parse(responseHead)
                ?: throw IllegalStateException("cabeçalho de resposta inválido")
            val status = response.statusCode()
            val responseBytes = readResponseBody(upIn, response, method)
            val responseHeaders = buildList {
                addAll(
                    response.headers.filterNot {
                        it.name.equals("Connection", true) ||
                            it.name.equals("Transfer-Encoding", true) ||
                            it.name.equals("Content-Length", true)
                    }
                )
                add(MitmHeader("Content-Length", responseBytes.size.toString()))
                add(MitmHeader("Connection", "close"))
            }

            val responseHeadOut = StringBuilder()
            responseHeadOut.append("HTTP/1.1 ")
                .append(status ?: 502)
                .append(' ')
                .append(response.reason.ifBlank { "OK" })
                .append("\r\n")
            responseHeaders.forEach {
                responseHeadOut.append(it.name).append(": ").append(it.value).append("\r\n")
            }
            responseHeadOut.append("\r\n")
            writeAll(output, responseHeadOut.toString().toByteArray(Charsets.ISO_8859_1))
            if (responseBytes.isNotEmpty()) writeAll(output, responseBytes)
            output.flush()

            updateFlow(flowId) {
                it.copy(
                    status = status,
                    responseHeaders = responseHeaders,
                    responseBody = preview(responseBytes, responseHeaders),
                    durationMillis = System.currentTimeMillis() - startedAt,
                    modified = modified,
                )
            }
            _state.update {
                it.copy(
                    bytesIn = it.bytesIn + body.size,
                    bytesOut = it.bytesOut + responseBytes.size,
                )
            }
        } catch (err: Exception) {
            updateFlow(flowId) {
                it.copy(
                    error = err.message ?: err.javaClass.simpleName,
                    durationMillis = System.currentTimeMillis() - startedAt,
                )
            }
            log("erro $flowUrl: ${err.message ?: err.javaClass.simpleName}")
            runCatching {
                writeSimpleResponse(output, 502, "Bad Gateway", "Falha de upstream: ${err.message}\n")
            }
        } finally {
            runCatching { upstream?.close() }
        }
    }

    private suspend fun awaitIntercept(
        flowId: Long,
        method: String,
        url: String,
        headers: List<MitmHeader>,
        body: String,
    ): InterceptDecision? {
        while (_state.value.pending != null) {
            if (!_state.value.running) return null
            delay(100)
        }
        if (!_state.value.running) return null
        val deferred = CompletableDeferred<InterceptDecision?>()
        val pending = PendingIntercept(flowId, method, url, headers, body, deferred)
        _state.update { it.copy(pending = pending) }
        log("interceptado: $method $url")
        val result = withTimeoutOrNull(INTERCEPT_TIMEOUT_MS) { deferred.await() }
        _state.update {
            if (it.pending?.flowId == flowId) it.copy(pending = null) else it
        }
        if (result == null) log("interceptação expirou; seguindo sem edição")
        return result
    }

    private fun addFlow(flow: CapturedFlow) {
        _state.update { it.copy(flows = (listOf(flow) + it.flows).take(MAX_FLOWS)) }
    }

    private fun updateFlow(id: Long, block: (CapturedFlow) -> CapturedFlow) {
        _state.update { state ->
            state.copy(flows = state.flows.map { if (it.id == id) block(it) else it })
        }
    }

    private fun log(message: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        _state.update {
            it.copy(logs = (listOf("[$time] $message") + it.logs).take(MAX_LOGS))
        }
    }

    private fun openUpstream(host: String, port: Int, scheme: String): Socket {
        return if (scheme == "https") {
            val base = Socket()
            base.connect(InetSocketAddress(host, port), 15_000)
            base.soTimeout = SOCKET_TIMEOUT_MS
            val ssl = trustAllContext.socketFactory.createSocket(base, host, port, true) as SSLSocket
            ssl.useClientMode = true
            ssl.soTimeout = SOCKET_TIMEOUT_MS
            runCatching {
                ssl.sslParameters = ssl.sslParameters.apply {
                    serverNames = listOf(SNIHostName(host))
                }
            }
            ssl.startHandshake()
            ssl
        } else {
            Socket().apply {
                connect(InetSocketAddress(host, port), 15_000)
                soTimeout = SOCKET_TIMEOUT_MS
            }
        }
    }

    private fun buildServerContext(leaf: LabLeafCertificate, ca: com.erikraft.tool.crypto.LabCaBundle): SSLContext {
        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)
        keyStore.setKeyEntry(
            "mitm-leaf",
            leaf.privateKey,
            KEY_PASSWORD,
            arrayOf(leaf.certificate, ca.certificate),
        )
        val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        factory.init(keyStore, KEY_PASSWORD)
        val context = SSLContext.getInstance("TLS")
        context.init(factory.keyManagers, null, SecureRandom())
        return context
    }

    private fun buildTrustAllContext(): SSLContext {
        val trustAll = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        }
        return SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        }
    }

    private fun targetFor(request: ParsedHead): Triple<String, Int, String>? {
        val target = request.target
        if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
            val uri = runCatching { URI(target) }.getOrNull() ?: return null
            val host = uri.host ?: return null
            val scheme = uri.scheme.lowercase(Locale.US)
            val port = if (uri.port > 0) uri.port else if (scheme == "https") 443 else 80
            val path = (uri.rawPath.ifBlank { "/" }) + (uri.rawQuery?.let { "?$it" } ?: "")
            return Triple(host, port, path)
        }
        val hostHeader = headerValue(request.headers, "Host") ?: return null
        val pair = splitHostPort(hostHeader, 80) ?: return null
        val path = if (target.startsWith("/")) target else "/$target"
        return Triple(pair.first, pair.second, path)
    }

    private fun splitHostPort(value: String, defaultPort: Int): Pair<String, Int>? {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("[")) {
            val end = trimmed.indexOf(']')
            if (end <= 0) return null
            val host = trimmed.substring(1, end)
            val port = trimmed.substring(end + 1).removePrefix(":").toIntOrNull() ?: defaultPort
            return host to port
        }
        val lastColon = trimmed.lastIndexOf(':')
        if (lastColon > 0 && trimmed.indexOf(':') == lastColon) {
            val host = trimmed.substring(0, lastColon)
            val port = trimmed.substring(lastColon + 1).toIntOrNull() ?: defaultPort
            return host to port
        }
        return trimmed to defaultPort
    }

    private fun hostHeader(host: String, port: Int, scheme: String): String {
        val default = (scheme == "https" && port == 443) || (scheme == "http" && port == 80)
        return if (default) host else "$host:$port"
    }

    private fun readHead(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        var previous3 = -1
        var previous2 = -1
        var previous1 = -1
        while (buffer.size() < MAX_HEADER_BYTES) {
            val value = input.read()
            if (value == -1) return null
            buffer.write(value)
            if (previous3 == '\r'.code && previous2 == '\n'.code && previous1 == '\r'.code && value == '\n'.code) {
                return buffer.toByteArray().toString(Charsets.ISO_8859_1)
            }
            previous3 = previous2
            previous2 = previous1
            previous1 = value
        }
        return null
    }

    private fun readBody(input: InputStream, headers: List<MitmHeader>): ByteArray {
        val transfer = headerValue(headers, "Transfer-Encoding").orEmpty()
        if (transfer.contains("chunked", ignoreCase = true)) return readChunked(input)
        val length = headerValue(headers, "Content-Length")?.toLongOrNull() ?: return ByteArray(0)
        if (length <= 0) return ByteArray(0)
        if (length > MAX_BODY_BYTES) throw IllegalStateException("corpo maior que o limite do laboratório")
        return readExactly(input, length.toInt())
    }

    private fun readResponseBody(input: InputStream, response: ParsedHead, method: String): ByteArray {
        val status = response.statusCode() ?: return ByteArray(0)
        if (method.equals("HEAD", true) || status == 204 || status == 304 || status in 100..199) {
            return ByteArray(0)
        }
        val transfer = headerValue(response.headers, "Transfer-Encoding").orEmpty()
        if (transfer.contains("chunked", ignoreCase = true)) return readChunked(input)
        val length = headerValue(response.headers, "Content-Length")?.toLongOrNull()
        if (length != null) {
            if (length <= 0) return ByteArray(0)
            if (length > MAX_BODY_BYTES) throw IllegalStateException("resposta maior que o limite do laboratório")
            return readExactly(input, length.toInt())
        }
        return readUntilEof(input)
    }

    private fun readChunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = readLine(input) ?: break
            val size = line.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size == 0) {
                while (true) {
                    val trailer = readLine(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            if (size > MAX_BODY_BYTES || out.size() + size > MAX_BODY_BYTES) {
                throw IllegalStateException("corpo chunked maior que o limite do laboratório")
            }
            out.write(readExactly(input, size))
            readLine(input)
        }
        return out.toByteArray()
    }

    private fun readExactly(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(out, offset, length - offset)
            if (read == -1) throw IllegalStateException("conexão encerrada antes do corpo completo")
            offset += read
        }
        return out
    }

    private fun readUntilEof(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < MAX_BODY_BYTES) {
            val read = input.read(buffer)
            if (read == -1) break
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (out.size() < MAX_LINE) {
            val value = input.read()
            if (value == -1) return if (out.size() == 0) null else out.toByteArray().toString(Charsets.ISO_8859_1)
            if (value == '\n'.code) {
                val bytes = out.toByteArray()
                val end = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                return String(bytes, 0, end, Charsets.ISO_8859_1)
            }
            out.write(value)
        }
        return null
    }

    private fun writeSimpleResponse(output: OutputStream, code: Int, reason: String, message: String) {
        val body = message.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code $reason\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        writeAll(output, head.toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) writeAll(output, body)
        output.flush()
    }

    private fun writeAll(output: OutputStream, bytes: ByteArray) {
        output.write(bytes)
    }

    private fun preview(bytes: ByteArray, headers: List<MitmHeader>): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size > CAPTURE_PREVIEW_BYTES) {
            val head = bytes.copyOf(CAPTURE_PREVIEW_BYTES)
            return previewBytes(head, headers) + "\n\n… ${bytes.size - CAPTURE_PREVIEW_BYTES} bytes omitidos"
        }
        return previewBytes(bytes, headers)
    }

    private fun previewBytes(bytes: ByteArray, headers: List<MitmHeader>): String {
        val encoding = headerValue(headers, "Content-Encoding").orEmpty().lowercase(Locale.US)
        val decoded = when {
            encoding.contains("gzip") -> runCatching {
                java.util.zip.GZIPInputStream(bytes.inputStream()).use { it.readBytes() }
            }.getOrDefault(bytes)
            encoding.contains("deflate") -> runCatching {
                java.util.zip.InflaterInputStream(bytes.inputStream()).use { it.readBytes() }
            }.getOrDefault(bytes)
            else -> bytes
        }
        val text = decoded.toString(Charsets.UTF_8)
        val controls = text.count { it.toInt() < 0x09 || (it.toInt() in 0x0E..0x1F) }
        if (controls > 0 && controls * 20 > text.length) {
            return "<binário ${bytes.size} bytes>\n" + decoded.take(512).joinToString(" ") {
                String.format(Locale.US, "%02X", it.toInt() and 0xFF)
            }
        }
        return text.take(200_000)
    }

    private fun headerValue(headers: List<MitmHeader>, name: String): String? =
        headers.firstOrNull { it.name.equals(name, ignoreCase = true) }?.value

    private fun setHeader(headers: List<MitmHeader>, name: String, value: String): List<MitmHeader> {
        val filtered = headers.filterNot { it.name.equals(name, ignoreCase = true) }
        return filtered + MitmHeader(name, value)
    }

    private fun removeHeader(headers: List<MitmHeader>, name: String): List<MitmHeader> {
        if (name.isBlank()) return headers
        return headers.filterNot { it.name.equals(name, ignoreCase = true) }
    }

    private data class ParsedHead(
        val method: String,
        val target: String,
        val version: String,
        val reason: String,
        val headers: List<MitmHeader>,
    ) {
        fun statusCode(): Int? =
            if (method.startsWith("HTTP/", ignoreCase = true)) target.toIntOrNull() else null

        companion object {
            fun parse(raw: String): ParsedHead? {
                val lines = raw.split("\r\n")
                val first = lines.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
                val parts = first.split(' ', limit = 3)
                if (parts.size < 2) return null
                val headers = ArrayList<MitmHeader>()
                for (index in 1 until lines.size) {
                    val line = lines[index]
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon <= 0) continue
                    val name = line.substring(0, colon).trim()
                    val value = line.substring(colon + 1).trim()
                    if (name.isNotEmpty()) headers += MitmHeader(name, value)
                }
                return ParsedHead(
                    method = parts[0],
                    target = parts[1],
                    version = parts.getOrElse(2) { "HTTP/1.1" },
                    reason = if (parts[0].startsWith("HTTP/")) parts.getOrElse(2) { "" } else "",
                    headers = headers,
                )
            }
        }
    }
}
