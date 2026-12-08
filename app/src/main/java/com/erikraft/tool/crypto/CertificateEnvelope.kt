package com.erikraft.tool.crypto

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Locale

/**
 * Appends a small, self-describing certificate envelope to the end of any file.
 *
 * Layout (byte-oriented, appended after the original payload):
 *
 * ```
 * <original bytes>
 * \n%%ERIKRAFT-CERT-ENVELOPE v1%%\n
 * <base64 of a line-oriented header that carries the PEM certificate>
 * \n%%ERIKRAFT-CERT-ENVELOPE-END%%\n
 * ```
 *
 * The trailing block is invisible to most consumers: PDF readers stop at `%%EOF`, text parsers
 * ignore extra lines, and ZIP/APK readers use the central directory. The header records the
 * SHA-256 of the payload so [read] can report whether the body was modified after sealing.
 *
 * This is a metadata/container lab. It does not and cannot defeat Android APK signature
 * verification or a PKI trust decision — sealing a modified APK still invalidates its v1/v2/v3
 * signature. "Bypass" only re-seals this envelope so its own integrity check accepts a modified
 * body, which is exactly what an analyst needs when iterating on a document.
 */
object CertificateEnvelope {

    private const val MAGIC = "ERIKRAFT-CERT-ENVELOPE"
    private val BEGIN = "\n%%$MAGIC v1%%\n".toByteArray(Charsets.US_ASCII)
    private val END = "\n%%$MAGIC-END%%\n".toByteArray(Charsets.US_ASCII)
    private const val VERSION = "1"

    data class Sealed(
        val bytes: ByteArray,
        val info: Info,
    )

    data class Info(
        val subject: String,
        val issuer: String,
        val serial: String,
        val notBefore: String,
        val notAfter: String,
        val certificateSha256: String,
        val payloadSha256: String,
        val payloadSize: Long,
        val sealedAt: Long,
        val bypass: Boolean,
        val certificatePem: String,
        val payloadMatches: Boolean,
    )

    fun seal(payload: ByteArray, certificatePem: String, bypass: Boolean = false): Sealed {
        val certificate = parseCertificate(certificatePem.toByteArray(Charsets.US_ASCII))
            ?: throw IllegalArgumentException("Certificado X.509 inválido.")
        val payloadHash = sha256Hex(payload)
        val header = buildString {
            appendLine("v=$VERSION")
            appendLine("subject=${b64(certificate.subjectX500Principal.name)}")
            appendLine("issuer=${b64(certificate.issuerX500Principal.name)}")
            appendLine("serial=${certificate.serialNumber.toString(16).uppercase(Locale.US)}")
            appendLine("notBefore=${b64(certificate.notBefore.toInstant().toString())}")
            appendLine("notAfter=${b64(certificate.notAfter.toInstant().toString())}")
            appendLine("certificateSha256=${sha256Hex(certificate.encoded)}")
            appendLine("certificatePem=${b64(certificatePem.trim())}")
            appendLine("payloadSha256=$payloadHash")
            appendLine("payloadSize=${payload.size}")
            appendLine("sealedAt=${System.currentTimeMillis()}")
            append("bypass=$bypass")
        }
        val header64 = b64(header).toByteArray(Charsets.US_ASCII)
        val output = payload + BEGIN + header64 + END
        val parsed = parseHeader(header)
            ?: throw IllegalStateException("Falha ao montar o envelope do certificado.")
        return Sealed(output, infoOf(parsed, payload, certificate))
    }

    /** Returns the parsed envelope, or null when the file carries no envelope. */
    fun read(data: ByteArray): Info? = runCatching {
        val parsed = locate(data) ?: return@runCatching null
        val header = parseHeader(unb64(String(parsed.header, Charsets.US_ASCII)))
            ?: return@runCatching null
        val pem = header["certificatePem"]?.let(::unb64) ?: return@runCatching null
        val certificate = parseCertificate(pem.toByteArray(Charsets.US_ASCII)) ?: return@runCatching null
        infoOf(header, parsed.payload, certificate)
    }.getOrNull()

    /** Removes the trailing envelope, returning the original payload bytes. */
    fun strip(data: ByteArray): ByteArray {
        val parsed = locate(data) ?: throw IllegalArgumentException("Nenhum envelope de certificado encontrado.")
        return parsed.payload
    }

