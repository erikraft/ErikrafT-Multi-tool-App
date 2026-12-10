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
 * offset 9..N   payload
 * offset N..N+1 CRC-16/CCITT-FALSE over magic..payload, little-endian
 * ```
 *
 * Decoding fails closed: bad magic, version, length, truncated frames or a CRC mismatch all
 * return null instead of a partially trusted command.
 */
object HardwareBridgeFrames {
    const val VERSION = 1
    const val HEADER_SIZE = 9
    const val MAX_PAYLOAD = 1024

    enum class Command(val code: Int) {
        PING(0x01),
        DEVICE_INFO(0x02),
        CC1101_RX_START(0x10),
        CC1101_RX_STOP(0x11),
        CC1101_TX(0x12),
        ONEWIRE_READ(0x20),
        ONEWIRE_EMULATE(0x21),
        SDR_TUNE(0x30),
    }

    data class Frame(val sequence: Int, val command: Command, val payload: ByteArray)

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
}