package com.erikraft.tool.documents

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimplePdfWriterTest {
    @Test
    fun writesAStructurallyCompletePdf() {
        val pdf = SimplePdfWriter.create(
            title = "Quarterly report",
            body = "First line.\nSecond line with (parentheses) and a backslash \\.",
            author = "ErikrafT",
        )
        val text = String(pdf, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.contains("/Type /Catalog"))
        assertTrue(text.contains("/Type /Pages"))
        assertTrue(text.contains("/Type /Page "))
        assertTrue(text.contains("startxref"))
        assertTrue(text.endsWith("%%EOF\n"))
        assertTrue(text.contains("Quarterly report"))
        assertTrue(text.contains("\\(parentheses\\)"))
        assertTrue(text.contains("ErikrafT"))
    }

    @Test
    fun neverEmitsActiveContent() {
        val pdf = SimplePdfWriter.create(
            title = "Static document",
            body = "Only static text is written here.",
        )
        val text = String(pdf, Charsets.ISO_8859_1)
        assertFalse(text.contains("/OpenAction"))
        assertFalse(text.contains("/Launch"))
        assertFalse(text.contains("/EmbeddedFile"))
        assertFalse(text.contains("/JavaScript"))
        assertFalse(text.contains("/AA"))
        assertFalse(text.contains("/AcroForm"))
    }

    @Test
    fun paginatesLongBodies() {
        val body = (1..400).joinToString("\n") { "Line $it of a long document." }
        val pdf = SimplePdfWriter.create("Long", body)
        val text = String(pdf, Charsets.ISO_8859_1)
        val pageCount = Regex("/Type /Page ").findAll(text).count()
        assertTrue("Expected more than one page, found $pageCount", pageCount > 1)
        assertTrue(text.contains("/Count $pageCount"))
    }

    @Test
    fun escapesControlCharacters() {
        val pdf = SimplePdfWriter.create("Title", "tab\there and bell\u0007")
        val text = String(pdf, Charsets.ISO_8859_1)
        assertFalse(text.contains('\u0007'))
    }
    @Test
    fun payloadReportContainsMetadataAndMonospacedSource() {
        val pdf = SimplePdfWriter.createPayloadReport(
            title = "Example report",
            code = "print(\"hello\")\n    return 1",
            author = "ErikrafT",
            payloadType = "Script",
        )
        val text = String(pdf, Charsets.ISO_8859_1)

        assertTrue(text.contains("ErikrafT Payload Report"))
        assertTrue(text.contains("Payload type: Script"))
        assertTrue(text.contains("/BaseFont /Courier"))
        assertTrue(text.contains("print"))
        assertTrue(text.contains("Static source report"))
        assertFalse(text.contains("/OpenAction"))
        assertFalse(text.contains("/JavaScript"))
        assertFalse(text.contains("/EmbeddedFile"))
    }

    @Test
    fun payloadReportRejectsEmptyAndOversizedSource() {
        val emptyFailure = runCatching {
            SimplePdfWriter.createPayloadReport("Report", " ", payloadType = "Script")
        }.exceptionOrNull()
        assertTrue(emptyFailure is IllegalArgumentException)

        val oversizedFailure = runCatching {
            SimplePdfWriter.createPayloadReport("Report", "x".repeat(20_001), payloadType = "Script")
        }.exceptionOrNull()
        assertTrue(oversizedFailure is IllegalArgumentException)
    }

}
