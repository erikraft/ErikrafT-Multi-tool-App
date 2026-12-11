package com.erikraft.tool.zipbomb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipFile

class Zip64WriterTest {

    @Test
    fun writesReadableZip64StoredCopies() {
        val directory = Files.createTempDirectory("zip64-writer").toFile()
        try {
            val source = File(directory, "inner.zip")
            val expected = ByteArray(4096) { (it % 251).toByte() }
            source.writeBytes(expected)
            val archive = File(directory, "outer.zip")

            FileOutputStream(archive).use { stream ->
                Zip64Writer.writeStoredCopies(
                    stream = stream,
                    source = source,
                    copies = 8,
                    nameFor = { index -> "nivel-1/copia-$index.zip" },
                )
            }

            ZipFile(archive).use { zip ->
                val entries = zip.entries().asSequence().toList()
                assertEquals(8, entries.size)
                entries.forEach { entry ->
                    assertTrue(entry.name.startsWith("nivel-1/copia-"))
                    zip.getInputStream(entry).use { input ->
                        assertArrayEquals(expected, input.readBytes())
                    }
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun writesValidArchiveForASingleEmptyEntry() {
        val directory = Files.createTempDirectory("zip64-empty").toFile()
        try {
            val source = File(directory, "empty.bin").apply { writeBytes(ByteArray(0)) }
            val archive = File(directory, "empty.zip")

            FileOutputStream(archive).use { stream ->
                Zip64Writer.writeStoredCopies(stream, source, copies = 1, nameFor = { "vazio.bin" })
            }

            ZipFile(archive).use { zip ->
                val entry = zip.entries().nextElement()
                assertEquals("vazio.bin", entry.name)
                assertEquals(0L, entry.size)
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
