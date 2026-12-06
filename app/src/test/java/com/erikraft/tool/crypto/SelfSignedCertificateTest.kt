package com.erikraft.tool.crypto

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.cert.X509Certificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfSignedCertificateTest {
    private val request = CertificateRequest(
        commonName = "app.local",
        organization = "ErikrafT",
        organizationalUnit = "Lab",
        country = "BR",
        validityDays = 30,
    )
    private val identity: GeneratedIdentity by lazy { SelfSignedCertificate.generate(request) }

    @Test
    fun generatesParsableSelfSignedCertificate() {
        val certificate = identity.certificate
        certificate.verify(identity.publicKey)
        certificate.checkValidity()
        assertTrue(certificate.subjectX500Principal.name.contains("CN=app.local"))
        assertTrue(certificate.subjectX500Principal.name.contains("O=ErikrafT"))
        assertEquals(certificate.subjectX500Principal, certificate.issuerX500Principal)
        assertTrue(certificate.basicConstraints >= 0)
    }

    @Test
    fun exportsCertificateAndUnencryptedKey() {
        val exported = IdentityExporter.export(identity, request, password = null)
        assertFalse(exported.passwordProtected)
        val certificatePem = String(exported.certificatePem, Charsets.US_ASCII)
        val keyPem = String(exported.privateKeyPem, Charsets.US_ASCII)
        assertTrue(certificatePem.contains("BEGIN CERTIFICATE"))
        assertTrue(certificatePem.contains("END CERTIFICATE"))
        assertTrue(keyPem.contains("BEGIN PRIVATE KEY"))
        assertFalse(keyPem.contains("ENCRYPTED"))

        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(ByteArrayInputStream(exported.pkcs12), charArrayOf())
        assertTrue(keyStore.isKeyEntry("erikraft-self-signed"))
        val certificate = keyStore.getCertificate("erikraft-self-signed") as X509Certificate
        assertTrue(certificate.subjectX500Principal.name.contains("CN=app.local"))
    }

    @Test
    fun exportsPasswordProtectedKeyAndBundle() {
        val password = "correct horse battery staple".toCharArray()
        val exported = IdentityExporter.export(identity, request, password)
        assertTrue(exported.passwordProtected)
        val keyPem = String(exported.privateKeyPem, Charsets.US_ASCII)
        assertTrue(keyPem.contains("BEGIN ENCRYPTED PRIVATE KEY"))

        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(ByteArrayInputStream(exported.pkcs12), password)
        assertTrue(keyStore.isKeyEntry("erikraft-self-signed"))
    }

    @Test
    fun readmeDocumentsTheFiles() {
        val exported = IdentityExporter.export(identity, request, password = "secret".toCharArray())
        assertTrue(exported.readme.contains("certificate.crt"))
        assertTrue(exported.readme.contains("private.key"))
        assertTrue(exported.readme.contains("identity.p12"))
        assertTrue(exported.readme.contains("self-signed"))
    }
}
