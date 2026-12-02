package com.localvault.data.backup

import com.localvault.data.security.AesGcm
import com.localvault.data.security.PinKdf
import org.junit.Assert.*
import org.junit.Test
import javax.crypto.AEADBadTagException

class BackupCipherTest {
    private val cipher = BackupCipher(AesGcm(), PinKdf())
    private fun pass() = "synthetic long backup phrase".toCharArray()

    @Test fun portableRoundTripAndPasswordWiping() {
        val input = pass()
        val plain = """{"entries":[{"password":"test-only"}]}""".toByteArray()
        val encrypted = cipher.encrypt(plain, input)
        assertTrue(input.all { it == '\u0000' })
        // A new instance needs no original device's Keystore.
        assertArrayEquals(plain, BackupCipher(AesGcm(), PinKdf()).decrypt(encrypted, pass()))
    }

    @Test fun wrongPassphraseSaltOrCiphertextCannotAuthenticate() {
        val encrypted = cipher.encrypt("synthetic data".toByteArray(), pass())
        assertThrows(AEADBadTagException::class.java) { cipher.decrypt(encrypted, "wrong long backup phrase".toCharArray()) }
        val badSalt = encrypted.salt.clone().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) { cipher.decrypt(BackupPayload(badSalt, encrypted.ciphertext), pass()) }
        val badData = encrypted.ciphertext.clone().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) { cipher.decrypt(BackupPayload(encrypted.salt, badData), pass()) }
    }

    @Test fun sizeAndPassphraseLimitsFailBeforeExpensiveWork() {
        assertThrows(IllegalArgumentException::class.java) { cipher.encrypt(byteArrayOf(), "short".toCharArray()) }
        assertThrows(IllegalArgumentException::class.java) { cipher.encrypt(ByteArray(BackupCipher.MAX_PLAINTEXT + 1), pass()) }
    }

    @Test fun jsonNestingIsBoundedButEscapedBracketsAreAllowed() {
        JsonLimits.check("""{"value":"\" [ { ] }"}""")
        assertThrows(IllegalArgumentException::class.java) { JsonLimits.check("[".repeat(100) + "]".repeat(100)) }
        assertThrows(IllegalArgumentException::class.java) { JsonLimits.check("""{"unfinished":""") }
    }
}
