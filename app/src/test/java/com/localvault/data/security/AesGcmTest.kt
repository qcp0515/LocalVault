package com.localvault.data.security

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.AEADBadTagException

class AesGcmTest {
    private val aes = AesGcm()
    private val key = ByteArray(32) { it.toByte() }
    private val aad = "entry/one/password/v1".toByteArray()

    @Test fun roundTripUnicodeAndEmptyContent() {
        for (plain in listOf(byteArrayOf(), "密码 π 🔒\u0000".toByteArray())) {
            assertArrayEquals(plain, aes.decrypt(key, aes.encrypt(key, plain, aad), aad))
        }
    }

    @Test fun decryptsIndependentNistAes256GcmVector() {
        // NIST-style all-zero key/IV, one all-zero block, empty AAD.
        val ciphertextAndTag = hex("cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919")
        assertArrayEquals(ByteArray(16),
            aes.decrypt(ByteArray(32), byteArrayOf(1) + ByteArray(12) + ciphertextAndTag, byteArrayOf()))
    }

    @Test fun wrongKeyAadAndTamperingAreRejected() {
        val encrypted = aes.encrypt(key, "secret".toByteArray(), aad)
        assertThrows(AEADBadTagException::class.java) {
            aes.decrypt(ByteArray(32) { 7 }, encrypted, aad)
        }
        assertThrows(AEADBadTagException::class.java) {
            aes.decrypt(key, encrypted, "entry/two/password/v1".toByteArray())
        }
        for (index in listOf(1, 13, encrypted.lastIndex)) {
            val changed = encrypted.clone().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertThrows(AEADBadTagException::class.java) { aes.decrypt(key, changed, aad) }
        }
    }

    @Test fun encryptionUsesFreshNonces() {
        val nonces = (1..100).map {
            aes.encrypt(key, "same".toByteArray(), aad).copyOfRange(1, 13).toList()
        }
        assertEquals(100, nonces.toSet().size)
    }

    @Test fun invalidFramingIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { aes.decrypt(key, ByteArray(20), aad) }
        assertThrows(IllegalArgumentException::class.java) { aes.decrypt(key, ByteArray(40), aad) }
        assertThrows(IllegalArgumentException::class.java) { aes.encrypt(ByteArray(16), byteArrayOf(), aad) }
    }

    private fun hex(value: String): ByteArray = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
