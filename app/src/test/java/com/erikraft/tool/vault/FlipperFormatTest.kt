package com.erikraft.tool.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperFormatTest {

    @Test
    fun parsesIrRemoteNameAndFields() {
        val text = """
            Filetype: IR signals file
            Version: 1
            #
            name: Power
            type: parsed
            protocol: NEC
            address: 04 00 00 00
            command: 08 00 00 00
        """.trimIndent()

        val capture = FlipperFormat.parse(CaptureCategory.INFRARED, "tv.ir", text)

        assertEquals("Power", capture.title)
        assertEquals("parsed", capture.subtitle)
        assertTrue(capture.fields.any { it.key == "protocol" && it.value == "NEC" })
    }

    @Test
    fun parsesSubGhzFrequency() {
        val text = "Filetype: Flipper SubGhz Key File\n" +
            "Version: 1\n" +
            "Frequency: 433920000\n" +
            "Preset: FuriHalSubGhzPresetOok650Async\n" +
            "Protocol: Princeton\n" +
            "Bit: 24\n" +
            "Key: 00 00 00 00 00 55 4D 0F\n" +
            "TE: 400"

        val capture = FlipperFormat.parse(CaptureCategory.SUB_GHZ, "gate.sub", text)

        assertEquals("gate", capture.title)
        assertEquals("Princeton", capture.subtitle)
        assertTrue(capture.fields.any { it.key == "Frequency" && it.value == "433920000" })
    }

    @Test
    fun badUsbUsesRemTitleAndKeepsRaw() {
        val text = "REM Rickroll\nDELAY 500\nSTRING hello"

        val capture = FlipperFormat.parse(CaptureCategory.BAD_USB, "payload.txt", text)

        assertEquals("Rickroll", capture.title)
        assertEquals(text, capture.raw)
    }

    @Test
    fun sanitizesFileNamesDeterministically() {
        val first = FlipperFormat.sanitizeFileName("my remote?.ir", "ir")
        assertTrue(first.startsWith("my_remote-"))
        assertTrue(first.endsWith(".ir"))
        // Same source name produces the same stable file name.
        assertEquals(first, FlipperFormat.sanitizeFileName("my remote?.ir", "ir"))
        assertEquals("capture", FlipperFormat.sanitizeFileName("", "sub").substringBeforeLast('-'))
        assertTrue(FlipperFormat.sanitizeFileName("already.ibtn", "ibtn").endsWith(".ibtn"))
        assertTrue(first.length <= 80)
    }

    @Test
    fun truncationKeepsDistinctNamesDistinct() {
        val prefix = "x".repeat(200)
        val a = FlipperFormat.sanitizeFileName(prefix + "a", "sub")
        val b = FlipperFormat.sanitizeFileName(prefix + "b", "sub")
        assertTrue(a != b)
        assertTrue(a.length <= 80)
        assertTrue(b.length <= 80)
    }

    @Test
    fun badUsbRemPrefixIsCaseInsensitiveAndStripsFourCharacters() {
        val text = "rem Fix the printer\nDELAY 500"

        val capture = FlipperFormat.parse(CaptureCategory.BAD_USB, "payload.txt", text)

        assertEquals("Fix the printer", capture.title)
    }

    @Test
    fun serializesParsedFields() {
        val capture = FlipperCapture(
            category = CaptureCategory.RFID,
            fileName = "tag.rfid",
            title = "tag",
            fields = listOf(CaptureField("Key type", "EM4100"), CaptureField("Data", "01 23 45 67")),
            warnings = emptyList(),
            raw = "",
        )

        assertEquals("Key type: EM4100\nData: 01 23 45 67", FlipperFormat.serialize(capture))
    }
}