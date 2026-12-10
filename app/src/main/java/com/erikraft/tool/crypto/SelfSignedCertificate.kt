package com.erikraft.tool.crypto

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date

internal data class GeneratedIdentity(
    val certificate: X509Certificate,
    val certificateDer: ByteArray,
    val privateKey: PrivateKey,
    val publicKey: PublicKey,
    val privateKeyDer: ByteArray,
)

/**
 * Builds a self-signed X.509 v3 certificate. The certificate is intentionally marked as a
 * CA with signing rights so it can be used as a local trust anchor, and carries
 * serverAuth/clientAuth extended key usage for TLS testing.
 */
internal object SelfSignedCertificate {
    private const val OID_SHA256_RSA = "1.2.840.113549.1.1.11"
    private const val OID_BASIC_CONSTRAINTS = "2.5.29.19"
    private const val OID_KEY_USAGE = "2.5.29.15"
    private const val OID_EXT_KEY_USAGE = "2.5.29.37"
    private const val OID_SERVER_AUTH = "1.3.6.1.5.5.7.3.1"
    private const val OID_CLIENT_AUTH = "1.3.6.1.5.5.7.3.2"

    fun generate(request: CertificateRequest): GeneratedIdentity {
        val errors = request.validationErrors()
        require(errors.isEmpty()) { errors.joinToString(" ") }
        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(request.keySize)
        }.generateKeyPair()
        return sign(request, keyPair.private, keyPair.public, keyPair.private.encoded)
    }

    /**
     * Re-issues a certificate for an already existing key pair. Used by the certificate
     * modifier: the subject/validity change, but the private key (and therefore the key
     * material) is preserved so the new certificate still matches the original identity.
     */
    fun generateWithKey(request: CertificateRequest, privateKey: PrivateKey, publicKey: PublicKey): GeneratedIdentity {
        val errors = request.validationErrors()
        require(errors.isEmpty()) { errors.joinToString(" ") }
        return sign(request, privateKey, publicKey, privateKey.encoded)
    }

    private fun sign(
        request: CertificateRequest,
        privateKey: PrivateKey,
        publicKey: PublicKey,
        privateKeyDer: ByteArray,
    ): GeneratedIdentity {
        val now = System.currentTimeMillis()
        val notBefore = java.util.Date(request.notBeforeMillis ?: (now - 60_000L))
        val notAfter = java.util.Date(
            request.notAfterMillis ?: (notBefore.time + request.validityDays.toLong() * 86_400_000L),
        )
        val serial = BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE)
        val signatureAlgorithm = Der.sequence(Der.oid(OID_SHA256_RSA), Der.nullValue())
        val name = buildName(request)

        val extensions = Der.explicit(
            3,
            Der.sequence(
                extension(OID_BASIC_CONSTRAINTS, true, Der.sequence(Der.boolean(true))),
                extension(
                    OID_KEY_USAGE,
                    true,
                    Der.bitString(byteArrayOf(0x86.toByte()), unusedBits = 1),
                ),
                extension(
                    OID_EXT_KEY_USAGE,
                    false,
                    Der.sequence(Der.oid(OID_SERVER_AUTH), Der.oid(OID_CLIENT_AUTH)),
                ),
            ),
        )

        val tbsCertificate = Der.sequence(
            Der.explicit(0, Der.integer(2L)),
            Der.integer(serial),
            signatureAlgorithm,
            name,
            Der.sequence(Der.utcTime(notBefore), Der.utcTime(notAfter)),
            name,
            publicKey.encoded,
            extensions,
        )

        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(privateKey)
            update(tbsCertificate)
            sign()
        }
        val certificateDer = Der.sequence(
            tbsCertificate,
            signatureAlgorithm,
            Der.bitString(signature),
        )
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certificateDer)) as X509Certificate

        return GeneratedIdentity(
            certificate = certificate,
            certificateDer = certificateDer,
            privateKey = privateKey,
            publicKey = publicKey,
            privateKeyDer = privateKeyDer,
        )
    }

    private fun buildName(request: CertificateRequest): ByteArray {
        val parts = ArrayList<ByteArray>()
        if (request.country.isNotBlank()) {
            parts += rdn("2.5.4.6", Der.printable(request.country.uppercase()))
        }
        if (request.organization.isNotBlank()) {
            parts += rdn("2.5.4.10", Der.utf8(request.organization))
        }
        if (request.organizationalUnit.isNotBlank()) {
            parts += rdn("2.5.4.11", Der.utf8(request.organizationalUnit))
        }
        parts += rdn("2.5.4.3", Der.utf8(request.commonName))
        return Der.sequence(*parts.toTypedArray())
    }

    private fun rdn(oid: String, value: ByteArray): ByteArray =
        Der.set(Der.sequence(Der.oid(oid), value))

    private fun extension(oid: String, critical: Boolean, value: ByteArray): ByteArray =
        if (critical) {
            Der.sequence(Der.oid(oid), Der.boolean(true), Der.octetString(value))
        } else {
            Der.sequence(Der.oid(oid), Der.octetString(value))
        }
}
