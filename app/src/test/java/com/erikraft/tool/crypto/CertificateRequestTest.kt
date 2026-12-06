package com.erikraft.tool.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CertificateRequestTest {
    @Test
    fun acceptsAValidRequest() {
        val request = CertificateRequest(
            commonName = "app.local",
            organization = "ErikrafT",
            organizationalUnit = "Lab",
            country = "BR",
            validityDays = 365,
        )
        assertTrue(request.validationErrors().isEmpty())
    }

    @Test
    fun rejectsBlankCommonName() {
        val errors = CertificateRequest(commonName = "  ").validationErrors()
        assertTrue(errors.any { it.contains("Common name is required") })
    }

    @Test
    fun rejectsInvalidCountryAndValidity() {
        val errors = CertificateRequest(
            commonName = "app.local",
            country = "BRA",
            validityDays = 0,
        ).validationErrors()
        assertTrue(errors.any { it.contains("two-letter") })
        assertTrue(errors.any { it.contains("Validity") })
    }

    @Test
    fun rejectsControlCharactersInCommonName() {
        val errors = CertificateRequest(commonName = "app\u0000.local").validationErrors()
        assertEquals(1, errors.size)
        assertTrue(errors.first().contains("control characters"))
    }

    @Test
    fun rejectsOutOfRangeKeySizes() {
        assertTrue(
            CertificateRequest(commonName = "app.local", keySize = 1024)
                .validationErrors()
                .any { it.contains("Key size") }
        )
    }
}
