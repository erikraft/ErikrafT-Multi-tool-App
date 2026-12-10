package com.erikraft.tool.crypto

import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Extracts X.509 certificates from arbitrary files.
 *
 * This is the "steal from other files" mode: the certificate does not have to be a clean
 * `.crt`. The scanner understands inline PEM blocks (text, HTML, source code), raw DER at any
 * byte offset, PKCS#7 bundles, and APK/JAR/ZIP archives that carry `META-INF / *.RSA|DSA|EC`
 * signature blocks. Only certificates embedded in files the user explicitly picks are read.
 */
object CertificateStealer {

    data class Found(
        val pem: String,
        val subject: String,
        val issuer: String,
        val notAfter: String,
        val source: String,
    )

    private const val MAX_SCAN_BYTES = 64 * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 8 * 1024 * 1024

    fun scan(fileName: String, bytes: ByteArray): List<Found> {
        if (bytes.isEmpty() || bytes.size > MAX_SCAN_BYTES) return emptyList()
        val results = LinkedHashMap<String, Found>()

        fun accept(certificate: X509Certificate, source: String) {
            val pem = toPem(certificate.encoded) ?: return
            val key = certificate.subjectX500Principal.name + "|" + certificate.serialNumber.toString(16)
            results.putIfAbsent(
                key,
                Found(
                    pem = pem,
                    subject = certificate.subjectX500Principal.name,
                    issuer = certificate.issuerX500Principal.name,
                    notAfter = certificate.notAfter.toInstant().toString(),
                    source = source,
                ),
            )
        }

        // 1. Inline PEM blocks, anywhere in the file.
        val text = runCatching { String(bytes, Charsets.ISO_8859_1) }.getOrDefault("")
        Regex("-----BEGIN CERTIFICATE-----[\\s\\S]*?-----END CERTIFICATE-----")
            .findAll(text)
            .forEach { match ->
                parsePem(match.value)?.let { accept(it, "$fileName (bloco PEM)") }
            }

        // 2. The whole file as a certificate or PKCS#7 bundle.
        parseBundle(bytes)?.forEach { accept(it, fileName) }

        // 3. Raw DER starting at any plausible SEQUENCE offset.
        if (results.isEmpty()) {
            var offset = 0
            while (offset < bytes.size - 2 && results.size < 16) {
                if (bytes[offset] == 0x30.toByte()) {
                    parseDerAt(bytes, offset)?.let { accept(it, "$fileName (DER @ $offset)") }
                }
                offset += 1
            }
        }

        // 4. APK/JAR/ZIP signature blocks.
        if (results.isEmpty() && looksLikeZip(bytes)) {
            runCatching {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null && results.size < 16) {
                        val name = entry.name
                        if (!entry.isDirectory && name.startsWith("META-INF/", ignoreCase = true) &&
                            (name.endsWith(".RSA", true) || name.endsWith(".DSA", true) ||
                                name.endsWith(".EC", true) || name.endsWith(".P7B", true) ||
                                name.endsWith(".P7C", true))
                        ) {
                            val data = readBounded(zip, MAX_ENTRY_BYTES)
                            parseBundle(data)?.forEach { accept(it, "$fileName → $name") }
                        }
                        entry = zip.nextEntry
                    }
                }
            }
        }
        return results.values.toList()
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (total < limit) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun parsePem(pem: String): X509Certificate? = runCatching {
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.US_ASCII))) as X509Certificate
    }.getOrNull()

    private fun parseBundle(bytes: ByteArray): List<X509Certificate>? = runCatching {
        CertificateFactory.getInstance("X.509")
            .generateCertificates(ByteArrayInputStream(bytes))
            .filterIsInstance<X509Certificate>()
            .takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun parseDerAt(bytes: ByteArray, offset: Int): X509Certificate? {
        // Parse the DER length header so we hand CertificateFactory exactly one object.
        if (offset + 2 > bytes.size) return null
        val first = bytes[offset + 1].toInt() and 0xFF
        val (headerLength, contentLength) = when {
            first < 0x80 -> 2 to first
            first == 0x80 -> return null
            else -> {
                val count = first and 0x7F
                if (count > 3 || offset + 2 + count > bytes.size) return null
                var length = 0
                for (i in 0 until count) {
                    length = (length shl 8) or (bytes[offset + 2 + i].toInt() and 0xFF)
                }
                (2 + count) to length
            }
        }
        val total = headerLength + contentLength
        if (contentLength <= 0 || total <= 0 || offset + total > bytes.size) return null
        val slice = bytes.copyOfRange(offset, offset + total)
        return runCatching {
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(slice)) as X509Certificate
        }.getOrNull()
    }

    private fun looksLikeZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    private fun toPem(der: ByteArray): String? = runCatching {
        val encoded = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)
        buildString {
            appendLine("-----BEGIN CERTIFICATE-----")
            appendLine(encoded)
            append("-----END CERTIFICATE-----")
        }
    }.getOrNull()

    fun formatDate(epochMillis: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(epochMillis))
}
