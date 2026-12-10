package com.erikraft.tool.crypto

import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Locale

/**
 * Loads a PKCS#12 identity (.p12/.pfx) and re-issues its certificate with modified subject
 * and validity fields, signing the new certificate with the identity's own private key.
 *
 * This is a real modifier, not a metadata overlay: the output certificate carries the new
 * subject and dates, a fresh serial number, and a signature that verifies against the
 * preserved public key. Because it is still self-signed, operating systems do not trust it
 * unless the user installs it as a local trust anchor.
 */
internal object CertificateModifier {

    internal data class LoadedIdentity(
        val certificate: X509Certificate,
        val privateKey: PrivateKey,
        val alias: String,
    )

    fun loadPkcs12(bytes: ByteArray, password: CharArray): LoadedIdentity {
        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(ByteArrayInputStream(bytes), password)
        val alias = keyStore.aliases().toList().firstOrNull { keyStore.isKeyEntry(it) }
            ?: throw IllegalArgumentException("O arquivo não contém uma chave privada.")
        val key = keyStore.getKey(alias, password) as? PrivateKey
            ?: throw IllegalArgumentException("Não foi possível ler a chave privada.")
        val certificate = keyStore.getCertificate(alias) as? X509Certificate
            ?: throw IllegalArgumentException("Não foi possível ler o certificado.")
        return LoadedIdentity(certificate, key, alias)
    }

    /**
     * Produces a new identity whose certificate uses [request] but whose key material is the
     * same as [loaded].
     */
    fun reissue(loaded: LoadedIdentity, request: CertificateRequest): GeneratedIdentity {
        val publicKey = loaded.certificate.publicKey
        return SelfSignedCertificate.generateWithKey(request, loaded.privateKey, publicKey)
    }

    fun describe(certificate: X509Certificate): String = buildString {
        appendLine("Titular: ${certificate.subjectX500Principal.name}")
        appendLine("Emissor: ${certificate.issuerX500Principal.name}")
        appendLine("Série: ${certificate.serialNumber.toString(16).uppercase(Locale.US)}")
        appendLine("Válido de: ${certificate.notBefore.toInstant()}")
        append("Válido até: ${certificate.notAfter.toInstant()}")
    }
}
