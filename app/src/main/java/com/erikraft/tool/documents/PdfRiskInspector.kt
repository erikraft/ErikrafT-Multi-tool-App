package com.erikraft.tool.documents

/** Risk assigned to a PDF name token when inspecting an untrusted file. */
enum class PdfRisk { HIGH, MEDIUM, BENIGN }

data class PdfFinding(
    val token: String,
    val risk: PdfRisk,
    val count: Int,
)

data class PdfInspection(
    val looksLikePdf: Boolean,
    val findings: List<PdfFinding>,
) {
    val verdict: PdfRisk?
        get() = findings.minByOrNull { it.risk.ordinal }?.risk

    fun findingsFor(risk: PdfRisk): List<PdfFinding> = findings.filter { it.risk == risk }
}

/**
 * Read-only scanner for the PDF name tokens that most often appear in malicious documents.
 * It never executes or renders the file; it only counts exact PDF-name tokens so `/Page`
 * is not confused with `/Pages`.
 */
object PdfRiskInspector {
    private const val DEFAULT_LIMIT = 8 * 1024 * 1024

    private val risks: Map<String, PdfRisk> = linkedMapOf(
        "/JS" to PdfRisk.HIGH,
        "/OpenAction" to PdfRisk.HIGH,
        "/AA" to PdfRisk.HIGH,
        "/Launch" to PdfRisk.HIGH,
        "/EmbeddedFile" to PdfRisk.HIGH,
        "/GoToR" to PdfRisk.MEDIUM,
        "/URI" to PdfRisk.MEDIUM,
        "/AcroForm" to PdfRisk.MEDIUM,
        "/ObjStm" to PdfRisk.MEDIUM,
        "/JBIG2Decode" to PdfRisk.MEDIUM,
        "/Filter" to PdfRisk.BENIGN,
        "/ID" to PdfRisk.BENIGN,
        "/Info" to PdfRisk.BENIGN,
        "/Pages" to PdfRisk.BENIGN,
        "/Page" to PdfRisk.BENIGN,
        "/Font" to PdfRisk.BENIGN,
        "/XObject" to PdfRisk.BENIGN,
        "/MediaBox" to PdfRisk.BENIGN,
    )

    fun inspect(bytes: ByteArray, limit: Int = DEFAULT_LIMIT): PdfInspection {
        val end = minOf(bytes.size, limit)
        val looksLikePdf = hasPdfHeader(bytes, end)
        if (end == 0) return PdfInspection(looksLikePdf = false, findings = emptyList())

        val counts = HashMap<String, Int>()
        var index = 0
        while (index < end) {
            if (bytes[index] == SLASH) {
                var cursor = index + 1
                while (cursor < end && !isDelimiter(bytes[cursor])) cursor++
                if (cursor > index + 1) {
                    val token = String(bytes, index, cursor - index, Charsets.US_ASCII)
                    if (risks.containsKey(token)) {
                        counts[token] = (counts[token] ?: 0) + 1
                    }
                }
                index = cursor
            } else {
                index++
            }
        }

        val findings = risks.entries
            .filter { counts.containsKey(it.key) }
            .map { PdfFinding(it.key, it.value, counts.getValue(it.key)) }
            .sortedWith(compareBy({ it.risk.ordinal }, { it.token }))
        return PdfInspection(looksLikePdf = looksLikePdf, findings = findings)
    }

    private fun hasPdfHeader(bytes: ByteArray, end: Int): Boolean {
        val window = minOf(end, 1024)
        val head = String(bytes, 0, window, Charsets.ISO_8859_1)
        return head.contains("%PDF-")
    }

    private fun isDelimiter(value: Byte): Boolean {
        val code = value.toInt() and 0xFF
        return when (code) {
            0x00, 0x09, 0x0A, 0x0C, 0x0D, 0x20 -> true
            0x28, 0x29, 0x3C, 0x3E, 0x5B, 0x5D,
            0x7B, 0x7D, 0x2F, 0x25 -> true
            else -> false
        }
    }

    private val SLASH = '/'.code.toByte()
}
