package com.erikraft.tool.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * PKCS#8 encryption using the standard PKCS#5 v2.0 PBES2 scheme
 * (PBKDF2-HMAC-SHA256 + AES-256-CBC). The result is a DER
 * `EncryptedPrivateKeyInfo`, wrapped by the caller as an
 * `-----BEGIN ENCRYPTED PRIVATE KEY-----` PEM block.
 */
internal object Pkcs8Encryption {
    private const val ITERATIONS = 100_000
    private const val KEY_BITS = 256
    private const val KEY_BYTES = KEY_BITS / 8
    private const val OID_PBES2 = "1.2.840.113549.1.5.13"
    private const val OID_PBKDF2 = "1.2.840.113549.1.5.12"
    private const val OID_HMAC_SHA256 = "1.2.840.113549.2.9"
    private const val OID_AES_256_CBC = "2.16.840.1.101.3.4.1.42"

    internal data class Payload(
        val der: ByteArray,
        val salt: ByteArray,
        val iterations: Int,
        val iv: ByteArray,
        val cipherText: ByteArray,
    )

    fun encrypt(pkcs8: ByteArray, password: CharArray): ByteArray =
        encryptPayload(pkcs8, password).der

    internal fun encryptPayload(pkcs8: ByteArray, password: CharArray): Payload {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(16).also(random::nextBytes)
        val key = deriveKey(password, salt, ITERATIONS)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val cipherText = cipher.doFinal(pkcs8)

        val kdf = Der.sequence(
            Der.oid(OID_PBKDF2),
            Der.sequence(
                Der.octetString(salt),
                Der.integer(ITERATIONS.toLong()),
                Der.integer(KEY_BYTES.toLong()),
                Der.sequence(Der.oid(OID_HMAC_SHA256), Der.nullValue()),
            ),
        )
        val scheme = Der.sequence(
            Der.oid(OID_AES_256_CBC),
            Der.octetString(iv),
        )
        val algorithm = Der.sequence(
            Der.oid(OID_PBES2),
            Der.sequence(kdf, scheme),
        )
        val der = Der.sequence(algorithm, Der.octetString(cipherText))
        return Payload(der, salt, ITERATIONS, iv, cipherText)
    }

    internal fun decryptPayload(payload: Payload, password: CharArray): ByteArray {
        val key = deriveKey(password, payload.salt, payload.iterations)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(payload.iv))
        return cipher.doFinal(payload.cipherText)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        return factory.generateSecret(spec).encoded
    }
}
