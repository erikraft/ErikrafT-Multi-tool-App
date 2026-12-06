package com.erikraft.tool.crypto

import java.security.KeyPairGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Pkcs8EncryptionTest {
    @Test
    fun encryptsAndDecryptsAPrivateKey() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
            .generateKeyPair()
        val pkcs8 = keyPair.private.encoded
        val password = "s3cret".toCharArray()

        val payload = Pkcs8Encryption.encryptPayload(pkcs8, password)
        assertTrue(payload.der.isNotEmpty())
        assertFalse(payload.cipherText.contentEquals(pkcs8))
        assertArrayEquals(pkcs8, Pkcs8Encryption.decryptPayload(payload, password))
    }

    @Test
    fun wrongPasswordDoesNotProduceTheSameKey() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
            .generateKeyPair()
        val payload = Pkcs8Encryption.encryptPayload(keyPair.private.encoded, "right".toCharArray())
        val decrypted = runCatching {
            Pkcs8Encryption.decryptPayload(payload, "wrong".toCharArray())
        }
        assertTrue(decrypted.isFailure || !decrypted.getOrThrow().contentEquals(keyPair.private.encoded))
    }
}
