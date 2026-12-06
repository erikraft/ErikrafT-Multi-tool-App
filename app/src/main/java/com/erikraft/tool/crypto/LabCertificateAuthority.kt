package com.erikraft.tool.crypto

import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Local certificate authority used by the on-device MitM laboratory.
 *
 * The root is generated once and kept in the app's private files directory. Every
 * intercepted TLS host gets a short-lived leaf certificate signed by this root, so
 * the client only has to trust one CA. No key ever leaves the device unless the
 * operator explicitly exports the root.
 */
data class LabCaBundle(
    val certificate: X509Certificate,
    val certificateDer: ByteArray,
    val privateKey: PrivateKey,
    val privateKeyDer: ByteArray,
)

data class LabLeafCertificate(
    val host: String,
    val certificate: X509Certificate,
    val certificateDer: ByteArray,
    val privateKey: PrivateKey,
)

class LabCertificateAuthority(private val directory: File) {
    private val leafCache = ConcurrentHashMap<String, LabLeafCertificate>()

    @Volatile
    private var cachedCa: LabCaBundle? = null

    fun ca(): LabCaBundle {
        cachedCa?.let { return it }
        return synchronized(this) {
            cachedCa ?: loadOrCreateCa().also { cachedCa = it }
        }
    }

    fun leaf(host: String): LabLeafCertificate {
        val normalized = normalizeHost(host)
        leafCache[normalized]?.let { return it }
        return leafCache.computeIfAbsent(normalized) { createLeaf(it) }
    }

    fun caPem(): String = toPem(ca().certificateDer)

    fun fingerprint(): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(ca().certificateDer)
        return digest.joinToString(":") { String.format(Locale.US, "%02X", it) }
    }

    fun clearLeafCache() = leafCache.clear()

    private fun loadOrCreateCa(): LabCaBundle {
        directory.mkdirs()
        val certFile = File(directory, "mitm-ca.crt.der")
        val keyFile = File(directory, "mitm-ca.key.der")
        if (certFile.isFile && keyFile.isFile) {
            runCatching {
                val certificate = readCertificate(certFile.readBytes())
                val key = KeyFactory.getInstance("RSA")
                    .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                return LabCaBundle(certificate, certFile.readBytes(), key, keyFile.readBytes())
            }
        }

        val identity = SelfSignedCertificate.generate(
            CertificateRequest(
                commonName = CA_COMMON_NAME,
                organization = "ErikrafT Security Lab",
                organizationalUnit = "MitM",
                country = "BR",
                validityDays = CA_VALIDITY_DAYS,
                keySize = 2048,
            )
        )
        certFile.writeBytes(identity.certificateDer)
        keyFile.writeBytes(identity.privateKeyDer)
        return LabCaBundle(
            certificate = identity.certificate,
            certificateDer = identity.certificateDer,
            privateKey = identity.privateKey,
            privateKeyDer = identity.privateKeyDer,
        )
    }

    private fun createLeaf(rawHost: String): LabLeafCertificate {
        val ca = ca()
        val host = normalizeHost(rawHost)
        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048)
        }.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24 * 60 * 60 * 1000L)
        val notAfter = Date(now + LEAF_VALIDITY_DAYS * 24 * 60 * 60 * 1000L)
        val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)
        val signatureAlgorithm = Der.sequence(Der.oid(OID_SHA256_RSA), Der.nullValue())
        val subject = buildName(host)
        val san = subjectAltName(host)

        val extensions = Der.explicit(
            3,
            Der.sequence(
                extension(OID_BASIC_CONSTRAINTS, true, Der.sequence()),
                extension(
                    OID_KEY_USAGE,
                    true,
                    Der.bitString(byteArrayOf(0xA0.toByte()), unusedBits = 5),
                ),
                extension(
                    OID_EXT_KEY_USAGE,
                    false,
                    Der.sequence(Der.oid(OID_SERVER_AUTH)),
                ),
                extension(OID_SUBJECT_ALT_NAME, false, san),
            ),
        )

        val tbs = Der.sequence(
            Der.explicit(0, Der.integer(2L)),
            Der.integer(serial),
            signatureAlgorithm,
            ca.certificate.subjectX500Principal.encoded,
            Der.sequence(Der.utcTime(notBefore), Der.utcTime(notAfter)),
            subject,
            keyPair.public.encoded,
            extensions,
        )

        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(ca.privateKey)
            update(tbs)
            sign()
        }
        val der = Der.sequence(
            tbs,
            signatureAlgorithm,
            Der.bitString(signature),
        )
        val certificate = readCertificate(der)
        certificate.verify(ca.certificate.publicKey)
        return LabLeafCertificate(host, certificate, der, keyPair.private)
    }

    private fun buildName(host: String): ByteArray {
        val cn = if (host.length <= 64) host else host.take(64)
        return Der.sequence(
            rdn("2.5.4.6", Der.printable("BR")),
            rdn("2.5.4.10", Der.utf8("ErikrafT Security Lab")),
            rdn("2.5.4.3", Der.utf8(cn)),
        )
    }

    private fun subjectAltName(host: String): ByteArray {
        val ip = parseIpv4(host)
        val entry = if (ip != null) {
            Der.contextPrimitive(7, ip)
        } else {
            Der.contextPrimitive(2, host.toByteArray(Charsets.US_ASCII))
        }
        return Der.sequence(entry)
    }

    private fun rdn(oid: String, value: ByteArray): ByteArray =
        Der.set(Der.sequence(Der.oid(oid), value))

    private fun extension(oid: String, critical: Boolean, value: ByteArray): ByteArray =
        if (critical) {
            Der.sequence(Der.oid(oid), Der.boolean(true), Der.octetString(value))
        } else {
            Der.sequence(Der.oid(oid), Der.octetString(value))
        }

    private fun readCertificate(der: ByteArray): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(der.inputStream()) as X509Certificate

    private fun parseIpv4(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (index in parts.indices) {
            val value = parts[index].toIntOrNull() ?: return null
            if (value !in 0..255) return null
            out[index] = value.toByte()
        }
        return out
    }

    companion object {
        const val CA_COMMON_NAME = "ErikrafT MitM Root CA"
        private const val CA_VALIDITY_DAYS = 3650
        private const val LEAF_VALIDITY_DAYS = 365
        private const val OID_SHA256_RSA = "1.2.840.113549.1.1.11"
        private const val OID_BASIC_CONSTRAINTS = "2.5.29.19"
        private const val OID_KEY_USAGE = "2.5.29.15"
        private const val OID_EXT_KEY_USAGE = "2.5.29.37"
        private const val OID_SUBJECT_ALT_NAME = "2.5.29.17"
        private const val OID_SERVER_AUTH = "1.3.6.1.5.5.7.3.1"

        fun normalizeHost(raw: String): String {
            var host = raw.trim().lowercase(Locale.US)
            if (host.startsWith("[")) {
                host = host.removePrefix("[").substringBefore("]")
            } else {
                host = host.substringBefore(':')
            }
            host = host.removeSuffix(".")
            return host.ifBlank { "localhost" }
        }

        fun toPem(der: ByteArray): String {
            val body = Base64.getMimeEncoder(64, "\n".toByteArray(Charsets.US_ASCII))
                .encodeToString(der)
            return "-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----\n"
        }
    }
}
