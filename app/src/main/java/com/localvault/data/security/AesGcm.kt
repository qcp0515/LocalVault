package com.localvault.data.security

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject

/** Version (1) | nonce (12) | ciphertext + authentication tag (16). */
class AesGcm @Inject constructor() {
    fun encrypt(key: ByteArray, plaintext: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == 32)
        return encrypt(SecretKeySpec(key, "AES"), plaintext, aad)
    }

    fun decrypt(key: ByteArray, envelope: ByteArray, aad: ByteArray): ByteArray {
        require(key.size == 32)
        return decrypt(SecretKeySpec(key, "AES"), envelope, aad)
    }

    fun encrypt(key: SecretKey, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        // Let the provider generate the IV; Android Keystore forbids caller IVs on encryption.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == NONCE_SIZE)
        cipher.updateAAD(aad)
        return byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(plaintext)
    }

    fun decrypt(key: SecretKey, envelope: ByteArray, aad: ByteArray): ByteArray {
        require(envelope.size in MIN_SIZE..MAX_SIZE) { "Invalid ciphertext size" }
        require(envelope[0] == VERSION) { "Unsupported ciphertext version" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, envelope, 1, NONCE_SIZE))
        cipher.updateAAD(aad)
        return cipher.doFinal(envelope, 1 + NONCE_SIZE, envelope.size - 1 - NONCE_SIZE)
    }

    companion object {
        private const val VERSION: Byte = 1
        private const val NONCE_SIZE = 12
        private const val MIN_SIZE = 1 + NONCE_SIZE + 16
        private const val MAX_SIZE = 2 * 1024 * 1024
        fun randomBytes(size: Int): ByteArray = ByteArray(size).also(SecureRandom()::nextBytes)
    }
}
