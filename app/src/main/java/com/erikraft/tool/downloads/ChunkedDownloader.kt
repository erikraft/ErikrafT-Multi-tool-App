package com.erikraft.tool.downloads

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.math.max

private const val TAG = "ChunkedDownloader"
private const val MAX_CHUNK_BYTES = 8L * 1024 * 1024
private const val MIN_CHUNK_BYTES = 1L * 1024 * 1024
private const val MAX_CHUNKS = 4_096
private const val MAX_PARALLEL_STREAMS = 4
private const val MAX_RETRIES = 4
private const val STALL_TIMEOUT_MS = 20_000L
private const val SOCKET_TIMEOUT_MS = 25_000
private const val CONNECT_TIMEOUT_MS = 15_000
private const val PROGRESS_INTERVAL_MS = 350L

enum class ChunkStatus { PENDING, DOWNLOADING, RETRYING, DONE, FAILED }

enum class ChunkedDownloadStatus { PROBING, RUNNING, COMPLETED, FAILED, CANCELLED }

data class ChunkProgress(
    val index: Int,
    val start: Long,
    val endExclusive: Long,
    val written: Long,
    val status: ChunkStatus,
    val attempts: Int = 0,
) {
    val length: Long
        get() = if (endExclusive > start) endExclusive - start else 0L

    val fraction: Float
        get() = if (length <= 0L) 0f else (written.toDouble() / length.toDouble()).toFloat().coerceIn(0f, 1f)
}

