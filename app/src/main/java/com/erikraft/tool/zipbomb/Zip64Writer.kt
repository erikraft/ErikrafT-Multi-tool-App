package com.erikraft.tool.zipbomb

import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.util.concurrent.CancellationException
import java.util.zip.CRC32

/**
 * Minimal ZIP64 writer for STORED entries.
 *
 * `java.util.zip.ZipOutputStream` refuses entries larger than 4 GiB ("ZIP64 not supported"), which
 * is exactly the size range a nested bomb needs once the layers grow. This writer emits the ZIP64
 * extra fields, 8-byte data descriptors and the ZIP64 end-of-central-directory records, so the
 * resulting archive is a standard ZIP that any compliant extractor can open.
 */
internal object Zip64Writer {
    private const val LOCAL_HEADER = 0x04034b50
    private const val CENTRAL_HEADER = 0x02014b50
    private const val DATA_DESCRIPTOR = 0x08074b50
    private const val ZIP64_EOCD = 0x06064b50
    private const val ZIP64_LOCATOR = 0x07064b50
    private const val EOCD = 0x06054b50

    private const val VERSION_ZIP64 = 45
    private const val FLAG_DATA_DESCRIPTOR = 0x0008
    private const val METHOD_STORED = 0
    private const val MAX_UINT32 = 0xFFFFFFFFL

    /**
     * Writes [copies] STORED entries, all backed by the same [source] file, to [stream].
     *
     * The CRC-32 is computed only once: every copy holds identical bytes, so the same value is
     * reused in each entry's data descriptor and central-directory record.
     */
    fun writeStoredCopies(
        stream: OutputStream,
        source: File,
        copies: Int,
        nameFor: (Int) -> String,
        ensureActive: () -> Unit = {},
    ) {
        require(copies > 0) { "At least one entry is required." }
        val out = LittleEndianOutput(BufferedOutputStream(stream, 1 shl 16))
        val size = source.length()
        var offset = 0L
        var crc = -1L
        val records = ArrayList<EntryRecord>(copies)
        val buffer = ByteArray(1 shl 16)

        for (index in 0 until copies) {
            ensureActive()
            val nameBytes = nameFor(index).toByteArray(Charsets.UTF_8)
            val localOffset = offset

            out.writeInt(LOCAL_HEADER)
            out.writeShort(VERSION_ZIP64)
            out.writeShort(FLAG_DATA_DESCRIPTOR)
            out.writeShort(METHOD_STORED)
            out.writeShort(0) // last-mod time
            out.writeShort(0) // last-mod date
            out.writeInt(0) // CRC placeholder
            out.writeInt(MAX_UINT32.toInt())
            out.writeInt(MAX_UINT32.toInt())
            out.writeShort(nameBytes.size)
            out.writeShort(20) // ZIP64 extra: header + two 8-byte sizes
            out.write(nameBytes)
            out.writeShort(0x0001)
            out.writeShort(16)
            out.writeLong(0) // size unknown while streaming
            out.writeLong(0)
            offset += 30L + nameBytes.size + 20L

            val crc32 = CRC32()
            source.inputStream().use { input ->
                while (true) {
                    ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (crc < 0) crc32.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                    offset += read
                }
            }
            if (crc < 0) crc = crc32.value

            out.writeInt(DATA_DESCRIPTOR)
            out.writeInt(crc.toInt())
            out.writeLong(size)
            out.writeLong(size)
            offset += 24L

            records += EntryRecord(nameBytes, crc, size, localOffset)
        }

        val centralOffset = offset
        for (record in records) {
            out.writeInt(CENTRAL_HEADER)
            out.writeShort(VERSION_ZIP64) // version made by
            out.writeShort(VERSION_ZIP64) // version needed
            out.writeShort(FLAG_DATA_DESCRIPTOR)
            out.writeShort(METHOD_STORED)
            out.writeShort(0)
            out.writeShort(0)
            out.writeInt(record.crc.toInt())
            out.writeInt(MAX_UINT32.toInt())
            out.writeInt(MAX_UINT32.toInt())
            out.writeShort(record.name.size)
            out.writeShort(28) // uncompressed, compressed and local offset
            out.writeShort(0) // comment length
            out.writeShort(0) // disk number
            out.writeShort(0) // internal attributes
            out.writeInt(0) // external attributes
            out.writeInt(MAX_UINT32.toInt())
            out.write(record.name)
            out.writeShort(0x0001)
            out.writeShort(24)
            out.writeLong(record.size)
            out.writeLong(record.size)
            out.writeLong(record.offset)
            offset += 46L + record.name.size + 28L
        }
        val centralSize = offset - centralOffset

        val zip64EocdOffset = offset
        out.writeInt(ZIP64_EOCD)
        out.writeLong(44) // size of the remaining ZIP64 EOCD record
        out.writeShort(VERSION_ZIP64)
        out.writeShort(VERSION_ZIP64)
        out.writeInt(0) // this disk
        out.writeInt(0) // disk with central directory
        out.writeLong(copies.toLong())
        out.writeLong(copies.toLong())
        out.writeLong(centralSize)
        out.writeLong(centralOffset)
        offset += 56L

        out.writeInt(ZIP64_LOCATOR)
        out.writeInt(0)
        out.writeLong(zip64EocdOffset)
        out.writeInt(1)
        offset += 20L

        out.writeInt(EOCD)
        out.writeShort(0)
        out.writeShort(0)
        out.writeShort(0xFFFF)
        out.writeShort(0xFFFF)
        out.writeInt(MAX_UINT32.toInt())
        out.writeInt(MAX_UINT32.toInt())
        out.writeShort(0)
        out.flush()
    }

    private data class EntryRecord(
        val name: ByteArray,
        val crc: Long,
        val size: Long,
        val offset: Long,
    )

    private class LittleEndianOutput(private val out: OutputStream) {
        fun writeShort(value: Int) {
            out.write(value and 0xFF)
            out.write((value ushr 8) and 0xFF)
        }

        fun writeInt(value: Int) {
            writeShort(value and 0xFFFF)
            writeShort((value ushr 16) and 0xFFFF)
        }

        fun writeLong(value: Long) {
            writeInt(value.toInt())
            writeInt((value ushr 32).toInt())
        }

        fun write(bytes: ByteArray, offset: Int, length: Int) = out.write(bytes, offset, length)

        fun write(bytes: ByteArray) = out.write(bytes)

        fun flush() = out.flush()
    }
}
