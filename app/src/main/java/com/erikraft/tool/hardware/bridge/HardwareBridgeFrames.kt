package com.erikraft.tool.hardware.bridge

/**
 * EPH1 is the framed protocol used between the app and a companion bridge board
 * (ESP32/RPi) that owns the radios the phone lacks: CC1101 Sub-GHz, 1-Wire/iButton and an
 * optional SDR. It is deliberately small so a microcontroller can parse it with no allocator:
 *
 * ```
 * offset 0..3   magic "EPH1"
 * offset 4      version (1)
 * offset 5      sequence (0..255)
 * offset 6      command
 * offset 7..8   payload length, little-endian
 * offset 9..N-1 payload, N = 9 + payload length
 * offset N..N+1 CRC-16/CCITT-FALSE over bytes 0..N-1, little-endian
 * ```
 *
 * Decoding fails closed: bad magic, version, length, truncated frames or a CRC mismatch all
 * return null instead of a partially trusted command.
 */
object HardwareBridgeFrames {
    const val VERSION = 1
    const val HEADER_SIZE = 9
    const val MAX_PAYLOAD = 1024

    /** Modulation values used in the CC1101 payloads. */
    const val MODULATION_OOK = 0
    const val MODULATION_2FSK = 1
    const val MODULATION_GFSK = 2
    const val MODULATION_MSK = 3

    enum class Command(val code: Int) {
        PING(0x01),
        DEVICE_INFO(0x02),
        CC1101_RX_START(0x10),
        CC1101_RX_STOP(0x11),
        CC1101_TX(0x12),
        CC1101_RX_EVENT(0x13),
        ONEWIRE_READ(0x20),
        ONEWIRE_EMULATE(0x21),
        SDR_TUNE(0x30),
    }

    data class Frame(val sequence: Int, val command: Command, val payload: ByteArray)

    /** Raw OOK timings captured by the CC1101 companion. Durations are microseconds. */
    data class RawCapture(
        val frequencyHz: Long,
        val modulation: Int,
        val timingsUs: IntArray,
    )

    fun encode(sequence: Int, command: Command, payload: ByteArray = ByteArray(0)): ByteArray {
        require(sequence in 0..0xFF) { "Sequence must fit in one byte." }
        require(payload.size <= MAX_PAYLOAD) { "Payload exceeds $MAX_PAYLOAD bytes." }

        val header = ByteArray(HEADER_SIZE)
        header[0] = 'E'.code.toByte()
        header[1] = 'P'.code.toByte()
        header[2] = 'H'.code.toByte()
        header[3] = '1'.code.toByte()
        header[4] = VERSION.toByte()
        header[5] = sequence.toByte()
        header[6] = command.code.toByte()
        header[7] = (payload.size and 0xFF).toByte()
        header[8] = ((payload.size ushr 8) and 0xFF).toByte()

        val body = header + payload
        val crc = crc16(body)
        return body + byteArrayOf((crc and 0xFF).toByte(), ((crc ushr 8) and 0xFF).toByte())
    }

    fun decode(bytes: ByteArray): Frame? {
        if (bytes.size < HEADER_SIZE + 2) return null
        if (bytes[0] != 'E'.code.toByte() || bytes[1] != 'P'.code.toByte() ||
            bytes[2] != 'H'.code.toByte() || bytes[3] != '1'.code.toByte()
        ) {
            return null
        }
        if ((bytes[4].toInt() and 0xFF) != VERSION) return null

        val length = (bytes[7].toInt() and 0xFF) or ((bytes[8].toInt() and 0xFF) shl 8)
        if (length > MAX_PAYLOAD) return null
        if (bytes.size != HEADER_SIZE + length + 2) return null

        val crcOffset = HEADER_SIZE + length
        val storedCrc = (bytes[crcOffset].toInt() and 0xFF) or
            ((bytes[crcOffset + 1].toInt() and 0xFF) shl 8)
        if (storedCrc != crc16(bytes, 0, crcOffset)) return null

        val command = Command.entries.firstOrNull { it.code == (bytes[6].toInt() and 0xFF) }
            ?: return null
        val payload = bytes.copyOfRange(HEADER_SIZE, HEADER_SIZE + length)
        return Frame(bytes[5].toInt() and 0xFF, command, payload)
    }

    /** CRC-16/CCITT-FALSE: polynomial 0x1021, init 0xFFFF, no reflection. */
    fun crc16(data: ByteArray, offset: Int = 0, length: Int = data.size): Int {
        require(offset >= 0 && length >= 0 && offset + length <= data.size) {
            "CRC range is outside the buffer."
        }
        var crc = 0xFFFF
        for (index in offset until offset + length) {
            crc = crc xor ((data[index].toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) else (crc shl 1)
                crc = crc and 0xFFFF
            }
        }
        return crc and 0xFFFF
    }

    /**
     * CC1101_RX_START payload: four-byte little-endian frequency in Hz followed by one
     * modulation byte (OOK/2FSK/GFSK; MSK needs packet mode and is rejected).
     */
    fun cc1101RxStartPayload(frequencyHz: Long, modulation: Int): ByteArray {
        require(isCc1101Frequency(frequencyHz)) { "Frequency outside the CC1101 bands." }
        require(modulation in 0..2) { "MSK is not supported in asynchronous serial mode." }
        val payload = ByteArray(5)
        writeLe32(payload, 0, frequencyHz)
        payload[4] = modulation.toByte()
        return payload
    }

