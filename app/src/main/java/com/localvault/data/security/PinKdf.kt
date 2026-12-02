package com.localvault.data.security

import com.localvault.domain.security.PinPolicy

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject

class PinKdf @Inject constructor() {
    fun derive(pin: CharArray, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        require(pin.size in PinPolicy.MIN_LENGTH..PinPolicy.MAX_LENGTH) { "Invalid credential length" }
        require(salt.size == SALT_SIZE)
        require(iterations in ITERATIONS..MAX_ITERATIONS) { "Invalid KDF cost" }
        val spec = PBEKeySpec(pin, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun verify(pin: CharArray, salt: ByteArray, expected: ByteArray, iterations: Int): Boolean {
        require(expected.size == 32)
        val actual = derive(pin, salt, iterations)
        return try { MessageDigest.isEqual(expected, actual) } finally { actual.fill(0) }
    }

    companion object {
        const val ITERATIONS = 600_000
        const val MAX_ITERATIONS = 2_000_000
        const val SALT_SIZE = 16
    }
}
