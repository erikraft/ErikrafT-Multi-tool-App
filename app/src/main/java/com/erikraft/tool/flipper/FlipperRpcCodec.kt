package com.erikraft.tool.flipper

import java.io.ByteArrayOutputStream

/**
 * Minimal protobuf wire codec for the Flipper Zero RPC schema.
 *
 * The app does not generate Java classes from `flipperzero-protobuf`; it only needs a handful of
 * messages, so the field numbers from the public schema are encoded here directly. Keeping the
 * codec dependency-free also makes it testable on the JVM without Android or protobuf runtime.
 */
internal object Proto {
    const val WIRE_VARINT = 0
    const val WIRE_FIXED64 = 1
    const val WIRE_LENGTH = 2
    const val WIRE_FIXED32 = 5

    sealed interface Value {
        data class Varint(val value: Long) : Value
        data class Bytes(val value: ByteArray) : Value
        data class Fixed32(val value: Int) : Value
        data class Fixed64(val value: Long) : Value
    }

    data class Field(val number: Int, val value: Value)

    fun varint(value: Long): ByteArray {
        var remaining = value
        val out = ByteArrayOutputStream(10)
        while (true) {
            if (remaining and 0x7FL.inv() == 0L) {
                out.write((remaining and 0x7F).toInt())
                break
            }
            out.write(((remaining and 0x7F) or 0x80).toInt())
            remaining = remaining ushr 7
        }
        return out.toByteArray()
    }

    private fun tag(number: Int, wireType: Int): ByteArray {
        require(number > 0) { "Field number must be positive." }
        return varint(((number shl 3) or wireType).toLong())
    }

    fun varintField(number: Int, value: Long): ByteArray = tag(number, WIRE_VARINT) + varint(value)

    fun boolField(number: Int, value: Boolean): ByteArray =
        varintField(number, if (value) 1L else 0L)

    fun bytesField(number: Int, value: ByteArray): ByteArray =
        tag(number, WIRE_LENGTH) + varint(value.size.toLong()) + value

    fun stringField(number: Int, value: String): ByteArray =
        bytesField(number, value.toByteArray(Charsets.UTF_8))

    fun messageField(number: Int, message: ByteArray): ByteArray = bytesField(number, message)

    fun decode(data: ByteArray): List<Field>? {
        val fields = ArrayList<Field>()
        var index = 0
        while (index < data.size) {
            val tagResult = readVarint(data, index) ?: return null
            index = tagResult.second
            val tag = tagResult.first
            val number = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            if (number <= 0) return null
            when (wireType) {
                WIRE_VARINT -> {
                    val result = readVarint(data, index) ?: return null
                    index = result.second
                    fields += Field(number, Value.Varint(result.first))
                }
                WIRE_LENGTH -> {
                    val lengthResult = readVarint(data, index) ?: return null
                    index = lengthResult.second
                    val length = lengthResult.first
                    if (length < 0 || length > data.size - index) return null
                    val end = index + length.toInt()
                    fields += Field(number, Value.Bytes(data.copyOfRange(index, end)))
                    index = end
                }
                WIRE_FIXED32 -> {
                    if (data.size - index < 4) return null
                    var value = 0
                    for (shift in 0 until 4) {
                        value = value or ((data[index + shift].toInt() and 0xFF) shl (8 * shift))
                    }
                    fields += Field(number, Value.Fixed32(value))
                    index += 4
                }
                WIRE_FIXED64 -> {
                    if (data.size - index < 8) return null
                    var value = 0L
                    for (shift in 0 until 8) {
                        value = value or
                            ((data[index + shift].toLong() and 0xFF) shl (8 * shift))
                    }
                    fields += Field(number, Value.Fixed64(value))
                    index += 8
                }
                else -> return null
            }
        }
        return fields
    }

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var index = start
        while (index < data.size && shift < 64) {
            val byte = data[index].toInt() and 0xFF
            result = result or ((byte and 0x7F).toLong() shl shift)
            index += 1
            if (byte and 0x80 == 0) return result to index
            shift += 7
        }
        return null
    }
}

/**
 * Request builders and response readers for the subset of Flipper RPC used by this app.
 * Field numbers follow `flipperzero-protobuf` (`flipper.proto`, `storage.proto`,
 * `system.proto`, `gui.proto`, `application.proto`, `gpio.proto`).
 */
object FlipperRpcCodec {
    data class RpcFrame(
        val commandId: Int,
        val status: Int,
        val hasNext: Boolean,
        val contentField: Int,
        val content: ByteArray,
    )

