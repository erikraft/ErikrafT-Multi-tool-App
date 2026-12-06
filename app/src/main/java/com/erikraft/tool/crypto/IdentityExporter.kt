package com.erikraft.tool.crypto

import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.Certificate
import java.util.Base64
import java.util.Locale

internal data class ExportedIdentity(
    val certificatePem: ByteArray,
    val privateKeyPem: ByteArray,
    val pkcs12: ByteArray,
    val readme: String,
    val passwordProtected: Boolean,
)

/**
 * Serialises a generated identity into the four files the UI offers:
 * certificate PEM, private key PEM (optionally PBES2-encrypted), PKCS#12 bundle and a
 * human-readable README.
 */
internal object IdentityExporter {
    fun export(
        identity: GeneratedIdentity,
        request: CertificateRequest,
        password: CharArray?,
    ): ExportedIdentity {
        val protected = password != null && password.isNotEmpty()
        val certificatePem = pem("CERTIFICATE", identity.certificateDer)
        val privateKeyPem = if (protected) {
            pem("ENCRYPTED PRIVATE KEY", Pkcs8Encryption.encrypt(identity.privateKeyDer, password!!))
        } else {
            pem("PRIVATE KEY", identity.privateKeyDer)
        }
        val pkcs12 = buildPkcs12(identity, if (protected) password else null)
        return ExportedIdentity(
            certificatePem = certificatePem,
            privateKeyPem = privateKeyPem,
            pkcs12 = pkcs12,
            readme = buildReadme(identity, request, protected),
            passwordProtected = protected,
        )
    }

    private fun buildPkcs12(identity: GeneratedIdentity, password: CharArray?): ByteArray {
        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)
        val chain = arrayOf<Certificate>(identity.certificate)
        keyStore.setKeyEntry(
            "erikraft-self-signed",
            identity.privateKey,
            password ?: charArrayOf(),
            chain,
        )
        val out = ByteArrayOutputStream()
        keyStore.store(out, password ?: charArrayOf())
        return out.toByteArray()
    }

    private fun buildReadme(
        identity: GeneratedIdentity,
        request: CertificateRequest,
        protected: Boolean,
    ): String {
        val certificate = identity.certificate
        val fingerprint = MessageDigest.getInstance("SHA-256")
            .digest(identity.certificateDer)
            .joinToString(":") { String.format(Locale.US, "%02X", it) }
        return buildString {
            appendLine("ErikrafT Multi-tool - self-signed certificate")
            appendLine("=============================================")
            appendLine()
            appendLine("Files in this folder")
            appendLine("--------------------")
            appendLine("certificate.crt  X.509 certificate (PEM)")
            appendLine("private.key      Private key (PKCS#8 PEM)")
            appendLine("identity.p12     PKCS#12 bundle containing the key and certificate")
            appendLine("README.txt       This file")
            appendLine()
            appendLine("Subject")
            appendLine("-------")
            appendLine("CN=${request.commonName}")
            if (request.organization.isNotBlank()) appendLine("O=${request.organization}")
            if (request.organizationalUnit.isNotBlank()) appendLine("OU=${request.organizationalUnit}")
            if (request.country.isNotBlank()) appendLine("C=${request.country.uppercase(Locale.US)}")
            appendLine("Valid from: ${certificate.notBefore}")
            appendLine("Valid to:   ${certificate.notAfter}")
            appendLine("Serial:     ${certificate.serialNumber.toString(16).uppercase(Locale.US)}")
            appendLine("SHA-256:    $fingerprint")
            appendLine()
            appendLine("Password")
            appendLine("--------")
            if (protected) {
                appendLine("The .p12 bundle and private.key file are protected with the password you chose.")
                appendLine("Store the password separately from these files.")
            } else {
                appendLine("No password was set. The .p12 bundle and private.key file are unencrypted.")
                appendLine("Anyone with access to these files can impersonate this certificate.")
            }
            appendLine()
            appendLine("How to use")
            appendLine("----------")
            appendLine("1. Install certificate.crt only on devices you control.")
            appendLine("2. Import identity.p12 into a server, browser or test client that needs both")
            appendLine("   the certificate and its private key.")
            appendLine("3. Never publish private.key or identity.p12.")
            appendLine()
            appendLine("Important")
            appendLine("---------")
            appendLine("This is a self-signed certificate. Browsers and operating systems do not")
            appendLine("trust it by default, and no public certificate authority has validated the")
            appendLine("identity behind it. Use it for local development, labs and device testing.")
            appendLine("For production, request a certificate from a trusted certificate authority.")
            appendLine()
            appendLine("Generated by ErikrafT Multi-tool App.")
        }
    }

    private fun pem(type: String, der: ByteArray): ByteArray {
        val encoded = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)
        return buildString {
            append("-----BEGIN ").append(type).append("-----\n")
            append(encoded).append('\n')
            append("-----END ").append(type).append("-----\n")
        }.toByteArray(Charsets.US_ASCII)
    }
}