data class ChunkedDownloadState(
    val id: Long,
    val url: String,
    val fileName: String,
    val status: ChunkedDownloadStatus,
    val totalBytes: Long,
    val chunkSize: Long,
    val chunks: List<ChunkProgress>,
    val bytesPerSecond: Long,
    val activeStreams: Int,
    val message: String,
    val localAddresses: Int,
    val savedPath: String? = null,
    val retries: Int = 0,
) {
    val completedChunks: Int
        get() = chunks.count { it.status == ChunkStatus.DONE }

    val overallFraction: Float
        get() {
            if (totalBytes > 0L) {
                val done = chunks.sumOf { if (it.status == ChunkStatus.DONE) it.length else it.written }
                return (done.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            }
            return if (status == ChunkedDownloadStatus.COMPLETED) 1f else 0f
        }

    val downloadedBytes: Long
        get() = chunks.sumOf { if (it.status == ChunkStatus.DONE) it.length else it.written }
}

/**
 * Mobile "Plexo-style" downloader: an HTTP Range probe followed by parallel, work-stealing
 * chunk transfers. Each square in the UI maps to one chunk of at most 8 MiB (1 MiB for small
 * files). Streams are bound to a local interface when one is available, and a watchdog drops
 * any socket that stays silent for more than 20 seconds so the chunk can be requeued.
 */
object ChunkedDownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val idCounter = AtomicLong(System.currentTimeMillis())
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val activeSockets = ConcurrentHashMap<Long, MutableSet<Socket>>()
    private val _downloads = MutableStateFlow<Map<Long, ChunkedDownloadState>>(emptyMap())
    val downloads: StateFlow<Map<Long, ChunkedDownloadState>> = _downloads.asStateFlow()

    fun start(context: Context, rawUrl: String): Long {
        val url = runCatching { DownloadInputValidator.httpUrl(rawUrl) }.getOrThrow()
        val id = idCounter.incrementAndGet()
        val fileName = chunkedSafeName(Uri.parse(url).lastPathSegment)
        val initial = ChunkedDownloadState(
            id = id,
            url = url,
            fileName = fileName,
            status = ChunkedDownloadStatus.PROBING,
            totalBytes = -1L,
            chunkSize = MAX_CHUNK_BYTES,
            chunks = emptyList(),
            bytesPerSecond = 0L,
            activeStreams = 0,
            message = "Sondando suporte a Range…",
            localAddresses = 0,
        )
        _downloads.update { it + (id to initial) }
        val job = scope.launch {
            runDownload(context.applicationContext, id, URI(url), fileName)
        }
        jobs[id] = job
        job.invokeOnCompletion { jobs.remove(id) }
        return id
    }

    fun retry(context: Context, id: Long) {
        val state = _downloads.value[id] ?: return
        if (jobs[id]?.isActive == true) return
        _downloads.update {
            it + (id to state.copy(
                status = ChunkedDownloadStatus.PROBING,
                chunks = emptyList(),
                message = "Reiniciando…",
                retries = 0,
                savedPath = null,
            ))
        }
        val job = scope.launch {
            runDownload(context.applicationContext, id, URI(state.url), state.fileName)
        }
        jobs[id] = job
        job.invokeOnCompletion { jobs.remove(id) }
    }

    fun cancel(id: Long) {
        jobs.remove(id)?.cancel()
        activeSockets.remove(id)?.forEach { runCatching { it.close() } }
        _downloads.update { map ->
            val current = map[id] ?: return@update map
            map + (id to current.copy(
                status = ChunkedDownloadStatus.CANCELLED,
                message = "Cancelado.",
                activeStreams = 0,
            ))
        }
    }

    fun remove(id: Long) {
        jobs.remove(id)?.cancel()
        activeSockets.remove(id)?.forEach { runCatching { it.close() } }
        _downloads.update { it - id }
    }

    private suspend fun runDownload(context: Context, id: Long, uri: URI, fileName: String) {
        var sink: DownloadSink? = null
        try {
            updateState(id) {
                it.copy(
                    status = ChunkedDownloadStatus.PROBING,
                    message = "Consultando tamanho e suporte a Range…",
                )
            }
            val probe = RawHttpClient.open(uri, rangeStart = 0L, rangeEnd = 0L, localAddress = null)
            val total = probe.totalBytes()
            val acceptsRanges = probe.statusCode == 206
            probe.close()
            if (!acceptsRanges && total <= 0L) {
                throw IOException("O servidor não informou o tamanho do arquivo.")
            }

            val chunkSize = chooseChunkSize(total)
            val chunks = buildChunks(total, chunkSize, acceptsRanges)
            val addresses = collectLocalAddresses(context)
            sink = openSink(context, fileName)

            updateState(id) {
                it.copy(
                    status = ChunkedDownloadStatus.RUNNING,
                    totalBytes = total,
                    chunkSize = chunkSize,
                    chunks = chunks,
                    localAddresses = addresses.size,
                    message = if (acceptsRanges) {
                        "Baixando ${chunks.size} chunks em até $MAX_PARALLEL_STREAMS streams."
                    } else {
                        "Range não suportado; baixando em um único stream."
                    },
                )
            }

            val queue = ConcurrentLinkedQueue(chunks.map { it.index })
            val retries = ConcurrentHashMap<Int, Int>()
            val active = ConcurrentHashMap<Int, ActiveStream>()
            val writer = WorkerWriter(sink)
            val startedAt = System.currentTimeMillis()
            val lastEmit = AtomicLong(0L)

            coroutineScope {
                val localAddressFor = { worker: Int ->
                    if (addresses.isEmpty()) null else addresses[worker % addresses.size]
                }
                val watchdog = launch {
                    while (isActive) {
                        delay(1_000)
                        val now = System.currentTimeMillis()
                        active.forEach { (index, stream) ->
                            if (now - stream.lastActivity > STALL_TIMEOUT_MS) {
                                log(id, "Chunk $index silencioso por >20s; descartando socket.")
                                runCatching { stream.socket.close() }
                                active.remove(index)
                            }
                        }
                    }
                }

                val workers = List(minOf(MAX_PARALLEL_STREAMS, max(1, chunks.size))) { workerIndex ->
                    launch {
                        val localAddress = localAddressFor(workerIndex)
                        while (isActive) {
                            val index = queue.poll() ?: break
                            val chunk = chunks[index]
                            var attempt = retries.getOrDefault(index, 0)
                            while (isActive) {
                                try {
                                    markChunk(id, index, ChunkStatus.DOWNLOADING, 0L, attempt)
                                    transferChunk(
                                        id = id,
                                        uri = uri,
                                        chunk = chunk,
                                        localAddress = localAddress,
                                        total = total,
                                        active = active,
                                        activeSockets = activeSockets,
                                        writer = writer,
                                        onBytes = { bytes ->
                                            if (total > 0L) {
                                                val known = _downloads.value[id]?.chunks?.getOrNull(index)?.written ?: 0L
                                                if (bytes - known >= 512L * 1024 || bytes >= chunk.length) {
                                                    updateChunk(id, index) { cp ->
                                                        cp.copy(written = bytes, status = ChunkStatus.DOWNLOADING)
                                                    }
                                                }
                                            }
                                            val now = System.currentTimeMillis()
                                            if (now - lastEmit.get() >= PROGRESS_INTERVAL_MS) {
                                                lastEmit.set(now)
                                                val elapsed = (now - startedAt).coerceAtLeast(1L)
                                                val done = _downloads.value[id]?.downloadedBytes ?: 0L
                                                updateState(id) {
                                                    it.copy(
                                                        status = ChunkedDownloadStatus.RUNNING,
                                                        bytesPerSecond = done * 1000L / elapsed,
                                                        activeStreams = active.size,
                                                    )
                                                }
                                            }
                                        },
                                    )
                                    markChunk(id, index, ChunkStatus.DONE, chunk.length, attempt)
                                    break
                                } catch (throwable: Throwable) {
                                    active.remove(index)
                                    if (!isActive) break
                                    attempt++
                                    retries[index] = attempt
                                    log(id, "Chunk $index falhou (tentativa $attempt): ${throwable.message ?: throwable.javaClass.simpleName}")
                                    if (attempt >= MAX_RETRIES) {
                                        markChunk(id, index, ChunkStatus.FAILED, 0L, attempt)
                                        break
                                    }
                                    markChunk(id, index, ChunkStatus.RETRYING, 0L, attempt)
                                    delay(600L * attempt)
                                }
                            }
                        }
                    }
                }
                workers.forEach { it.join() }
                watchdog.cancel()
            }

            val result = _downloads.value[id]
            if (result != null && result.chunks.all { it.status == ChunkStatus.DONE }) {
                sink.finish()
                updateState(id) {
                    it.copy(
                        status = ChunkedDownloadStatus.COMPLETED,
                        activeStreams = 0,
                        message = "Concluído.",
                        savedPath = sink.displayPath,
                    )
                }
                log(id, "Download concluído: ${sink.displayPath}")
            } else {
                sink.abort()
                updateState(id) {
                    it.copy(
                        status = ChunkedDownloadStatus.FAILED,
                        activeStreams = 0,
                        message = "Um ou mais chunks falharam após $MAX_RETRIES tentativas.",
                    )
                }
            }
        } catch (throwable: Throwable) {
            runCatching { sink?.abort() }
            val cancelled = throwable is kotlinx.coroutines.CancellationException
            updateState(id) {
                it.copy(
                    status = if (cancelled) ChunkedDownloadStatus.CANCELLED else ChunkedDownloadStatus.FAILED,
                    activeStreams = 0,
                    message = if (cancelled) "Cancelado." else "Falha: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}",
                )
            }
            if (!cancelled) log(id, "Falha no download: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}")
        }
    }

    private suspend fun transferChunk(
        id: Long,
        uri: URI,
        chunk: ChunkProgress,
        localAddress: InetAddress?,
        total: Long,
        active: ConcurrentHashMap<Int, ActiveStream>,
        activeSockets: ConcurrentHashMap<Long, MutableSet<Socket>>,
        writer: WorkerWriter,
        onBytes: (Long) -> Unit,
    ) {
        val endInclusive = if (chunk.endExclusive > chunk.start) chunk.endExclusive - 1 else -1L
        val response = RawHttpClient.open(
            uri = uri,
            rangeStart = chunk.start,
            rangeEnd = endInclusive,
            localAddress = localAddress,
        )
        val socketSet = activeSockets.getOrPut(id) { ConcurrentHashMap.newKeySet() }
        socketSet.add(response.socket)
        val stream = ActiveStream(response.socket, System.currentTimeMillis())
        active[chunk.index] = stream
        try {
            if (response.statusCode != 206 && !(response.statusCode == 200 && chunk.start == 0L)) {
                throw IOException("Resposta HTTP ${response.statusCode} para o chunk ${chunk.index}.")
            }
            val expected = if (chunk.endExclusive > chunk.start) chunk.endExclusive - chunk.start else -1L
            var written = 0L
            val buffer = ByteArray(128 * 1024)
            val chunked = response.isChunked
            if (chunked) {
                written = readChunked(response.input, buffer, chunk.start, writer) { count ->
                    stream.lastActivity = System.currentTimeMillis()
                    onBytes(count)
                }
            } else {
                val limit = if (expected > 0) expected else Long.MAX_VALUE
                while (written < limit) {
                    if (!currentCoroutineContext().isActive) throw IOException("Cancelado")
                    val toRead = minOf(buffer.size.toLong(), limit - written).toInt()
                    if (toRead <= 0) break
                    val read = response.input.read(buffer, 0, toRead)
                    if (read < 0) break
                    if (read == 0) {
                        stream.lastActivity = System.currentTimeMillis()
                        continue
                    }
                    writer.write(chunk.start + written, buffer, read)
                    written += read
                    stream.lastActivity = System.currentTimeMillis()
                    onBytes(written)
                }
            }
            if (expected > 0 && written < expected) {
                throw IOException("Chunk ${chunk.index} incompleto: $written/$expected bytes.")
            }
            if (total <= 0L) {
                // Unknown total: one open-ended chunk, so expose progress only once complete.
                onBytes(written)
            }
        } finally {
            socketSet.remove(response.socket)
            active.remove(chunk.index)
            response.close()
        }
    }

    private fun readChunked(
        input: InputStream,
        buffer: ByteArray,
        base: Long,
        writer: WorkerWriter,
        onBytes: (Long) -> Unit,
    ): Long {
        var written = 0L
        while (true) {
            val sizeLine = readHttpLine(input)
            val size = sizeLine.substringBefore(';').trim().toLongOrNull(16) ?: break
            if (size == 0L) {
                readHttpLine(input)
                break
            }
            var remaining = size
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) throw IOException("Conexão encerrada durante chunked transfer.")
                writer.write(base + written, buffer, read)
                written += read
                remaining -= read
                onBytes(written)
            }
            readHttpLine(input)
        }
        return written
    }

    private fun chooseChunkSize(total: Long): Long {
        if (total <= 0L) return MAX_CHUNK_BYTES
        if (total <= MIN_CHUNK_BYTES) return total
        if (total <= MAX_CHUNK_BYTES) return MIN_CHUNK_BYTES
        val byChunkCap = (total + MAX_CHUNKS - 1) / MAX_CHUNKS
        return max(MAX_CHUNK_BYTES, byChunkCap)
    }

    private fun buildChunks(total: Long, chunkSize: Long, acceptsRanges: Boolean): List<ChunkProgress> {
        if (total <= 0L) {
            return listOf(ChunkProgress(0, 0L, -1L, 0L, ChunkStatus.PENDING))
        }
        if (!acceptsRanges) {
            return listOf(ChunkProgress(0, 0L, total, 0L, ChunkStatus.PENDING))
        }
        val chunks = mutableListOf<ChunkProgress>()
        var start = 0L
        var index = 0
        while (start < total) {
            val end = minOf(start + chunkSize, total)
            chunks += ChunkProgress(index, start, end, 0L, ChunkStatus.PENDING)
            start = end
            index++
        }
        return chunks
    }

    private fun collectLocalAddresses(context: Context): List<InetAddress> {
        return runCatching {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return emptyList()
            val result = LinkedHashSet<InetAddress>()
            manager.allNetworks.forEach { network ->
                val properties = manager.getLinkProperties(network) ?: return@forEach
                properties.linkAddresses.forEach { link ->
                    val address = link.address
                    if (address is Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress) {
                        result.add(address)
                    }
                }
            }
            result.toList()
        }.getOrDefault(emptyList())
    }

    private fun markChunk(id: Long, index: Int, status: ChunkStatus, written: Long, attempts: Int) {
        updateChunk(id, index) { it.copy(status = status, written = written, attempts = attempts) }
    }

    private fun updateChunk(id: Long, index: Int, transform: (ChunkProgress) -> ChunkProgress) {
        _downloads.update { map ->
            val current = map[id] ?: return@update map
            val chunks = current.chunks.toMutableList()
            if (index !in chunks.indices) return@update map
            chunks[index] = transform(chunks[index])
            map + (id to current.copy(chunks = chunks))
        }
    }

    private fun updateState(id: Long, transform: (ChunkedDownloadState) -> ChunkedDownloadState) {
        _downloads.update { map ->
            val current = map[id] ?: return@update map
            map + (id to transform(current))
        }
    }

    private fun log(id: Long, message: String) {
        Log.d(TAG, "[$id] $message")
    }

    private class ActiveStream(
        val socket: Socket,
        @Volatile var lastActivity: Long,
    )

    /** Writes chunk payloads at absolute offsets through the shared positional sink. */
    private class WorkerWriter(
        private val sink: DownloadSink,
    ) {
        fun write(position: Long, data: ByteArray, length: Int) {
            sink.write(position, data, 0, length)
        }
    }

    private fun openSink(context: Context, fileName: String): DownloadSink {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, guessMime(fileName))
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DolphyChunked")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = context.contentResolver.insert(collection, values)
                ?: throw IOException("MediaStore recusou o arquivo de destino.")
            val descriptor = context.contentResolver.openFileDescriptor(uri, "rw")
                ?: throw IOException("Não foi possível abrir o arquivo de destino.")
            val stream = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
            val sink = ChannelSink(stream.channel, stream)
            sink.onFinish = {
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                context.contentResolver.update(uri, done, null, null)
            }
            sink.onAbort = {
                runCatching { context.contentResolver.delete(uri, null, null) }
            }
            sink.displayPath = "Downloads/DolphyChunked/$fileName"
            sink
        } else {
            val directory = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "DolphyChunked",
            )
            if (!directory.exists() && !directory.mkdirs()) {
                throw IOException("Não foi possível criar a pasta de downloads.")
            }
            val file = File(directory, fileName)
            val raf = RandomAccessFile(file, "rw")
            val sink = RandomFileSink(raf)
            sink.onAbort = { runCatching { file.delete() } }
            sink.displayPath = file.absolutePath
            sink
        }
    }

    private fun guessMime(name: String): String =
        java.net.URLConnection.guessContentTypeFromName(name) ?: "application/octet-stream"

    internal abstract class DownloadSink : Closeable {
        var displayPath: String = ""
        var onFinish: () -> Unit = {}
        var onAbort: () -> Unit = {}
        abstract fun write(position: Long, data: ByteArray, offset: Int, length: Int)
        fun finish() {
            runCatching { flush() }
            runCatching { close() }
            runCatching { onFinish() }
        }
        fun abort() {
            runCatching { close() }
            runCatching { onAbort() }
        }
        open fun flush() {}
    }

    private class ChannelSink(
        private val channel: FileChannel,
        private val stream: Closeable,
    ) : DownloadSink() {
        override fun write(position: Long, data: ByteArray, offset: Int, length: Int) {
            val buffer = ByteBuffer.wrap(data, offset, length)
            var written = 0
            while (buffer.hasRemaining()) {
                written += channel.write(buffer, position + written)
            }
        }

        override fun flush() {
            runCatching { channel.force(true) }
        }

        override fun close() {
            runCatching { channel.close() }
            runCatching { stream.close() }
        }
    }

    private class RandomFileSink(private val file: RandomAccessFile) : DownloadSink() {
        @Synchronized
        override fun write(position: Long, data: ByteArray, offset: Int, length: Int) {
            file.seek(position)
            file.write(data, offset, length)
        }

        override fun flush() {
            runCatching { file.fd.sync() }
        }

        override fun close() {
            runCatching { file.close() }
        }
    }
}