    /**
     * Re-seals a modified file. When an envelope already exists the embedded certificate is
     * reused; otherwise [certificatePem] is required. The result carries `bypass = true` and a
     * fresh payload digest, so the envelope integrity check accepts the edited body.
     */
    fun bypass(data: ByteArray, certificatePem: String? = null): Sealed {
        val existing = locate(data)
        val pem = when {
            !certificatePem.isNullOrBlank() -> certificatePem
            existing != null -> {
                val embedded = runCatching {
                    val header = parseHeader(unb64(String(existing.header, Charsets.US_ASCII)))
                        ?: return@runCatching null
                    header["certificatePem"]?.let(::unb64)
                }.getOrNull()
                embedded?.takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("O envelope existente não traz o certificado.")
            }
            else -> throw IllegalArgumentException("Envie um certificado para selar este arquivo.")
        }
        val payload = existing?.payload ?: data
        return seal(payload, pem, bypass = true)
    }

    /** Extracts the certificate PEM from a .crt/.pem/.der file, or null when unreadable. */
    fun extractPem(certificateBytes: ByteArray): String? {
        val certificate = parseCertificate(certificateBytes) ?: return null
        val encoded = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(certificate.encoded)
        return buildString {
            appendLine("-----BEGIN CERTIFICATE-----")
            appendLine(encoded)
            append("-----END CERTIFICATE-----")
        }
    }

    fun describePem(certificatePem: String): String? {
        val certificate = parseCertificate(certificatePem.toByteArray(Charsets.US_ASCII)) ?: return null
        return "${certificate.subjectX500Principal.name} · até ${certificate.notAfter.toInstant()}"
    }

    private class Located(val payload: ByteArray, val header: ByteArray)

    private fun locate(data: ByteArray): Located? {
        if (data.size < BEGIN.size + END.size) return null
        if (!endsWith(data, END)) return null
        val headerEnd = data.size - END.size
        val beginIndex = lastIndexOf(data, BEGIN, headerEnd)
        if (beginIndex < 0) return null
        val headerStart = beginIndex + BEGIN.size
        if (headerEnd < headerStart) return null
        return Located(data.copyOfRange(0, beginIndex), data.copyOfRange(headerStart, headerEnd))
    }

    private fun infoOf(header: Map<String, String>, payload: ByteArray, certificate: X509Certificate): Info {
        val expected = header["payloadSha256"].orEmpty()
        val actual = sha256Hex(payload)
        // Identity fields always come from the parsed certificate, never from the header: a
        // tampered envelope must not be able to claim a different subject or fingerprint.
        return Info(
            subject = certificate.subjectX500Principal.name,
            issuer = certificate.issuerX500Principal.name,
            serial = certificate.serialNumber.toString(16).uppercase(Locale.US),
            notBefore = certificate.notBefore.toInstant().toString(),
            notAfter = certificate.notAfter.toInstant().toString(),
            certificateSha256 = sha256Hex(certificate.encoded),
            payloadSha256 = actual,
            payloadSize = payload.size.toLong(),
            sealedAt = header["sealedAt"]?.toLongOrNull() ?: 0L,
            bypass = header["bypass"]?.toBooleanStrictOrNull() ?: false,
            certificatePem = header["certificatePem"]
                ?.let { runCatching { unb64(it) }.getOrNull() }
                .orEmpty(),
            payloadMatches = expected.isNotBlank() && expected.equals(actual, ignoreCase = true),
        )
    }

    private fun parseHeader(text: String): Map<String, String>? {
        if (text.isBlank()) return null
        val result = LinkedHashMap<String, String>()
        text.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val index = line.indexOf('=')
            if (index <= 0) return@forEach
            result[line.substring(0, index)] = line.substring(index + 1)
        }
        return result.takeIf { it["v"] == VERSION && it.containsKey("certificatePem") }
    }

    private fun parseCertificate(bytes: ByteArray): X509Certificate? = runCatching {
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
    }.getOrNull()

    private fun b64(value: String): String =
        Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun unb64(value: String): String =
        String(Base64.getDecoder().decode(value), Charsets.UTF_8)

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { String.format(Locale.US, "%02x", it) }

    private fun endsWith(data: ByteArray, suffix: ByteArray): Boolean {
        if (suffix.size > data.size) return false
        val offset = data.size - suffix.size
        for (i in suffix.indices) if (data[offset + i] != suffix[i]) return false
        return true
    }

    private fun lastIndexOf(data: ByteArray, needle: ByteArray, before: Int): Int {
        var i = before - needle.size
        while (i >= 0) {
            var match = true
            for (j in needle.indices) {
                if (data[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) return i
            i--
        }
        return -1
    }
}
