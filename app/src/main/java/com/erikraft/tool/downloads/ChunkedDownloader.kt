package com.erikraft.tool.downloads

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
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
import java.net.BindException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketException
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
private const val MAX_VALIDATOR_RESTARTS = 1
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
 *
 * Range transfers are only trusted while the file stays byte-identical: a strong validator
 * (ETag or Last-Modified) captured at probe time must be present and unchanged on every 206
 * response, otherwise the partial output is discarded and the run restarts once. Servers that
 * ignore Range (200) or omit a complete length are handled as a single whole-file stream.
 */
object ChunkedDownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val idCounter = AtomicLong(System.currentTimeMillis())
    private val tokenCounter = AtomicLong(0L)
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val currentToken = ConcurrentHashMap<Long, Long>()
    private val activeSockets = ConcurrentHashMap<Long, MutableSet<Socket>>()
    private val cancelledTokens = ConcurrentHashMap.newKeySet<Long>()
    private val finalizingTokens = ConcurrentHashMap.newKeySet<Long>()
    private val lifecycleLock = Any()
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
        launchRun(context, id, URI(url), fileName)
        return id
    }

    fun retry(context: Context, id: Long) {
        val state = _downloads.value[id] ?: return
        if (jobs[id]?.isActive == true) return
        forceState(id) {
            it.copy(
                status = ChunkedDownloadStatus.PROBING,
                chunks = emptyList(),
                message = "Reiniciando…",
                retries = 0,
                savedPath = null,
                bytesPerSecond = 0L,
                activeStreams = 0,
            )
        }
        launchRun(context, id, URI(state.url), state.fileName)
    }

    fun cancel(id: Long) {
        val token = currentToken[id] ?: return
        synchronized(lifecycleLock) {
            // Once finalisation owns the run, a cancel must not race the publication.
            if (finalizingTokens.contains(token)) return
            cancelledTokens.add(token)
        }
        activeSockets.remove(id)?.forEach { runCatching { it.close() } }
        jobs[id]?.cancel()
        forceState(id) {
            it.copy(status = ChunkedDownloadStatus.CANCELLED, message = "Cancelado.", activeStreams = 0)
        }
    }

    fun remove(id: Long) {
        currentToken[id]?.let { token ->
            synchronized(lifecycleLock) { cancelledTokens.add(token) }
        }
        jobs[id]?.cancel()
        activeSockets.remove(id)?.forEach { runCatching { it.close() } }
        _downloads.update { it - id }
    }

    private fun launchRun(context: Context, id: Long, uri: URI, fileName: String) {
        val previous = jobs[id]
        val token = tokenCounter.incrementAndGet()
        currentToken[id] = token
        val job = scope.launch {
            // A retry must wait for the cancelled run and its cleanup before writing.
            previous?.join()
            runDownload(context.applicationContext, id, token, uri, fileName)
        }
        jobs[id] = job
        job.invokeOnCompletion {
            // Remove only if the map still points at this run.
            jobs.remove(id, job)
            currentToken.remove(id, token)
            cancelledTokens.remove(token)
            finalizingTokens.remove(token)
        }
    }

    private suspend fun runDownload(context: Context, id: Long, token: Long, uri: URI, fileName: String) {
        var restarts = 0
        try {
            while (true) {
                var sink: DownloadSink? = null
                try {
                    updateState(id, token) {
                        it.copy(status = ChunkedDownloadStatus.PROBING, message = "Consultando tamanho e suporte a Range…")
                    }
                    val sockets = activeSockets.getOrPut(id) { ConcurrentHashMap.newKeySet() }
                    val register: (Socket) -> Unit = { socket -> sockets.add(socket) }

                    // Probe with a one-byte Range to learn support and total size.
                    val ranged = RawHttpClient.open(uri, rangeStart = 0L, rangeEnd = 0L, localAddress = null, onSocketCreated = register)
                    var acceptsRanges: Boolean
                    var total: Long
                    var validator: String?
                    try {
                        acceptsRanges = ranged.statusCode == 206
                        total = ranged.totalBytes()
                        validator = ranged.validator
                        // A 206 without a complete Content-Range length cannot seed the plan.
                        if (acceptsRanges && total <= 0L) acceptsRanges = false
                    } finally {
                        ranged.close()
                    }

                    // Whole-file mode: the server ignored Range, or the ranged probe was unusable.
                    if (!acceptsRanges) {
                        val full = RawHttpClient.open(uri, rangeStart = -1L, rangeEnd = -1L, localAddress = null, onSocketCreated = register)
                        try {
                            total = full.totalBytes()
                            validator = full.validator ?: validator
                        } finally {
                            full.close()
                        }
                    }
                    val wholeFile = !acceptsRanges
                    if (!wholeFile && total <= 0L) {
                        throw IOException("O servidor não informou o tamanho do arquivo.")
                    }

                    val chunkSize = chooseChunkSize(total)
                    val chunks = buildChunks(total, chunkSize, acceptsRanges)
                    val addresses = collectLocalAddresses(context)
                    sink = openSink(context, fileName, token)

                    updateState(id, token) {
                        it.copy(
                            status = ChunkedDownloadStatus.RUNNING,
                            totalBytes = total,
                            chunkSize = chunkSize,
                            chunks = chunks,
                            localAddresses = addresses.size,
                            message = when {
                                wholeFile && total > 0L -> "Range não suportado; baixando ${formatBytes(total)} em um único stream."
                                wholeFile -> "Tamanho desconhecido; baixando em um único stream."
                                else -> "Baixando ${chunks.size} chunks em até $MAX_PARALLEL_STREAMS streams."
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
                                val preferred = if (addresses.isEmpty()) null else addresses[workerIndex % addresses.size]
                                var localAddress = preferred
                                var fellBack = false
                                while (isActive) {
                                    val index = queue.poll() ?: break
                                    val chunk = chunks[index]
                                    var attempt = retries.getOrDefault(index, 0)
                                    while (isActive) {
                                        try {
                                            markChunk(id, token, index, ChunkStatus.DOWNLOADING, 0L, attempt)
                                            transferChunk(
                                                id = id,
                                                uri = uri,
                                                chunk = chunk,
                                                localAddress = localAddress,
                                                total = total,
                                                wholeFile = wholeFile,
                                                validator = validator,
                                                active = active,
                                                sockets = sockets,
                                                writer = writer,
                                                onSocketCreated = register,
                                                onBytes = { bytes ->
                                                    if (total > 0L) {
                                                        val known = _downloads.value[id]?.chunks?.getOrNull(index)?.written ?: 0L
                                                        if (bytes - known >= 512L * 1024 || bytes >= chunk.length) {
                                                            updateChunk(id, token, index) { cp ->
                                                                cp.copy(written = bytes, status = ChunkStatus.DOWNLOADING)
                                                            }
                                                        }
                                                    }
                                                    val now = System.currentTimeMillis()
                                                    if (now - lastEmit.get() >= PROGRESS_INTERVAL_MS) {
                                                        lastEmit.set(now)
                                                        val elapsed = (now - startedAt).coerceAtLeast(1L)
                                                        val done = _downloads.value[id]?.downloadedBytes ?: 0L
                                                        updateState(id, token) {
                                                            it.copy(
                                                                status = ChunkedDownloadStatus.RUNNING,
                                                                bytesPerSecond = done * 1000L / elapsed,
                                                                activeStreams = active.size,
                                                            )
                                                        }
                                                    }
                                                },
                                            )
                                            markChunk(id, token, index, ChunkStatus.DONE, chunk.length, attempt)
                                            break
                                        } catch (throwable: Throwable) {
                                            active.remove(index)
                                            if (!isActive) break
                                            if (throwable is ValidatorChangedException) {
                                                // Stop the whole run: the sampled file no longer matches.
                                                throw throwable
                                            }
                                            if (localAddress != null && !fellBack && isAddressFailure(throwable)) {
                                                // The chosen interface stopped working; fall back to the default route.
                                                fellBack = true
                                                localAddress = null
                                                log(id, "Chunk $index: falha de bind/conexão em $localAddress; repetindo pela rota padrão.")
                                                continue
                                            }
                                            attempt++
                                            retries[index] = attempt
                                            log(id, "Chunk $index falhou (tentativa $attempt): ${throwable.message ?: throwable.javaClass.simpleName}")
                                            if (attempt >= MAX_RETRIES) {
                                                markChunk(id, token, index, ChunkStatus.FAILED, 0L, attempt)
                                                break
                                            }
                                            markChunk(id, token, index, ChunkStatus.RETRYING, 0L, attempt)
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
                    if (result != null && result.chunks.isNotEmpty() && result.chunks.all { it.status == ChunkStatus.DONE }) {
                        val claimed = synchronized(lifecycleLock) {
                            if (cancelledTokens.contains(token)) {
                                false
                            } else {
                                finalizingTokens.add(token)
                                true
                            }
                        }
                        if (!claimed) {
                            sink.abort()
                            updateState(id, token) {
                                it.copy(status = ChunkedDownloadStatus.CANCELLED, activeStreams = 0, message = "Cancelado.")
                            }
                            return
                        }
                        try {
                            sink.finish()
                            updateState(id, token) {
                                it.copy(
                                    status = ChunkedDownloadStatus.COMPLETED,
                                    activeStreams = 0,
                                    message = "Concluído.",
                                    savedPath = sink.displayPath,
                                )
                            }
                            log(id, "Download concluído: ${sink.displayPath}")
                        } finally {
                            finalizingTokens.remove(token)
                        }
                        return
                    }

                    sink.abort()
                    updateState(id, token) {
                        it.copy(
                            status = ChunkedDownloadStatus.FAILED,
                            activeStreams = 0,
                            message = "Um ou mais chunks falharam após $MAX_RETRIES tentativas.",
                        )
                    }
                    return
                } catch (throwable: ValidatorChangedException) {
                    runCatching { sink?.abort() }
                    if (restarts >= MAX_VALIDATOR_RESTARTS || !currentCoroutineContext().isActive) {
                        updateState(id, token) {
                            it.copy(
                                status = ChunkedDownloadStatus.FAILED,
                                activeStreams = 0,
                                message = "O arquivo mudou no servidor durante o download.",
                            )
                        }
                        return
                    }
                    restarts++
                    updateState(id, token) {
                        it.copy(message = "Arquivo alterado no servidor; reiniciando o download…")
                    }
                } catch (throwable: Throwable) {
                    runCatching { sink?.abort() }
                    val cancelled = throwable is CancellationException
                    updateState(id, token) {
                        it.copy(
                            status = if (cancelled) ChunkedDownloadStatus.CANCELLED else ChunkedDownloadStatus.FAILED,
                            activeStreams = 0,
                            message = if (cancelled) "Cancelado." else "Falha: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}",
                        )
                    }
                    if (!cancelled) log(id, "Falha no download: ${throwable.localizedMessage ?: throwable.javaClass.simpleName}")
                    return
                }
            }
        } finally {
            activeSockets.remove(id)
        }
    }

    private suspend fun transferChunk(
        id: Long,
        uri: URI,
        chunk: ChunkProgress,
        localAddress: InetAddress?,
        total: Long,
        wholeFile: Boolean,
        validator: String?,
        active: ConcurrentHashMap<Int, ActiveStream>,
        sockets: MutableSet<Socket>,
        writer: WorkerWriter,
        onSocketCreated: (Socket) -> Unit,
        onBytes: (Long) -> Unit,
    ) {
        val response = if (wholeFile) {
            RawHttpClient.open(uri, rangeStart = -1L, rangeEnd = -1L, localAddress = localAddress, onSocketCreated = onSocketCreated)
        } else {
            val endInclusive = if (chunk.endExclusive > chunk.start) chunk.endExclusive - 1 else -1L
            RawHttpClient.open(uri, rangeStart = chunk.start, rangeEnd = endInclusive, localAddress = localAddress, onSocketCreated = onSocketCreated)
        }
        val stream = ActiveStream(response.socket, System.currentTimeMillis())
        active[chunk.index] = stream
        try {
            if (wholeFile) {
                if (response.statusCode != 200) {
                    throw IOException("Resposta HTTP ${response.statusCode} inesperada para o arquivo inteiro.")
                }
            } else {
                if (response.statusCode != 206) {
                    throw IOException("Resposta HTTP ${response.statusCode} para o chunk ${chunk.index}.")
                }
                val range = response.contentRange
                    ?: throw IOException("Resposta 206 sem Content-Range para o chunk ${chunk.index}.")
                val expectedEnd = chunk.endExclusive - 1
                if (range.start != chunk.start || range.end != expectedEnd) {
                    throw IOException("Content-Range ${range.start}-${range.end} não cobre o chunk ${chunk.index} ($chunk.start-$expectedEnd).")
                }
                if (total > 0L && range.total != null && range.total != total) {
                    throw IOException("O tamanho do arquivo mudou ($total → ${range.total}).")
                }
            }

            if (validator != null) {
                val got = response.validator
                if (got == null || got != validator) throw ValidatorChangedException()
            }

            val expected = when {
                !wholeFile -> chunk.endExclusive - chunk.start
                total > 0L -> total
                else -> response.contentLength ?: -1L
            }
            var written = 0L
            val buffer = ByteArray(128 * 1024)
            if (response.isChunked) {
                written = readChunked(response.input, buffer, chunk.start, expected, writer) { count ->
                    stream.lastActivity = System.currentTimeMillis()
                    onBytes(count)
                }
            } else {
                val limit = if (expected >= 0L) expected else Long.MAX_VALUE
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
            if (expected > 0L && written < expected) {
                throw IOException("Chunk ${chunk.index} incompleto: $written/$expected bytes.")
            }
            if (expected == 0L) onBytes(0L)
        } finally {
            sockets.remove(response.socket)
            active.remove(chunk.index)
            response.close()
        }
    }

    private fun readChunked(
        input: InputStream,
        buffer: ByteArray,
        base: Long,
        limit: Long,
        writer: WorkerWriter,
        onBytes: (Long) -> Unit,
    ): Long {
        var written = 0L
        while (true) {
            val sizeLine = readHttpLine(input)
                ?: throw IOException("Framing chunked interrompido antes do terminador.")
            val size = sizeLine.substringBefore(';').trim().toLongOrNull(16)
                ?: throw IOException("Tamanho de chunk inválido: '$sizeLine'.")
            if (size == 0L) {
                consumeTrailers(input)
                break
            }
            var remaining = size
            while (remaining > 0) {
                val bound = if (limit >= 0L) limit - written else Long.MAX_VALUE
                if (limit >= 0L && bound <= 0L) {
                    throw IOException("Segmento chunked excede o intervalo planejado do chunk.")
                }
                val toRead = minOf(buffer.size.toLong(), remaining, bound).toInt()
                if (toRead <= 0) throw IOException("Segmento chunked excede o intervalo planejado do chunk.")
                val read = input.read(buffer, 0, toRead)
                if (read < 0) throw IOException("Conexão encerrada durante chunked transfer.")
                writer.write(base + written, buffer, read)
                written += read
                remaining -= read
                onBytes(written)
            }
            readHttpLine(input) ?: throw IOException("Framing chunked interrompido.")
        }
        return written
    }

    /** Reads trailer headers until the terminating blank line; EOF here is a framing error. */
    private fun consumeTrailers(input: InputStream) {
        while (true) {
            val line = readHttpLine(input) ?: throw IOException("Framing chunked interrompido nos trailers.")
            if (line.isEmpty()) return
        }
    }

    private fun chooseChunkSize(total: Long): Long {
        if (total <= 0L) return MAX_CHUNK_BYTES
        if (total <= MIN_CHUNK_BYTES) return total
        if (total <= MAX_CHUNK_BYTES) return MIN_CHUNK_BYTES
        // Ceiling division without overflow (total is a positive Long here).
        val byChunkCap = total / MAX_CHUNKS + if (total % MAX_CHUNKS == 0L) 0L else 1L
        return max(MAX_CHUNK_BYTES, byChunkCap)
    }

    private fun buildChunks(total: Long, chunkSize: Long, acceptsRanges: Boolean): List<ChunkProgress> {
        if (total <= 0L || !acceptsRanges) {
            return listOf(ChunkProgress(0, 0L, if (total > 0L) total else -1L, 0L, ChunkStatus.PENDING))
        }
        val chunks = mutableListOf<ChunkProgress>()
        var start = 0L
        var index = 0
        while (start < total) {
            val end = start + minOf(chunkSize, total - start)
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

    private fun isAddressFailure(throwable: Throwable): Boolean = when (throwable) {
        is BindException, is ConnectException, is NoRouteToHostException -> true
        is SocketException -> {
            val message = throwable.message?.lowercase().orEmpty()
            message.contains("bind") || message.contains("assign") || message.contains("cannot assign")
        }
        else -> false
    }

    private fun markChunk(id: Long, token: Long, index: Int, status: ChunkStatus, written: Long, attempts: Int) {
        updateChunk(id, token, index) { it.copy(status = status, written = written, attempts = attempts) }
    }

    private fun updateChunk(id: Long, token: Long, index: Int, transform: (ChunkProgress) -> ChunkProgress) {
        _downloads.update { map ->
            if (currentToken[id] != token) return@update map
            val current = map[id] ?: return@update map
            val chunks = current.chunks.toMutableList()
            if (index !in chunks.indices) return@update map
            chunks[index] = transform(chunks[index])
            map + (id to current.copy(chunks = chunks))
        }
    }

    private fun updateState(id: Long, token: Long, transform: (ChunkedDownloadState) -> ChunkedDownloadState) {
        _downloads.update { map ->
            if (currentToken[id] != token) return@update map
            val current = map[id] ?: return@update map
            map + (id to transform(current))
        }
    }

    private fun forceState(id: Long, transform: (ChunkedDownloadState) -> ChunkedDownloadState) {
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

    /** Thrown when a 206 response no longer matches the validator captured at probe time. */
    private class ValidatorChangedException : IOException("O arquivo mudou no servidor.")

    /** Writes chunk payloads at absolute offsets through the shared positional sink. */
    private class WorkerWriter(
        private val sink: DownloadSink,
    ) {
        fun write(position: Long, data: ByteArray, length: Int) {
            sink.write(position, data, 0, length)
        }
    }

    private fun openSink(context: Context, fileName: String, runToken: Long): DownloadSink {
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
            val descriptor = try {
                context.contentResolver.openFileDescriptor(uri, "rw")
            } catch (throwable: Throwable) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw throwable
            }
            if (descriptor == null) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw IOException("Não foi possível abrir o arquivo de destino.")
            }
            val stream = ParcelFileDescriptor.AutoCloseOutputStream(descriptor)
            val sink = ChannelSink(stream.channel, stream)
            val storedName = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.Downloads.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull() ?: fileName
            sink.displayPath = "Downloads/DolphyChunked/$storedName"
            sink.onFinish = {
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                val rows = context.contentResolver.update(uri, done, null, null)
                if (rows != 1) throw IOException("MediaStore não publicou o download (linhas afetadas: $rows).")
            }
            sink.onAbort = {
                runCatching { context.contentResolver.delete(uri, null, null) }
            }
            sink
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                throw IOException(
                    "Sem acesso a arquivos (WRITE_EXTERNAL_STORAGE). Conceda a permissão de armazenamento " +
                        "nas configurações do app para salvar em Downloads no Android 9 ou anterior.",
                )
            }
            val directory = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "DolphyChunked",
            )
            if (!directory.exists() && !directory.mkdirs()) {
                throw IOException("Não foi possível criar a pasta de downloads.")
            }
            // Write to a per-run temporary file, then publish under a non-colliding name.
            val tempFile = File(directory, ".$fileName.$runToken.part")
            val raf = RandomAccessFile(tempFile, "rw")
            val sink = RandomFileSink(raf)
            sink.displayPath = fileName
            sink.onFinish = {
                val finalFile = uniqueFile(directory, fileName)
                if (!tempFile.renameTo(finalFile)) {
                    throw IOException("Não foi possível publicar o download em $finalFile.")
                }
                sink.displayPath = finalFile.absolutePath
            }
            sink.onAbort = {
                runCatching { tempFile.delete() }
            }
            sink
        }
    }

    private fun uniqueFile(directory: File, name: String): File {
        val direct = File(directory, name)
        if (!direct.exists()) return direct
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = File(directory, "$base ($index)$extension")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    private fun guessMime(name: String): String =
        java.net.URLConnection.guessContentTypeFromName(name) ?: "application/octet-stream"

    internal abstract class DownloadSink : Closeable {
        var displayPath: String = ""
        var onFinish: () -> Unit = {}
        var onAbort: () -> Unit = {}
        abstract fun write(position: Long, data: ByteArray, offset: Int, length: Int)

        /** Completes the download, propagating the first finalisation failure. */
        fun finish() {
            var error: Throwable? = null
            try {
                flush()
            } catch (throwable: Throwable) {
                error = throwable
            }
            try {
                close()
            } catch (throwable: Throwable) {
                error = error?.apply { addSuppressed(throwable) } ?: throwable
            }
            try {
                onFinish()
            } catch (throwable: Throwable) {
                error = error?.apply { addSuppressed(throwable) } ?: throwable
            }
            error?.let { throw it }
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
            channel.force(true)
        }

        override fun close() {
            var error: Throwable? = null
            try {
                channel.close()
            } catch (throwable: Throwable) {
                error = throwable
            }
            try {
                stream.close()
            } catch (throwable: Throwable) {
                error = error?.apply { addSuppressed(throwable) } ?: throwable
            }
            error?.let { throw it }
        }
    }

    private class RandomFileSink(private val file: RandomAccessFile) : DownloadSink() {
        @Synchronized
        override fun write(position: Long, data: ByteArray, offset: Int, length: Int) {
            file.seek(position)
            file.write(data, offset, length)
        }

        override fun flush() {
            file.fd.sync()
        }

        override fun close() {
            file.close()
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

/** Reads a CRLF-terminated line, returning null only at a clean EOF before any byte. */
private fun readHttpLine(input: InputStream): String? {
    val builder = StringBuilder()
    var sawByte = false
    while (true) {
        val value = input.read()
        if (value == -1) {
            if (!sawByte) return null
            throw IOException("Fim de arquivo inesperado no meio de uma linha HTTP.")
        }
        sawByte = true
        if (value == '\n'.code) break
        if (value != '\r'.code) builder.append(value.toChar())
    }
    return builder.toString()
}

private fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return "%.1f %s".format(java.util.Locale.getDefault(), value, units[index])
}

/** Minimal HTTP/1.1 Range client over a bound socket (no external HTTP dependency). */
private object RawHttpClient {
    data class ContentRange(val start: Long, val end: Long, val total: Long?)

    class Response(
        val socket: Socket,
        val input: InputStream,
        val statusCode: Int,
        val headers: Map<String, String>,
    ) : Closeable {
        val isChunked: Boolean
            get() = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true

        val contentLength: Long?
            get() = headers["content-length"]?.trim()?.toLongOrNull()

        val contentRange: ContentRange?
            get() = parseContentRange(headers["content-range"])

        /** ETag first, then Last-Modified; null when the server offers no validator. */
        val validator: String?
            get() = headers["etag"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: headers["last-modified"]?.trim()?.takeIf { it.isNotEmpty() }

        fun totalBytes(): Long {
            // Never trust the partial Content-Length of a 206; only Content-Range carries the total.
            if (statusCode == 206) return contentRange?.total ?: -1L
            return contentLength ?: -1L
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
        onSocketCreated: (Socket) -> Unit,
    ): Response {
        var current = uri
        var redirects = 0
        while (true) {
            val scheme = current.scheme?.lowercase()
                ?: throw IOException("URL sem esquema.")
            if (scheme != "http" && scheme != "https") {
                throw IOException("Esquema não suportado: '$scheme'.")
            }
            val host = current.host ?: throw IOException("URL sem host.")
            val port = if (current.port > 0) current.port else if (scheme == "https") 443 else 80
            val socket = openSocket(scheme, host, port, localAddress, onSocketCreated)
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
                val statusLine = readHttpLine(input) ?: throw IOException("Resposta vazia do servidor.")
                val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                    ?: throw IOException("Status HTTP inválido: $statusLine")
                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readHttpLine(input) ?: break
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
                        val resolved = current.resolve(location)
                        val resolvedScheme = resolved.scheme?.lowercase()
                        if (resolvedScheme != "http" && resolvedScheme != "https") {
                            throw IOException("Redirecionamento para esquema não suportado: '$resolvedScheme'.")
                        }
                        // Policy: HTTPS → HTTP downgrades are preserved (allowed) as the app already did.
                        current = resolved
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
        onSocketCreated: (Socket) -> Unit,
    ): Socket {
        val address = InetSocketAddress(host, port)
        if (scheme != "https") {
            val socket = Socket()
            onSocketCreated(socket)
            if (localAddress != null) socket.bind(InetSocketAddress(localAddress, 0))
            socket.connect(address, CONNECT_TIMEOUT_MS)
            socket.soTimeout = SOCKET_TIMEOUT_MS
            return socket
        }
        val raw = Socket()
        onSocketCreated(raw)
        if (localAddress != null) raw.bind(InetSocketAddress(localAddress, 0))
        raw.connect(address, CONNECT_TIMEOUT_MS)
        raw.soTimeout = SOCKET_TIMEOUT_MS
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
            .createSocket(raw, host, port, true) as SSLSocket
        onSocketCreated(ssl)
        ssl.soTimeout = SOCKET_TIMEOUT_MS
        val parameters = ssl.sslParameters
        parameters.endpointIdentificationAlgorithm = "HTTPS"
        ssl.sslParameters = parameters
        ssl.startHandshake()
        return ssl
    }
}

private fun parseContentRange(value: String?): RawHttpClient.ContentRange? {
    if (value == null) return null
    val trimmed = value.trim()
    if (!trimmed.lowercase().startsWith("bytes")) return null
    val spec = trimmed.substringAfter(' ').trim()
    val rangePart = spec.substringBefore('/')
    val totalPart = spec.substringAfter('/', "")
    val start = rangePart.substringBefore('-').trim().toLongOrNull() ?: return null
    val end = rangePart.substringAfter('-').trim().toLongOrNull() ?: return null
    val total = totalPart.trim().takeIf { it.isNotEmpty() && it != "*" }?.toLongOrNull()
    return RawHttpClient.ContentRange(start, end, total)
}
