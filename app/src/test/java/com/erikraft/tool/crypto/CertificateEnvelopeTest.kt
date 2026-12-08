package com.erikraft.tool.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round-trip coverage for [CertificateEnvelope]. The fixture is a throwaway self-signed
 * certificate generated only for tests; no private key is needed because the envelope stores the
 * public certificate and a payload digest.
 */
class CertificateEnvelopeTest {

    private val certificatePem = """
        -----BEGIN CERTIFICATE-----
        MIIDFDCCAfygAwIBAgIJAIWKcSazLvcJMA0GCSqGSIb3DQEBCwUAMDgxCzAJBgNV
        BAYTAkJSMREwDwYDVQQKEwhFcmlrcmFmVDEWMBQGA1UEAxMNRW52ZWxvcGUgVGVz
        dDAeFw0yNjEyMDgxMjE5NDFaFw0yNzEyMDgxMjE5NDFaMDgxCzAJBgNVBAYTAkJS
        MREwDwYDVQQKEwhFcmlrcmFmVDEWMBQGA1UEAxMNRW52ZWxvcGUgVGVzdDCCASIw
        DQYJKoZIhvcNAQEBBQADggEPADCCAQoCggEBAL0ZQ8He3Xn3c1w/3Llc8imwKUXb
        oINPCwUL4KfYpdY6OdVt4H1tldV0sWKgsrDodJSSsiU0SO7LhrHmwp8j+xzOwNT0
        aM5cuOaPhcjU10hmSQdQnaFkDOiY88xgQewt/IaLeKuutpF5PatuUjf/oOJBA4nk
        1IceDuqxXp8/qjXUBjztPLYVqxNcd8sGI3Tqgp7qyhmRhDSLjvwvoP3Q/LmQOv7O
        gE1VnSc5QmP0hDxi1n9Ed0R2dtoB11aeirwZqoWaYHNd8E9GTE1bI5wT3ZlmGAn9
        LJf8L03DR5DadcSR1SD1Es01UCZsqxQrSGizAOnG3Tf8WR5y6jPUAn0Z+xMCAwEA
        AaMhMB8wHQYDVR0OBBYEFK/8kvO7w2wpyxZ0iqmnY7Pk1xmzMA0GCSqGSIb3DQEB
        CwUAA4IBAQCQk2bHf5H9MKYFkkvVmJzu8j6+ebllF37qJh6+sunQuv8AUW+096H0
        O6r1MYCqvV/l88OC1myK25uN1aCcdE1DfM4CzrT70L3aH+dxXzFIFprscyD9s/4c
        OEMy7BPlgsdlYm5uwxlwdCibT5wllw5CgAIOd6FRLaKUJ4B3qMYJzsIhDgWO3z1M
        TmRbWOqOyX5bdhp2fud6xOdjCkDzD7CowbF9D99c5RIBVPJexQ2HGwLZEKgg7/tw
        DGBId0pOj7/d72syZEAIJPl512Bs4EZ7Vl844pDTDMJO5CcKjM9ckkPZmz9+RlTD
        aa1KLPjZQHayCE27jAAjEMJMLj5HQ9Wi
        -----END CERTIFICATE-----
    """.trimIndent()

    private val payload = "conteúdo original do arquivo\n".toByteArray(Charsets.UTF_8)

    @Test
    fun sealAppendsEnvelopeAndKeepsPayload() {
        val sealed = CertificateEnvelope.seal(payload, certificatePem)

        assertTrue(sealed.bytes.size > payload.size)
        assertTrue(sealed.bytes.copyOfRange(0, payload.size).contentEquals(payload))
        assertTrue(sealed.info.payloadMatches)
        assertFalse(sealed.info.bypass)
        assertTrue(sealed.info.subject.contains("Envelope Test"))
        assertEquals(64, sealed.info.certificateSha256.length)
        assertEquals(64, sealed.info.payloadSha256.length)
    }

    @Test
    fun readFindsEnvelopeAndReportsMatchingPayload() {
        val sealed = CertificateEnvelope.seal(payload, certificatePem)

        val info = CertificateEnvelope.read(sealed.bytes)

        assertNotNull(info)
        assertEquals(sealed.info.certificateSha256, info!!.certificateSha256)
        assertEquals(payload.size.toLong(), info.payloadSize)
    }

    @Test
    fun stripRestoresTheExactOriginalBytes() {
        val sealed = CertificateEnvelope.seal(payload, certificatePem)

        val restored = CertificateEnvelope.strip(sealed.bytes)

        assertTrue(payload.contentEquals(restored))
        assertNull(CertificateEnvelope.read(restored))
    }

    @Test
    fun modifiedPayloadIsDetectedAfterSeal() {
        val sealed = CertificateEnvelope.seal(payload, certificatePem)
        sealed.bytes[0] = (sealed.bytes[0] + 1).toByte()

        val info = CertificateEnvelope.read(sealed.bytes)

        assertNotNull(info)
        assertFalse(info!!.payloadMatches)
    }

    @Test
    fun bypassResealsModifiedPayload() {
        val sealed = CertificateEnvelope.seal(payload, certificatePem)
        sealed.bytes[0] = (sealed.bytes[0] + 1).toByte()

        val resealed = CertificateEnvelope.bypass(sealed.bytes)
        val info = CertificateEnvelope.read(resealed.bytes)

        assertNotNull(info)
        assertTrue(info!!.payloadMatches)
        assertTrue(info.bypass)
        assertTrue(CertificateEnvelope.strip(resealed.bytes).contentEquals(sealed.bytes.copyOfRange(0, payload.size)))
    }

    @Test
    fun readIgnoresFilesWithoutEnvelope() {
        assertNull(CertificateEnvelope.read("%PDF-1.7\nplain file".toByteArray()))
    }

    @Test
    fun extractPemAcceptsDerAndPem() {
        val der = java.util.Base64.getMimeDecoder().decode(
            certificatePem.substringAfter("-----BEGIN CERTIFICATE-----")
                .substringBefore("-----END CERTIFICATE-----")
                .replace("\\s".toRegex(), ""),
        )

        assertNotNull(CertificateEnvelope.extractPem(der))
        assertNotNull(CertificateEnvelope.extractPem(certificatePem.toByteArray()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun stripRejectsFileWithoutEnvelope() {
        CertificateEnvelope.strip(payload)
    }
}
