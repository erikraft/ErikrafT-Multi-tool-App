package com.erikraft.tool.flipper

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.UUID

/**
 * High-level Flipper RPC client built on [FlipperBleBridge].
 *
 * It decodes the varint-framed protobuf stream, correlates responses by `command_id`, follows
 * `has_next` for paginated replies (device info, directory listings) and exposes the screen
 * stream separately. The transport still moves raw bytes, so the same client also works with a
 * USB serial bridge if a [FlipperBleBridge] replacement is provided later.
 */
@SuppressLint("MissingPermission")
class FlipperRpcClient(
    context: android.content.Context,
    private val listener: Listener,
) : AutoCloseable {
    interface Listener {
        fun onDevice(device: BluetoothDevice, name: String?, address: String, rssi: Int)
        fun onScanning(scanning: Boolean)
        fun onState(state: String)
        fun onScreenFrame(frame: FlipperRpcCodec.ScreenFrame)
        fun onLog(line: String)
        fun onError(message: String)
    }

    private class Pending(
        val deferred: CompletableDeferred<List<FlipperRpcCodec.RpcFrame>>,
        val collectAll: Boolean,
        val items: MutableList<FlipperRpcCodec.RpcFrame> = mutableListOf(),
    )

    private val decoder = FlipperFramingDecoder()
    private val rawTextDecoder = Utf8StreamDecoder()
    private val modeLock = Any()
    @Volatile
    private var receiveMode = ReceiveMode.RPC
    private val pendingLock = Any()
    private val pending = HashMap<Int, Pending>()
    private var nextCommandId = 1

    private val transport = FlipperBleBridge(context, object : FlipperBleBridge.Listener {
        override fun onDevice(device: BluetoothDevice, name: String?, address: String, rssi: Int) {
            listener.onDevice(device, name, address, rssi)
        }

        override fun onScanning(scanning: Boolean) {
            listener.onScanning(scanning)
        }

        override fun onState(state: String) {
            listener.onState(state)
        }

        override fun onData(bytes: ByteArray) {
            handleIncoming(bytes)
        }

        override fun onError(message: String) {
            // Fail every in-flight request so the UI does not wait for a dead session.
            val failed = synchronized(pendingLock) {
                pending.values.toList().also { pending.clear() }
            }
            failed.forEach {
                it.deferred.completeExceptionally(IOException(message))
            }
            listener.onError(message)
        }
    })

    fun startScan(): Boolean = transport.startScan()

    fun stopScan() = transport.stopScan()

    fun connect(device: BluetoothDevice, writeUuid: UUID? = null, notifyUuid: UUID? = null): Boolean {
        decoder.reset()
        synchronized(modeLock) {
            rawTextDecoder.reset()
            receiveMode = ReceiveMode.RPC
        }
        return transport.connect(device, writeUuid, notifyUuid)
    }

    fun disconnect() {
        decoder.reset()
        synchronized(modeLock) {
            rawTextDecoder.reset()
            receiveMode = ReceiveMode.RPC
        }
        transport.close()
    }

    /**
     * Switches the receive path to raw text before sending [payload]. Some Flipper serial commands
     * answer with plain UTF-8 instead of protobuf frames, so those bytes are decoded incrementally
     * and logged as `RX` rather than being fed to the framing decoder.
     */
    fun sendRaw(payload: ByteArray): Result<Unit> {
        synchronized(modeLock) {
            receiveMode = ReceiveMode.RAW_TEXT
            rawTextDecoder.reset()
        }
        decoder.reset()
        return transport.send(payload)
    }

    private fun enterRpcMode() {
        synchronized(modeLock) {
            if (receiveMode != ReceiveMode.RPC) {
                receiveMode = ReceiveMode.RPC
                rawTextDecoder.reset()
                // Raw mode never fed the framing decoder, and sendRaw() already cleared it.
                decoder.reset()
            }
        }
    }

    private fun handleIncoming(bytes: ByteArray) {
        if (receiveMode == ReceiveMode.RAW_TEXT) {
            val text = synchronized(modeLock) {
                if (receiveMode != ReceiveMode.RAW_TEXT) return
                rawTextDecoder.decode(bytes)
            }.replace("\u0000", "").trim()
            if (text.isNotEmpty()) listener.onLog("RX: $text")
            return
        }
        for (message in decoder.append(bytes)) {
            val frame = FlipperRpcCodec.decodeMain(message) ?: continue
            if (frame.contentField == FlipperRpcCodec.CONTENT_GUI_SCREEN_FRAME) {
                FlipperRpcCodec.decodeScreenFrame(frame)?.let(listener::onScreenFrame)
                continue
            }
            val request = synchronized(pendingLock) { pending[frame.commandId] }
            if (request == null) {
                listener.onLog(
                    "RPC ${frame.contentField} cmd=${frame.commandId} status=${frame.status}",
                )
                continue
            }
            request.items += frame
            // A single reply, or the last page of a streamed reply.
            if (!request.collectAll || !frame.hasNext) {
                synchronized(pendingLock) { pending.remove(frame.commandId) }
                request.deferred.complete(request.items.toList())
            }
        }
    }

    private suspend fun request(
        collectAll: Boolean,
        timeoutMs: Long = RPC_TIMEOUT_MS,
        builder: (Int) -> ByteArray,
    ): Result<List<FlipperRpcCodec.RpcFrame>> {
        enterRpcMode()
        val commandId = synchronized(pendingLock) {
            val id = nextCommandId
            nextCommandId = if (nextCommandId == Int.MAX_VALUE) 1 else nextCommandId + 1
            id
        }
        val deferred = CompletableDeferred<List<FlipperRpcCodec.RpcFrame>>()
        synchronized(pendingLock) {
            pending[commandId] = Pending(deferred, collectAll)
        }
        val sent = transport.send(builder(commandId))
        if (sent.isFailure) {
            synchronized(pendingLock) { pending.remove(commandId) }
            return Result.failure(
                sent.exceptionOrNull() ?: IOException("RPC write was not accepted."),
            )
        }
        return try {
            val frames = withTimeout(timeoutMs) { deferred.await() }
            val error = frames.firstOrNull { it.status != FlipperRpcCodec.STATUS_OK }
            if (error != null) {
                Result.failure(IOException("Flipper RPC status ${error.status}"))
            } else {
                Result.success(frames)
            }
        } catch (error: TimeoutCancellationException) {
            // Only this request's own timeout maps to a failure; an outer cancellation must stay
            // a cancellation so callers can stop cleanly.
            currentCoroutineContext().ensureActive()
            Result.failure(IOException("Flipper RPC timed out."))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            synchronized(pendingLock) { pending.remove(commandId) }
        }
    }

    suspend fun ping(data: ByteArray = byteArrayOf(1, 2, 3, 4)): Result<ByteArray> =
        request(collectAll = false) { FlipperRpcCodec.ping(it, data) }
            .mapCatching { frames ->
                frames.firstOrNull()?.let(FlipperRpcCodec::decodePing)
                    ?: error("Ping response was empty.")
            }

    suspend fun deviceInfo(): Result<Map<String, String>> =
        request(collectAll = true, timeoutMs = RPC_SLOW_TIMEOUT_MS) {
            FlipperRpcCodec.deviceInfo(it)
        }.mapCatching { frames ->
            frames.mapNotNull(FlipperRpcCodec::decodeDeviceInfo).toMap()
        }

    suspend fun list(path: String, includeMd5: Boolean = false): Result<List<FlipperRpcCodec.StorageFile>> =
        request(collectAll = true) {
            FlipperRpcCodec.storageList(it, path, includeMd5)
        }.mapCatching { frames ->
            frames.flatMap(FlipperRpcCodec::decodeStorageList)
        }

    suspend fun readFile(path: String): Result<ByteArray> =
        request(collectAll = true, timeoutMs = RPC_SLOW_TIMEOUT_MS) {
            FlipperRpcCodec.storageRead(it, path)
        }.mapCatching { frames ->
            val pages = frames.mapNotNull(FlipperRpcCodec::decodeReadFile)
            if (pages.isEmpty()) error("The Flipper returned no file data.")
            // StorageReadResponse is paginated by has_next; pages arrive in order.
            pages.fold(ByteArray(0)) { data, page -> data + (page.data ?: ByteArray(0)) }
        }

    suspend fun writeFile(path: String, data: ByteArray): Result<Unit> =
        request(collectAll = false, timeoutMs = RPC_SLOW_TIMEOUT_MS) {
            FlipperRpcCodec.storageWrite(it, path, data)
        }.map { Unit }

    suspend fun deleteFile(path: String): Result<Unit> =
        request(collectAll = false) { FlipperRpcCodec.storageDelete(it, path) }
            .map { Unit }

    suspend fun mkdir(path: String): Result<Unit> =
        request(collectAll = false) { FlipperRpcCodec.storageMkdir(it, path) }
            .map { Unit }

    suspend fun startApp(name: String, args: String = ""): Result<Unit> =
        request(collectAll = false) { FlipperRpcCodec.appStart(it, name, args) }
            .map { Unit }

    suspend fun loadFile(path: String): Result<Unit> =
        request(collectAll = false) { FlipperRpcCodec.appLoadFile(it, path) }
            .map { Unit }

    suspend fun startScreenStream(): Result<Unit> =
        request(collectAll = false) { FlipperRpcCodec.startScreenStream(it) }
            .map { Unit }

    fun stopScreenStream(): Result<Unit> = sendNoWait { FlipperRpcCodec.stopScreenStream(it) }

    fun sendInput(key: Int, type: Int): Result<Unit> =
        sendNoWait { FlipperRpcCodec.sendInput(it, key, type) }

    suspend fun gpioRead(pin: Int): Result<Int> =
        request(collectAll = false) { FlipperRpcCodec.gpioRead(it, pin) }
            .mapCatching { frames ->
                frames.firstNotNullOfOrNull(FlipperRpcCodec::decodeGpioValue)
                    ?: error("GPIO response was empty.")
            }

    suspend fun gpioWrite(pin: Int, value: Boolean): Result<Unit> =
        request(collectAll = false) { FlipperRpcCodec.gpioWrite(it, pin, value) }
            .map { Unit }

    private fun sendNoWait(builder: (Int) -> ByteArray): Result<Unit> {
        enterRpcMode()
        val commandId = synchronized(pendingLock) {
            val id = nextCommandId
            nextCommandId = if (nextCommandId == Int.MAX_VALUE) 1 else nextCommandId + 1
            id
        }
        return transport.send(builder(commandId))
    }

    override fun close() {
        disconnect()
    }

    companion object {
        const val RPC_TIMEOUT_MS = 4_000L
        const val RPC_SLOW_TIMEOUT_MS = 10_000L
    }

    private enum class ReceiveMode { RPC, RAW_TEXT }
}
