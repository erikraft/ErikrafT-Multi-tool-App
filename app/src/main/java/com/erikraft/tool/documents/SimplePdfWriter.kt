package com.erikraft.tool.documents

import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Dependency-free PDF 1.4 writer for plain text documents.
 *
 * It deliberately supports only static text with the built-in Helvetica font: no
 * JavaScript, no launch/open actions, no embedded files and no forms. The risk inspector
 * exists for untrusted files; this writer never produces them.
 */
object SimplePdfWriter {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 56
    private const val TITLE_SIZE = 18
    private const val BODY_SIZE = 11
    private const val LEADING = 15
    private const val BODY_CHARS = 92
    private const val TITLE_CHARS = 52

    private data class Line(val text: String, val title: Boolean)

    fun create(title: String, body: String, author: String = ""): ByteArray {
        val safeTitle = title.trim().ifBlank { "Document" }
        val lines = buildLines(safeTitle, body)
        val capacity = ((PAGE_HEIGHT - 2 * MARGIN) / LEADING).coerceAtLeast(1)
        val pages = if (lines.isEmpty()) listOf(emptyList()) else lines.chunked(capacity)

        val objects = ArrayList<ByteArray>()
        objects += "<< /Type /Catalog /Pages 2 0 R >>".toAscii()

        val kids = pages.indices.joinToString(" ") { page -> "${5 + page * 2} 0 R" }
        objects += "<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>".toAscii()
        objects += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>".toAscii()
        objects += buildString {
            append("<< /Title (").append(escape(safeTitle)).append(")")
            append(" /Author (").append(escape(author)).append(")")
            append(" /Producer (ErikrafT Multi-tool)")
            append(" /CreationDate (").append(pdfDate(Date())).append(")")
            append(" >>")
        }.toAscii()

        pages.forEachIndexed { pageIndex, pageLines ->
            val content = buildContent(pageLines)
            val contentBytes = content.toByteArray(Charsets.ISO_8859_1)
            val pageObject = 5 + pageIndex * 2
            val contentObject = pageObject + 1
            objects += buildString {
                append("<< /Type /Page /Parent 2 0 R")
                append(" /MediaBox [0 0 $PAGE_WIDTH $PAGE_HEIGHT]")
                append(" /Resources << /Font << /F1 3 0 R >> >>")
                append(" /Contents $contentObject 0 R >>")
            }.toAscii()
            objects += streamObject(contentBytes)
        }

        return serialise(objects)
    }

    private fun streamObject(contentBytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("<< /Length ${contentBytes.size} >>\nstream\n".toByteArray(Charsets.US_ASCII))
        out.write(contentBytes)
        out.write("\nendstream".toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    private fun buildLines(title: String, body: String): List<Line> {
        val lines = ArrayList<Line>()
        wrap(title, TITLE_CHARS).forEach { lines += Line(it, true) }
        lines += Line("", false)
        wrap(body, BODY_CHARS).forEach { lines += Line(it, false) }
        return lines
    }

    private fun buildContent(lines: List<Line>): String {
        val builder = StringBuilder()
        var y = PAGE_HEIGHT - MARGIN
        for (line in lines) {
            if (line.text.isNotEmpty()) {
                val size = if (line.title) TITLE_SIZE else BODY_SIZE
                builder.append("BT /F1 ").append(size).append(" Tf ")
                    .append(MARGIN).append(' ').append(y).append(" Td (")
                    .append(escape(line.text)).append(") Tj ET\n")
            }
            y -= LEADING
        }
        return builder.toString()
    }

    private fun wrap(text: String, maxChars: Int): List<String> {
        val result = ArrayList<String>()
        val normalised = text.replace("\r\n", "\n").replace('\r', '\n')
        for (paragraph in normalised.split('\n')) {
            if (paragraph.isBlank()) {
                result += ""
                continue
            }
            var current = StringBuilder()
            for (word in paragraph.split(' ').filter { it.isNotEmpty() }) {
                var remaining = word
                if (current.isNotEmpty() && current.length + 1 + remaining.length > maxChars) {
                    result += current.toString()
                    current = StringBuilder()
                }
                while (remaining.length > maxChars) {
                    result += remaining.substring(0, maxChars)
                    remaining = remaining.substring(maxChars)
                }
                if (current.isEmpty()) {
                    current.append(remaining)
                } else {
                    current.append(' ').append(remaining)
                }
            }
            result += current.toString()
        }
        return result
    }

    private fun escape(text: String): String = buildString {
        for (character in text) {
            when {
                character == '\\' -> append("\\\\")
                character == '(' -> append("\\(")
                character == ')' -> append("\\)")
                character.code in 32..126 || character.code in 160..255 -> append(character)
                else -> append(' ')
            }
        }
    }

    private fun pdfDate(date: Date): String {
        val format = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return "D:" + format.format(date)
    }

    private fun serialise(objects: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
        val offsets = IntArray(objects.size + 1)
        objects.forEachIndexed { index, body ->
            val number = index + 1
            offsets[number] = out.size()
            out.write("$number 0 obj\n".toByteArray(Charsets.US_ASCII))
            out.write(body)
            out.write("\nendobj\n".toByteArray(Charsets.US_ASCII))
        }
        val xrefOffset = out.size()
        out.write("xref\n".toByteArray(Charsets.US_ASCII))
        out.write("0 ${objects.size + 1}\n".toByteArray(Charsets.US_ASCII))
        out.write("0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
        for (number in 1..objects.size) {
            val entry = String.format(Locale.US, "%010d 00000 n \n", offsets[number])
            out.write(entry.toByteArray(Charsets.US_ASCII))
        }
        val trailer = "trailer\n<< /Size ${objects.size + 1} /Root 1 0 R /Info 4 0 R >>\n" +
            "startxref\n$xrefOffset\n%%EOF\n"
        out.write(trailer.toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    private fun String.toAscii(): ByteArray = toByteArray(Charsets.US_ASCII)
}