    data class StorageFile(
        val name: String,
        val directory: Boolean,
        val size: Long,
        val data: ByteArray?,
        val md5: String?,
    )

    data class ScreenFrame(val data: ByteArray, val orientation: Int)

    data class CaptureEvent(val frequencyHz: Long, val modulation: Int, val timingsUs: IntArray)

    // Main.content field numbers.
    const val CONTENT_EMPTY = 4
    const val CONTENT_STOP_SESSION = 19
    const val CONTENT_PING_REQUEST = 5
    const val CONTENT_PING_RESPONSE = 6
    const val CONTENT_STORAGE_LIST_REQUEST = 7
    const val CONTENT_STORAGE_LIST_RESPONSE = 8
    const val CONTENT_STORAGE_READ_REQUEST = 9
    const val CONTENT_STORAGE_READ_RESPONSE = 10
    const val CONTENT_STORAGE_WRITE_REQUEST = 11
    const val CONTENT_STORAGE_DELETE_REQUEST = 12
    const val CONTENT_STORAGE_MKDIR_REQUEST = 13
    const val CONTENT_APP_START_REQUEST = 16
    const val CONTENT_GUI_START_STREAM_REQUEST = 20
    const val CONTENT_GUI_STOP_STREAM_REQUEST = 21
    const val CONTENT_GUI_SCREEN_FRAME = 22
    const val CONTENT_GUI_INPUT_REQUEST = 23
    const val CONTENT_DEVICE_INFO_REQUEST = 32
    const val CONTENT_DEVICE_INFO_RESPONSE = 33
    const val CONTENT_APP_EXIT_REQUEST = 47
    const val CONTENT_APP_LOAD_FILE_REQUEST = 48
    const val CONTENT_GPIO_SET_MODE = 51
    const val CONTENT_GPIO_READ = 55
    const val CONTENT_GPIO_READ_RESPONSE = 56
    const val CONTENT_GPIO_WRITE = 57

    const val STATUS_OK = 0

    /** Wraps a serialized Main message in the varint-length prefix used on the serial link. */
    fun frame(mainMessage: ByteArray): ByteArray =
        Proto.varint(mainMessage.size.toLong()) + mainMessage

    fun encode(commandId: Int, contentField: Int, content: ByteArray): ByteArray =
        frame(
            Proto.varintField(1, commandId.toLong()) +
                Proto.messageField(contentField, content),
        )

    fun ping(commandId: Int, data: ByteArray): ByteArray =
        encode(commandId, CONTENT_PING_REQUEST, Proto.bytesField(1, data))

    fun deviceInfo(commandId: Int): ByteArray =
        encode(commandId, CONTENT_DEVICE_INFO_REQUEST, ByteArray(0))

    fun storageList(commandId: Int, path: String, includeMd5: Boolean = false): ByteArray =
        encode(
            commandId,
            CONTENT_STORAGE_LIST_REQUEST,
            Proto.stringField(1, path) + Proto.boolField(2, includeMd5),
        )

    fun storageRead(commandId: Int, path: String): ByteArray =
        encode(commandId, CONTENT_STORAGE_READ_REQUEST, Proto.stringField(1, path))

    fun storageWrite(commandId: Int, path: String, data: ByteArray): ByteArray {
        val file = Proto.bytesField(4, data)
        return encode(
            commandId,
            CONTENT_STORAGE_WRITE_REQUEST,
            Proto.stringField(1, path) + Proto.messageField(2, file),
        )
    }

    fun storageDelete(commandId: Int, path: String): ByteArray =
        encode(
            commandId,
            CONTENT_STORAGE_DELETE_REQUEST,
            Proto.stringField(1, path) + Proto.boolField(2, true),
        )

    fun storageMkdir(commandId: Int, path: String): ByteArray =
        encode(commandId, CONTENT_STORAGE_MKDIR_REQUEST, Proto.stringField(1, path))

    fun appStart(commandId: Int, name: String, args: String): ByteArray =
        encode(
            commandId,
            CONTENT_APP_START_REQUEST,
            Proto.stringField(1, name) + Proto.stringField(2, args),
        )

    fun appLoadFile(commandId: Int, path: String): ByteArray =
        encode(commandId, CONTENT_APP_LOAD_FILE_REQUEST, Proto.stringField(1, path))

