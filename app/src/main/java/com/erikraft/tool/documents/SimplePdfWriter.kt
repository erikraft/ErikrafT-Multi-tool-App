package com.erikraft.tool.documents

import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Dependency-free PDF 1.4 writer. It emits static text only: no JavaScript,
 * launch actions, forms, attachments, or executable PDF features.
 */
object SimplePdfWriter {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 52
    private const val LINE_HEIGHT = 13
    private const val LINES_PER_PAGE = 52
    private const val CODE_CHARS = 88

    private const val SECTION_FONT_SIZE = 11
    private val HELVETICA_BOLD_WIDTHS = intArrayOf(
        278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
        975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
        333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,
        611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584, 611,
        611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611,
        611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611, 611,
        278, 333, 556, 556, 556, 556, 280, 556, 333, 737, 370, 556, 584, 333, 737, 333,
        400, 584, 333, 333, 333, 611, 556, 278, 333, 333, 365, 556, 834, 834, 834, 611,
        722, 722, 722, 722, 722, 722, 1000, 722, 667, 667, 667, 667, 278, 278, 278, 278,
        722, 722, 778, 778, 778, 778, 778, 584, 778, 722, 722, 722, 722, 667, 667, 611,
        556, 556, 556, 556, 556, 556, 889, 556, 556, 556, 556, 556, 278, 278, 278, 278,
        611, 611, 611, 611, 611, 611, 611, 584, 611, 611, 611, 611, 611, 556, 611, 556
    )

    private enum class Style { TITLE, SECTION, META, CODE, BODY }
    private data class Line(val text: String, val style: Style)

    fun create(title: String, body: String, author: String = ""): ByteArray {
        val lines = buildList {
            add(Line(title.trim().ifBlank { "Document" }, Style.TITLE))
            add(Line("", Style.BODY))
            wrapText(body, 92).forEach { add(Line(it, Style.BODY)) }
        }
        return writePdf(lines, title.trim().ifBlank { "Document" }, author)
    }

    fun createPayloadReport(
        title: String,
        code: String,
        author: String = "",
        payloadType: String,
    ): ByteArray {
        require(code.isNotBlank()) { "Script content cannot be empty." }
        require(code.length <= 100_000) { "Script content exceeds the 100,000-character limit." }

        val safeTitle = title.trim().ifBlank { "ErikrafT Payload Report" }.take(120)
        val safeAuthor = author.trim().take(80)
        val safeType = payloadType.trim().ifBlank { "Script" }.take(48)
        val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.getDefault()).format(Date())

