package com.localvault.data.security

import org.junit.Assert.*
import org.junit.Test

class PinKdfTest {
    private val kdf = PinKdf()
    private val pin = "97531864".toCharArray() // Synthetic test input only.
    private val salt = ByteArray(16) { it.toByte() }

    @Test fun matchesIndependentPbkdf2Sha256Vector() {
        // Independently calculated with Python hashlib.pbkdf2_hmac (OpenSSL).
        val expected = "2f318a15bd77a9ebbd477b867d0a87f109eef72df11e121ac8380de53de13d50"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        assertArrayEquals(expected, kdf.derive(pin, salt))
    }

    @Test fun verifiesOnlyMatchingPin() {
        val expected = kdf.derive(pin, salt)
        assertTrue(kdf.verify(pin, salt, expected, PinKdf.ITERATIONS))
        assertFalse(kdf.verify("97531865".toCharArray(), salt, expected, PinKdf.ITERATIONS))
    }

    @Test fun saltChangesOutputAndSameInputsAreStable() {
        val expected = kdf.derive(pin, salt)
        assertArrayEquals(expected, kdf.derive(pin, salt))
        assertFalse(expected.contentEquals(kdf.derive(pin, ByteArray(16) { 42 })))
    }

    @Test fun refusesWeakOrUnboundedParameters() {
        assertThrows(IllegalArgumentException::class.java) { kdf.derive(pin, salt, 1) }
        assertThrows(IllegalArgumentException::class.java) { kdf.derive(pin, salt, Int.MAX_VALUE) }
        assertThrows(IllegalArgumentException::class.java) { kdf.derive(pin, ByteArray(8)) }
    }
}
