package com.erikraft.tool.crypto

import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabCertificateAuthorityTest {
    @Test
    fun signsPerHostLeavesWithThePersistedRoot() {
        val dir = Files.createTempDirectory("mitm-ca-test").toFile()
        try {
            val authority = LabCertificateAuthority(File(dir, "ca"))
            val ca = authority.ca()
            val leaf = authority.leaf("app.local")
            val leaf443 = authority.leaf("App.Local:443")

            leaf.certificate.verify(ca.certificate.publicKey)
            assertTrue(leaf.certificate.subjectX500Principal.name.contains("CN=app.local"))
            assertTrue("leaf issuer must be the local root", leaf.certificate.issuerX500Principal == ca.certificate.subjectX500Principal)
            assertNotNull(leaf.certificate.subjectAlternativeNames)
            assertEquals(leaf.certificate, leaf443.certificate)

            val keyStore = KeyStore.getInstance("PKCS12")
            keyStore.load(null, null)
            keyStore.setKeyEntry(
                "leaf",
                leaf.privateKey,
                "changeit".toCharArray(),
                arrayOf(leaf.certificate, ca.certificate),
            )
            assertTrue(keyStore.isKeyEntry("leaf"))

            val reloaded = LabCertificateAuthority(File(dir, "ca")).ca()
            assertEquals(ca.certificate, reloaded.certificate)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun createsIpSanForIpv4Hosts() {
        val dir = Files.createTempDirectory("mitm-ca-ip").toFile()
        try {
            val authority = LabCertificateAuthority(File(dir, "ca"))
            val leaf = authority.leaf("10.0.2.2")
            val san = leaf.certificate.subjectAlternativeNames.orEmpty()
            assertTrue(san.any { it[0] == 7 })
        } finally {
            dir.deleteRecursively()
        }
    }
}