    fun appExit(commandId: Int): ByteArray =
        encode(commandId, CONTENT_APP_EXIT_REQUEST, ByteArray(0))

    fun startScreenStream(commandId: Int): ByteArray =
        encode(commandId, CONTENT_GUI_START_STREAM_REQUEST, ByteArray(0))

    fun stopScreenStream(commandId: Int): ByteArray =
        encode(commandId, CONTENT_GUI_STOP_STREAM_REQUEST, ByteArray(0))

    fun sendInput(commandId: Int, key: Int, type: Int): ByteArray =
        encode(
            commandId,
            CONTENT_GUI_INPUT_REQUEST,
            Proto.varintField(1, key.toLong()) + Proto.varintField(2, type.toLong()),
        )

    fun gpioSetMode(commandId: Int, pin: Int, mode: Int): ByteArray =
        encode(
            commandId,
            CONTENT_GPIO_SET_MODE,
            Proto.varintField(1, pin.toLong()) + Proto.varintField(2, mode.toLong()),
        )

    fun gpioRead(commandId: Int, pin: Int): ByteArray =
        encode(commandId, CONTENT_GPIO_READ, Proto.varintField(1, pin.toLong()))

    fun gpioWrite(commandId: Int, pin: Int, value: Boolean): ByteArray =
        encode(
            commandId,
            CONTENT_GPIO_WRITE,
            Proto.varintField(1, pin.toLong()) +
                Proto.varintField(2, if (value) 1L else 0L),
        )

    fun decodeMain(message: ByteArray): RpcFrame? {
        val fields = Proto.decode(message) ?: return null
        val commandField = fields.lastOrNull { it.number == 1 }
        val commandId = if (commandField == null) {
            // Screen frames and other unsolicited messages omit command_id; treat them as 0.
            0
        } else {
            val value = commandField.value as? Proto.Value.Varint ?: return null
            value.value.toInt()
        }
        val status = fields.lastOrNull { it.number == 2 }
            ?.let { (it.value as? Proto.Value.Varint)?.value?.toInt() }
            ?: STATUS_OK
        val hasNext = fields.lastOrNull { it.number == 3 }
            ?.let { (it.value as? Proto.Value.Varint)?.value == 1L }
            ?: false
        val content = fields.lastOrNull {
            it.number >= 4 && it.value is Proto.Value.Bytes
        } ?: return null
        return RpcFrame(
            commandId = commandId,
            status = status,
            hasNext = hasNext,
            contentField = content.number,
            content = (content.value as Proto.Value.Bytes).value,
        )
    }

    fun decodePing(frame: RpcFrame): ByteArray? =
        Proto.decode(frame.content)
            ?.lastOrNull { it.number == 1 }
            ?.let { (it.value as? Proto.Value.Bytes)?.value }

    /** Device info is a stream of key/value responses terminated by `has_next = false`. */
    fun decodeDeviceInfo(frame: RpcFrame): Pair<String, String>? {
        val fields = Proto.decode(frame.content) ?: return null
        val key = fields.firstOrNull { it.number == 1 }
            ?.let { (it.value as? Proto.Value.Bytes)?.value?.toString(Charsets.UTF_8) }
            ?: return null
        val value = fields.firstOrNull { it.number == 2 }
            ?.let { (it.value as? Proto.Value.Bytes)?.value?.toString(Charsets.UTF_8) }
            .orEmpty()
        return key to value
    }

    fun decodeStorageList(frame: RpcFrame): List<StorageFile> {
        val fields = Proto.decode(frame.content) ?: return emptyList()
        return fields.filter { it.number == 1 }
            .mapNotNull { field ->
                val fileFields = Proto.decode((field.value as? Proto.Value.Bytes)?.value ?: return@mapNotNull null)
                    ?: return@mapNotNull null
                val name = fileFields.firstOrNull { it.number == 2 }
                    ?.let { (it.value as? Proto.Value.Bytes)?.value?.toString(Charsets.UTF_8) }
                    ?: return@mapNotNull null
                val type = (fileFields.firstOrNull { it.number == 1 }
                    ?.value as? Proto.Value.Varint)?.value ?: 0L
                val size = (fileFields.firstOrNull { it.number == 3 }
                    ?.value as? Proto.Value.Varint)?.value ?: 0L
                val data = (fileFields.firstOrNull { it.number == 4 }
                    ?.value as? Proto.Value.Bytes)?.value
                val md5 = fileFields.firstOrNull { it.number == 5 }
                    ?.let { (it.value as? Proto.Value.Bytes)?.value?.toString(Charsets.UTF_8) }
                StorageFile(name, type == 1L, size, data, md5)
            }
    }