private fun chunkedSafeName(value: String?): String {
    val name = value.orEmpty()
        .substringAfterLast('/')
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .trim('.', '_')
        .take(120)
    return name.ifBlank { "download-${System.currentTimeMillis()}.bin" }
}

private fun readHttpLine(input: InputStream): String {
    val builder = StringBuilder()
    while (true) {
        val value = input.read()
        if (value == -1) break
        if (value == '\n'.code) break
        if (value != '\r'.code) builder.append(value.toChar())
    }
    return builder.toString()
}

/** Minimal HTTP/1.1 Range client over a bound socket (no external HTTP dependency). */
private object RawHttpClient {
    class Response(
        val socket: Socket,
        val input: InputStream,
        val statusCode: Int,
        val headers: Map<String, String>,
    ) : Closeable {
        val isChunked: Boolean
            get() = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true

        fun totalBytes(): Long {
            val contentRange = headers["content-range"]
            if (contentRange != null) {
                val total = contentRange.substringAfter('/', "").trim()
                total.toLongOrNull()?.let { return it }
            }
            return headers["content-length"]?.toLongOrNull() ?: -1L
        }

        override fun close() {
            runCatching { input.close() }
            runCatching { socket.close() }
        }
    }

    fun open(
        uri: URI,
        rangeStart: Long,
        rangeEnd: Long,
        localAddress: InetAddress?,
    ): Response {
        var current = uri
        var redirects = 0
        while (true) {
            val scheme = current.scheme?.lowercase()
                ?: throw IOException("URL sem esquema.")
            val host = current.host ?: throw IOException("URL sem host.")
            val port = if (current.port > 0) current.port else if (scheme == "https") 443 else 80
            val socket = openSocket(scheme, host, port, localAddress)
            try {
                val path = (current.rawPath.ifBlank { "/" }) +
                    (current.rawQuery?.let { "?$it" } ?: "")
                val hostHeader = if ((scheme == "https" && port == 443) || (scheme == "http" && port == 80)) {
                    host
                } else {
                    "$host:$port"
                }
                val request = buildString {
                    append("GET ").append(path).append(" HTTP/1.1\r\n")
                    append("Host: ").append(hostHeader).append("\r\n")
                    append("User-Agent: DolphyChunked/1.0 (Android)\r\n")
                    append("Accept: */*\r\n")
                    append("Accept-Encoding: identity\r\n")
                    append("Connection: close\r\n")
                    if (rangeEnd >= 0) {
                        append("Range: bytes=").append(rangeStart).append('-').append(rangeEnd).append("\r\n")
                    } else if (rangeStart > 0L) {
                        append("Range: bytes=").append(rangeStart).append("-\r\n")
                    }
                    append("\r\n")
                }
                socket.getOutputStream().apply {
                    write(request.toByteArray(Charsets.ISO_8859_1))
                    flush()
                }
                val input = BufferedInputStream(socket.getInputStream(), 128 * 1024)
                val statusLine = readHttpLine(input)
                if (statusLine.isBlank()) throw IOException("Resposta vazia do servidor.")
                val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                    ?: throw IOException("Status HTTP inválido: $statusLine")
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readHttpLine(input)
                    if (line.isEmpty()) break
                    val separator = line.indexOf(':')
                    if (separator > 0) {
                        headers[line.substring(0, separator).trim().lowercase()] =
                            line.substring(separator + 1).trim()
                    }
                }
                if (status in 300..399) {
                    val location = headers["location"]
                    if (!location.isNullOrBlank() && redirects < 5) {
                        runCatching { socket.close() }
                        current = current.resolve(location)
                        redirects++
                        continue
                    }
                }
                return Response(socket, input, status, headers)
            } catch (throwable: Throwable) {
                runCatching { socket.close() }
                throw throwable
            }
        }
    }

    private fun openSocket(
        scheme: String,
        host: String,
        port: Int,
        localAddress: InetAddress?,
    ): Socket {
        val address = InetSocketAddress(host, port)
        if (scheme != "https") {
            val socket = Socket()
            if (localAddress != null) socket.bind(InetSocketAddress(localAddress, 0))
            socket.connect(address, CONNECT_TIMEOUT_MS)
            socket.soTimeout = SOCKET_TIMEOUT_MS
            return socket
        }
        val raw = Socket()
        if (localAddress != null) raw.bind(InetSocketAddress(localAddress, 0))
        raw.connect(address, CONNECT_TIMEOUT_MS)
        raw.soTimeout = SOCKET_TIMEOUT_MS
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
            .createSocket(raw, host, port, true) as SSLSocket
        ssl.soTimeout = SOCKET_TIMEOUT_MS
        val parameters = ssl.sslParameters
        parameters.endpointIdentificationAlgorithm = "HTTPS"
        ssl.sslParameters = parameters
        ssl.startHandshake()
        return ssl
    }
}