        val lines = buildList {
            add(Line("ErikrafT Payload Report", Style.TITLE))
            wrapSectionTitle(safeTitle).forEach { add(Line(it, Style.SECTION)) }
            add(Line("Generated: $generatedAt", Style.META))
            add(Line("Author: ${safeAuthor.ifBlank { "Not specified" }}", Style.META))
            add(Line("Payload type: $safeType", Style.META))
            add(Line("", Style.BODY))
            add(Line("SCRIPT SOURCE", Style.SECTION))
            appendCodeLines(code).forEach { add(Line(it, Style.CODE)) }
            add(Line("", Style.BODY))
            add(Line("This document contains source text only. The app does not execute the content.", Style.META))
        }
        return writePdf(lines, safeTitle, safeAuthor)
    }

    private fun sectionTextWidth(text: String): Int = text.sumOf { character ->
        val code = character.code
        val widthIndex = if (code in 32..126 || code in 160..255) code - 32 else '?'.code - 32
        HELVETICA_BOLD_WIDTHS[widthIndex]
    }

    /**
     * Wraps the report subtitle using Helvetica-Bold's actual PDF character widths.
     * A title that already fits is returned byte-for-byte unchanged.
     */
    private fun wrapSectionTitle(title: String): List<String> {
        val maxWidth = (PAGE_WIDTH - 2 * MARGIN) * 1000 / SECTION_FONT_SIZE
        if (sectionTextWidth(title) <= maxWidth) return listOf(title)

        val result = ArrayList<String>()
        var current = StringBuilder()
        val words = title.split(Regex("\\s+")).filter { it.isNotEmpty() }

        for (word in words) {
            val candidateWidth = sectionTextWidth(
                if (current.isEmpty()) word else "${current} ${word}"
            )
            if (candidateWidth <= maxWidth) {
                if (current.isNotEmpty()) current.append(' ')
                current.append(word)
                continue
            }

            if (current.isNotEmpty()) {
                result += current.toString()
                current = StringBuilder()
            }

            if (sectionTextWidth(word) <= maxWidth) {
                current.append(word)
                continue
            }

            var segment = StringBuilder()
            for (character in word) {
                if (segment.isNotEmpty() &&
                    sectionTextWidth(segment.toString() + character) > maxWidth
                ) {
                    result += segment.toString()
                    segment = StringBuilder()
                }
                segment.append(character)
            }
            if (segment.isNotEmpty()) current.append(segment)
        }

        if (current.isNotEmpty()) result += current.toString()
        return result.ifEmpty { listOf(title) }
    }

    private fun appendCodeLines(code: String): List<String> {
        val result = ArrayList<String>()
        val normalised = code.replace("\r\n", "\n").replace('\r', '\n')
        for (sourceLine in normalised.split('\n')) {
            val expanded = sourceLine.replace("\t", "    ")
            if (expanded.isEmpty()) {
                result += ""
            } else {
                var remaining = expanded
                while (remaining.length > CODE_CHARS) {
                    result += remaining.substring(0, CODE_CHARS)
                    remaining = remaining.substring(CODE_CHARS)
                }
                result += remaining
            }
        }
        return result
    }

    private fun writePdf(lines: List<Line>, title: String, author: String): ByteArray {
        val pages = lines.chunked(LINES_PER_PAGE).ifEmpty { listOf(emptyList()) }
        val objects = ArrayList<ByteArray>()
        objects += ascii("<< /Type /Catalog /Pages 2 0 R >>")
        val kids = pages.indices.joinToString(" ") { "${8 + it * 2} 0 R" }
        objects += ascii("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>")
        objects += ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        objects += ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
        objects += ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>")
        objects += ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Courier-Bold /Encoding /WinAnsiEncoding >>")
        objects += ascii(buildString {
            append("<< /Title (").append(escape(title)).append(")")
            append(" /Author (").append(escape(author)).append(")")
            append(" /Producer (ErikrafT Multi-tool)")
            append(" /CreationDate (").append(pdfDate(Date())).append(") >>")
        })

        pages.forEachIndexed { index, pageLines ->
            val pageObject = 8 + index * 2
            val contentObject = pageObject + 1
            val content = buildPageContent(pageLines, index + 1, pages.size)
            val bytes = content.toByteArray(Charsets.ISO_8859_1)
            objects += ascii(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $PAGE_WIDTH $PAGE_HEIGHT] " +
                    "/Resources << /Font << /F1 3 0 R /F2 4 0 R /F3 5 0 R /F4 6 0 R >> >> " +
                    "/Contents $contentObject 0 R >>"
            )
            objects += streamObject(bytes)
        }
        return serialise(objects)
    }

    private fun buildPageContent(lines: List<Line>, page: Int, pageCount: Int): String {
        val out = StringBuilder()
        out.append("BT /F1 8 Tf 1 0 0 1 $MARGIN 806 Tm (ERIKRAFT MULTI-TOOL) Tj ET\n")
        var y = 778
        for (line in lines) {
            if (line.text.isNotEmpty()) {
                val (font, size) = when (line.style) {
                    Style.TITLE -> "F2" to 18
                    Style.SECTION -> "F2" to SECTION_FONT_SIZE
                    Style.META -> "F1" to 8
                    Style.CODE -> "F3" to 8
                    Style.BODY -> "F1" to 10
                }
                out.append("BT /$font $size Tf 1 0 0 1 $MARGIN $y Tm (")
                    .append(escape(line.text)).append(") Tj ET\n")
            }
            y -= LINE_HEIGHT
        }
        out.append("BT /F1 8 Tf 1 0 0 1 $MARGIN 30 Tm (Static source report - page $page of $pageCount) Tj ET\n")
        return out.toString()
    }

    private fun wrapText(text: String, maxChars: Int): List<String> {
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
                if (current.isEmpty()) current.append(remaining) else current.append(' ').append(remaining)
            }
            result += current.toString()
        }
        return result
    }

    private fun streamObject(content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ascii("<< /Length ${content.size} >>\nstream\n"))
        out.write(content)
        out.write(ascii("\nendstream"))
        return out.toByteArray()
    }

    private fun escape(text: String): String = buildString {
        for (character in text) {
            when {
                character == '\\' -> append("\\\\")
                character == '(' -> append("\\(")
                character == ')' -> append("\\)")
                character.code in 32..126 || character.code in 160..255 -> append(character)
                else -> append('?')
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
        out.write(ascii("%PDF-1.4\n"))
        out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
        val offsets = IntArray(objects.size + 1)
        objects.forEachIndexed { index, body ->
            val number = index + 1
            offsets[number] = out.size()
            out.write(ascii("$number 0 obj\n"))
            out.write(body)
            out.write(ascii("\nendobj\n"))
        }
        val xrefOffset = out.size()
        out.write(ascii("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n"))
        for (number in 1..objects.size) {
            out.write(ascii(String.format(Locale.US, "%010d 00000 n \n", offsets[number])))
        }
        out.write(ascii("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R /Info 7 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n"))
        return out.toByteArray()
    }

    private fun ascii(value: String): ByteArray = value.toByteArray(Charsets.US_ASCII)
}