    fun decodeReadFile(frame: RpcFrame): StorageFile? {
        val fields = Proto.decode(frame.content) ?: return null
        val fileBytes = fields.firstOrNull { it.number == 1 }
            ?.let { (it.value as? Proto.Value.Bytes)?.value }
            ?: return null
        val fileFields = Proto.decode(fileBytes) ?: return null
        val name = fileFields.firstOrNull { it.number == 2 }
            ?.let { (it.value as? Proto.Value.Bytes)?.value?.toString(Charsets.UTF_8) }
            .orEmpty()
        val data = (fileFields.firstOrNull { it.number == 4 }
            ?.value as? Proto.Value.Bytes)?.value ?: ByteArray(0)
        return StorageFile(name, false, data.size.toLong(), data, null)
    }

    fun decodeScreenFrame(frame: RpcFrame): ScreenFrame? {
        if (frame.contentField != CONTENT_GUI_SCREEN_FRAME) return null
        val fields = Proto.decode(frame.content) ?: return null
        val data = fields.firstOrNull { it.number == 1 }
            ?.let { (it.value as? Proto.Value.Bytes)?.value }
            ?: return null
        val orientation = (fields.firstOrNull { it.number == 2 }?.value
            as? Proto.Value.Varint)?.value?.toInt() ?: 0
        return ScreenFrame(data, orientation)
    }

    /**
     * Expands a Flipper framebuffer into ARGB pixels.
     *
     * The 128x64 display is stored as eight vertical pages of 128 bytes: the byte at
     * `(y / 8) * 128 + x` holds the bit for row `y`, at bit position `y % 8`, LSB first. This is
     * the layout the Flipper Zero uses in its GUI screen-frame RPC, not a row-major bitmap.
     */
    fun decodeScreenPixels(frame: ScreenFrame): IntArray? {
        val width = 128
        val height = 64
        if (frame.data.size < width * height / 8) return null
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val pageOffset = (y / 8) * width
            val bit = y % 8
            for (x in 0 until width) {
                val byte = frame.data[pageOffset + x].toInt() and 0xFF
                val on = (byte ushr bit) and 1
                pixels[y * width + x] = if (on != 0) 0xFFFFFFFF.toInt() else 0xFF101010.toInt()
            }
        }
        return pixels
    }

    fun decodeGpioValue(frame: RpcFrame): Int? {
        val fields = Proto.decode(frame.content) ?: return null
        // A valid response that omits field 2 means LOW; malformed content still fails.
        val field = fields.firstOrNull { it.number == 2 } ?: return 0
        val value = field.value as? Proto.Value.Varint ?: return null
        return value.value.toInt()
    }
}

/**
 * Incremental decoder for the varint-length-prefixed protobuf stream. Notifications may split a
 * message or carry several messages; incomplete suffixes stay buffered.
 */
class FlipperFramingDecoder(
    private val maxMessageBytes: Int = 64 * 1024,
) {
    private var buffer = ByteArray(0)

    fun append(chunk: ByteArray): List<ByteArray> {
        if (chunk.isEmpty()) return emptyList()
        buffer += chunk
        if (buffer.size > maxMessageBytes + 5) {
            buffer = ByteArray(0)
            return emptyList()
        }
        val messages = ArrayList<ByteArray>()
        var offset = 0
        while (offset < buffer.size) {
            val lengthResult = readVarint(buffer, offset) ?: break
            val length = lengthResult.first
            val payloadStart = lengthResult.second
            if (length < 0 || length > maxMessageBytes) {
                // Corrupt stream: drop one byte and try to resynchronise.
                offset += 1
                continue
            }
            if (payloadStart + length > buffer.size) break
            val end = payloadStart + length.toInt()
            messages += buffer.copyOfRange(payloadStart, end)
            offset = end
        }
        buffer = if (offset >= buffer.size) ByteArray(0) else buffer.copyOfRange(offset, buffer.size)
        return messages
    }

    fun reset() {
        buffer = ByteArray(0)
    }

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var index = start
        while (index < data.size && shift < 35) {
            val byte = data[index].toInt() and 0xFF
            result = result or ((byte and 0x7F).toLong() shl shift)
            index += 1
            if (byte and 0x80 == 0) return result to index
            shift += 7
        }
        return null
    }
}
