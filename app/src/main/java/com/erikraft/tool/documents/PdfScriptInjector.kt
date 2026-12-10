package com.erikraft.tool.documents

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Injects an arbitrary JavaScript action into an existing PDF using a valid incremental
 * update.
 *
 * The injector leaves the original bytes untouched and appends:
 *
 *  1. a new catalog object copied from the original `/Root`, with `/OpenAction` attached;
 *  2. a classic cross-reference section that only describes the new object;
 *  3. a trailer with `/Root` pointing at the new catalog and `/Prev` at the previous
 *     cross-reference section.
 *
 * Because the new catalog is an incremental update, readers keep every original object and
 * only override the document root. The PDF stays structurally valid, so the script runs when
 * the document is opened by a viewer that supports JavaScript actions.
 */
object PdfScriptInjector {

    data class Result(
        val bytes: ByteArray,
        val rootObject: Int,
        val newObject: Int,
        val scriptBytes: Int,
    )

    fun inject(pdf: ByteArray, script: String): Result {
        require(script.isNotBlank()) { "O script não pode estar vazio." }
        require(pdf.size > 16) { "Arquivo PDF vazio ou truncado." }
        val header = String(pdf, 0, minOf(1024, pdf.size), StandardCharsets.ISO_8859_1)
        require(header.contains("%PDF-")) { "O arquivo não começa com um cabeçalho PDF." }

        val startXref = findLastStartXref(pdf)
            ?: throw IllegalArgumentException("Não foi possível localizar startxref no PDF.")
        val trailer = findTrailerDictionary(pdf, startXref)
            ?: throw IllegalArgumentException("PDF sem trailer legível (xref em fluxo não suportado).")
        val rootRef = parseRef(trailer["Root"])
            ?: throw IllegalArgumentException("Trailer sem /Root.")
        val rootObject = findObjectBody(pdf, rootRef.first)
            ?: throw IllegalArgumentException(
                "O objeto raiz ${rootRef.first} 0 R está comprimido em um object stream. " +
                    "Salve o PDF com \"Salvar como\" em um editor e tente novamente.",
            )

        val newObject = maxObjectNumber(pdf) + 1
        val dictionary = insertOpenAction(rootObject.body, script)
        val objectOffset = pdf.size.toLong()

        val out = ByteArrayOutputStream(pdf.size + dictionary.length + 1024)
        out.write(pdf)
        // Keep the incremental update starting on a fresh line.
        if (pdf.isNotEmpty() && pdf.last() != '\n'.code.toByte()) out.write('\n'.code)
        out.write("$newObject 0 obj\n".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(dictionary.toByteArray(StandardCharsets.ISO_8859_1))
        out.write("\nendobj\n".toByteArray(StandardCharsets.ISO_8859_1))

        val xrefOffset = out.size().toLong()
        val xref = buildString {
            append("xref\n")
            append("$newObject 1\n")
            append(String.format(Locale.US, "%010d 00000 n \n", objectOffset))
            append("trailer\n")
            append("<< /Size ${newObject + 1} /Root $newObject 0 R /Prev $startXref >>\n")
            append("startxref\n")
            append(xrefOffset)
            append("\n%%EOF\n")
        }
        out.write(xref.toByteArray(StandardCharsets.ISO_8859_1))
        return Result(out.toByteArray(), rootRef.first, newObject, script.toByteArray(StandardCharsets.UTF_8).size)
    }

    private fun findLastStartXref(pdf: ByteArray): Long? {
        val text = String(pdf, StandardCharsets.ISO_8859_1)
        val index = text.lastIndexOf("startxref")
        if (index < 0) return null
        return Regex("startxref\\s+(\\d+)").find(text.substring(index))?.groupValues?.get(1)?.toLongOrNull()
    }

    private fun findTrailerDictionary(pdf: ByteArray, startXref: Long): Map<String, String>? {
        if (startXref <= 0 || startXref >= pdf.size) return null
        val tail = String(pdf, startXref.toInt(), (pdf.size - startXref.toInt()).coerceAtMost(16384), StandardCharsets.ISO_8859_1)
        val trailerIndex = tail.indexOf("trailer")
        if (trailerIndex < 0) {
            // PDF 1.5+ cross-reference streams store the trailer keys in the stream dictionary.
            val streamDictIndex = tail.indexOf("<<")
            if (streamDictIndex < 0) return null
            val end = tail.indexOf("stream", streamDictIndex)
            if (end < 0) return null
            return parseDictionary(tail.substring(streamDictIndex, end))
        }
        val open = tail.indexOf("<<", trailerIndex)
        if (open < 0) return null
        val close = matchingDictionaryEnd(tail, open)
        if (close < 0) return null
        return parseDictionary(tail.substring(open, close + 2))
    }

    private fun parseDictionary(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val regex = Regex("/([A-Za-z0-9#]+)\\s*([^/<>\\[\\]]+)")
        regex.findAll(raw).forEach { match ->
            val key = match.groupValues[1]
            val value = match.groupValues[2].trim()
            if (value.isNotEmpty()) result[key] = value
        }
        return result
    }

    private fun parseRef(value: String?): Pair<Int, Int>? {
        if (value == null) return null
        val match = Regex("(\\d+)\\s+(\\d+)\\s+R").find(value) ?: return null
        return match.groupValues[1].toIntOrNull()?.let { it to (match.groupValues[2].toIntOrNull() ?: 0) }
    }

    private class ObjectBody(val body: String)

    private fun findObjectBody(pdf: ByteArray, objectNumber: Int): ObjectBody? {
        val text = String(pdf, StandardCharsets.ISO_8859_1)
        val pattern = Regex("(?m)^\\s*${objectNumber}\\s+\\d+\\s+obj\\b")
        val start = pattern.find(text) ?: return null
        val bodyStart = start.range.last + 1
        val end = text.indexOf("endobj", bodyStart)
        if (end < 0) return null
        return ObjectBody(text.substring(bodyStart, end).trim())
    }

    private fun maxObjectNumber(pdf: ByteArray): Int {
        val text = String(pdf, StandardCharsets.ISO_8859_1)
        return Regex("(?m)^\\s*(\\d+)\\s+\\d+\\s+obj\\b")
            .findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull() ?: 0
    }

    private fun insertOpenAction(dictionary: String, script: String): String {
        val close = dictionary.lastIndexOf(">>")
        if (close < 0) throw IllegalArgumentException("O objeto raiz não é um dicionário PDF.")
        val action = "/OpenAction << /S /JavaScript /JS ${pdfString(script)} >>"
        val before = dictionary.substring(0, close).trimEnd()
        val separator = if (before.endsWith("<<")) " " else " "
        return before + separator + action + " " + dictionary.substring(close)
    }

    /** PDF literal string with escaping, written as UTF-16BE when it contains non-ASCII. */
    private fun pdfString(value: String): String {
        val ascii = value.all { it.code in 0x20..0x7E || it == '\n' || it == '\r' || it == '\t' }
        if (ascii) {
            val escaped = buildString {
                value.forEach { ch ->
                    when (ch) {
                        '\\' -> append("\\\\")
                        '(' -> append("\\(")
                        ')' -> append("\\)")
                        '\r' -> append("\\r")
                        '\n' -> append("\\n")
                        else -> append(ch)
                    }
                }
            }
            return "($escaped)"
        }
        val builder = StringBuilder("<FEFF")
        value.toByteArray(StandardCharsets.UTF_16BE).forEach { byte ->
            builder.append(String.format(Locale.US, "%02X", byte.toInt() and 0xFF))
        }
        builder.append('>')
        return builder.toString()
    }

    private fun matchingDictionaryEnd(text: String, start: Int): Int {
        var depth = 0
        var index = start
        while (index < text.length - 1) {
            if (text[index] == '<' && text[index + 1] == '<') {
                depth++
                index += 2
                continue
            }
            if (text[index] == '>' && text[index + 1] == '>') {
                depth--
                if (depth == 0) return index
                index += 2
                continue
            }
            index++
        }
        return -1
    }
}
