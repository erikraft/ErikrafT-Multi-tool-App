package com.erikraft.tool.documents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfRiskInspectorTest {
    private fun bytes(text: String): ByteArray = text.toByteArray(Charsets.ISO_8859_1)

    @Test
    fun detectsHighRiskTokensAndWinsTheVerdict() {
        val inspection = PdfRiskInspector.inspect(
            bytes("%PDF-1.4\n1 0 obj << /OpenAction 2 0 R /JS (app.alert(1)) >> endobj %%EOF")
        )
        assertTrue(inspection.looksLikePdf)
        assertEquals(PdfRisk.HIGH, inspection.verdict)
        assertEquals(1, inspection.findingsFor(PdfRisk.HIGH).first { it.token == "/JS" }.count)
        assertEquals(1, inspection.findingsFor(PdfRisk.HIGH).first { it.token == "/OpenAction" }.count)
    }

    @Test
    fun detectsMediumRiskTokens() {
        val inspection = PdfRiskInspector.inspect(
            bytes("%PDF-1.7\n<< /AcroForm 3 0 R /URI (https://example.com) /ObjStm 4 0 R >>")
        )
        assertEquals(PdfRisk.MEDIUM, inspection.verdict)
        assertEquals(3, inspection.findingsFor(PdfRisk.MEDIUM).size)
    }

    @Test
    fun distinguishesPageFromPages() {
        val inspection = PdfRiskInspector.inspect(
            bytes("%PDF-1.4\n<< /Type /Pages /Count 2 /Kids [5 0 R] >> << /Type /Page >>")
        )
        assertEquals(PdfRisk.BENIGN, inspection.verdict)
        val tokenCounts = inspection.findings.associate { it.token to it.count }
        assertEquals(1, tokenCounts["/Pages"])
        assertEquals(1, tokenCounts["/Page"])
    }

    @Test
    fun ignoresTokensInsideLongerNames() {
        val inspection = PdfRiskInspector.inspect(
            bytes("%PDF-1.4\n/JavaScript /LaunchPad /PageLabel /URIx")
        )
        assertTrue(inspection.findings.isEmpty())
        assertNull(inspection.verdict)
    }

    @Test
    fun flagsFilesThatDoNotLookLikePdf() {
        val inspection = PdfRiskInspector.inspect(bytes("plain text with /JS token"))
        assertFalse(inspection.looksLikePdf)
        assertEquals(PdfRisk.HIGH, inspection.verdict)
    }

    @Test
    fun respectsTheInspectionLimit() {
        val header = "%PDF-1.4\n"
        val payload = "x".repeat(100) + "/JS"
        val inspection = PdfRiskInspector.inspect(bytes(header + payload), limit = header.length + 50)
        assertTrue(inspection.findings.isEmpty())
    }

    @Test
    fun handlesEmptyInput() {
        val inspection = PdfRiskInspector.inspect(ByteArray(0))
        assertFalse(inspection.looksLikePdf)
        assertTrue(inspection.findings.isEmpty())
    }
}