    /**
     * CC1101_TX payload: frequency (LE32), modulation, repeat count, timing count (LE16), then
     * the raw durations as little-endian 16-bit microseconds. The eight-byte prefix matches the
     * firmware parser, which needs the explicit count because a duration may legitimately be 0.
     */
    fun cc1101TxPayload(
        frequencyHz: Long,
        modulation: Int,
        repeat: Int,
        timingsUs: IntArray,
    ): ByteArray {
        require(isCc1101Frequency(frequencyHz)) { "Frequency outside the CC1101 bands." }
        require(modulation in 0..2) { "MSK is not supported in asynchronous serial mode." }
        require(repeat in 1..10) { "Repeat count must be 1..10." }
        require(timingsUs.size <= MAX_TIMINGS) { "Too many timings for one frame." }
        val payload = ByteArray(8 + timingsUs.size * 2)
        writeLe32(payload, 0, frequencyHz)
        payload[4] = modulation.toByte()
        payload[5] = repeat.toByte()
        payload[6] = (timingsUs.size and 0xFF).toByte()
        payload[7] = ((timingsUs.size ushr 8) and 0xFF).toByte()
        timingsUs.forEachIndexed { index, duration ->
            val value = duration.coerceIn(1, 0xFFFF)
            payload[8 + index * 2] = (value and 0xFF).toByte()
            payload[9 + index * 2] = ((value ushr 8) and 0xFF).toByte()
        }
        return payload
    }

    /**
     * CC1101 bands: 300–348 MHz, 387–464 MHz and 779–928 MHz. The gaps between them are not
     * tunable and are rejected instead of silently producing an off-band carrier.
     */
    fun isCc1101Frequency(frequencyHz: Long): Boolean =
        frequencyHz in 300_000_000L..348_000_000L ||
            frequencyHz in 387_000_000L..464_000_000L ||
            frequencyHz in 779_000_000L..928_000_000L

    /** Decodes a CC1101_RX_EVENT into the shared raw-capture model. */
    fun parseRawCapture(payload: ByteArray): RawCapture? {
        if (payload.size < 7) return null
        val frequency = readLe32(payload, 0)
        val modulation = payload[4].toInt() and 0xFF
        val count = (payload[5].toInt() and 0xFF) or ((payload[6].toInt() and 0xFF) shl 8)
        if (count == 0 || payload.size < 7 + count * 2) return null
        val timings = IntArray(count) { index ->
            val offset = 7 + index * 2
            (payload[offset].toInt() and 0xFF) or ((payload[offset + 1].toInt() and 0xFF) shl 8)
        }
        return RawCapture(frequency, modulation, timings)
    }

    fun readLe32(bytes: ByteArray, offset: Int): Long {
        require(offset >= 0 && offset + 4 <= bytes.size) { "Not enough bytes for a 32-bit value." }
        var value = 0L
        for (index in 0 until 4) {
            value = value or ((bytes[offset + index].toLong() and 0xFF) shl (8 * index))
        }
        return value
    }

    private fun writeLe32(bytes: ByteArray, offset: Int, value: Long) {
        for (index in 0 until 4) {
            bytes[offset + index] = ((value ushr (8 * index)) and 0xFF).toByte()
        }
    }

    private const val MAX_TIMINGS = (MAX_PAYLOAD - 8) / 2
}

/**
 * Incremental EPH1 decoder for a byte stream. USB serial reads are arbitrary chunks, so the
 * decoder keeps a bounded buffer, extracts every complete frame by its header length, and
 * retains an incomplete suffix for the next read. Non-EPH1 text is not consumed here; the screen
 * only calls this while it is in framed-bridge mode.
 */
class HardwareBridgeStreamDecoder(
    private val maxBufferedBytes: Int = 8192,
) {
    private var buffer = ByteArray(0)

    fun append(chunk: ByteArray): List<HardwareBridgeFrames.Frame> {
        if (chunk.isEmpty()) return emptyList()
        val data = buffer + chunk
        if (data.size > maxBufferedBytes) {
            buffer = ByteArray(0)
            return emptyList()
        }
        val frames = ArrayList<HardwareBridgeFrames.Frame>()
        var offset = 0
        while (offset < data.size) {
            val magic = indexOfMagic(data, offset)
            if (magic < 0) {
                // Keep the last three bytes in case the magic is split across reads.
                offset = (data.size - 3).coerceAtLeast(offset)
                break
            }
            offset = magic
            if (data.size - offset < HardwareBridgeFrames.HEADER_SIZE + 2) break
            val length = (data[offset + 7].toInt() and 0xFF) or
                ((data[offset + 8].toInt() and 0xFF) shl 8)
            if (length > HardwareBridgeFrames.MAX_PAYLOAD) {
                offset += 1
                continue
            }
            val total = HardwareBridgeFrames.HEADER_SIZE + length + 2
            if (data.size - offset < total) break
            val candidate = data.copyOfRange(offset, offset + total)
            val frame = HardwareBridgeFrames.decode(candidate)
            if (frame != null) {
                frames += frame
                offset += total
            } else {
                // Failed validation: only the candidate's first byte is known to be wrong, so
                // advance by one to find embedded magic in the remaining bytes.
                offset += 1
            }
        }
        buffer = if (offset >= data.size) ByteArray(0) else data.copyOfRange(offset, data.size)
        return frames
    }

    fun reset() {
        buffer = ByteArray(0)
    }

    val hasPendingData: Boolean
        get() = buffer.isNotEmpty()

    private fun indexOfMagic(data: ByteArray, start: Int): Int {
        var index = start
        while (index + 3 < data.size) {
            if (data[index] == 'E'.code.toByte() &&
                data[index + 1] == 'P'.code.toByte() &&
                data[index + 2] == 'H'.code.toByte() &&
                data[index + 3] == '1'.code.toByte()
            ) {
                return index
            }
            index++
        }
        return -1
    }
}
