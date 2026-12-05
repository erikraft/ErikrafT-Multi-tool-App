package com.erikraft.tool.ble.contacts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleContactPayloadTest {
    @Test
    fun encodesValidContactAsVCard() {
        val payload = BleContactPayload.encode(
            BleContact("Ana Silva", "+55 11 99999-0000", "ana@example.com", "https://example.com")
        ).toString(Charsets.UTF_8)
        assertTrue(payload.contains("BEGIN:VCARD"))
        assertTrue(payload.contains("FN:Ana Silva"))
        assertTrue(payload.contains("TEL;TYPE=CELL:+55 11 99999-0000"))
        assertTrue(payload.contains("EMAIL:ana@example.com"))
        assertTrue(payload.contains("URL:https://example.com"))
        assertTrue(payload.endsWith("END:VCARD\r\n"))
    }

    @Test
    fun escapesVCardText() {
        val payload = BleContactPayload.encode(
            BleContact("Ana; Silva, Jr.", emailAddress = "ana@example.com")
        ).toString(Charsets.UTF_8)
        assertTrue(payload.contains("FN:Ana\\; Silva\\, Jr."))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsContactWithoutPhoneOrEmail() {
        BleContactPayload.encode(BleContact(displayName = "Ana Silva"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHeaderInjection() {
        BleContactPayload.encode(
            BleContact("Ana\nBEGIN:VCARD", emailAddress = "ana@example.com")
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonHttpWebsite() {
        BleContactPayload.encode(BleContact("Ana", phoneNumber = "+123456789", websiteUrl = "javascript:alert(1)"))
    }

    @Test
    fun payloadIsBounded() {
        val payload = BleContactPayload.encode(
            BleContact("A".repeat(80), phoneNumber = "+123456789")
        )
        assertFalse(payload.size > BleContactPayload.MAX_PAYLOAD_BYTES)
    }
}
