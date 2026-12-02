package com.localvault.data.security

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.AEADBadTagException

class FieldCipherTest {
    @Test fun ciphertextCannotBeMovedToAnotherEntry() {
        val cipher = FieldCipher(AesGcm())
        val key = AesGcm.randomBytes(32)
        val id = "00000000-0000-0000-0000-000000000001"
        val other = "00000000-0000-0000-0000-000000000002"
        val secret = "synthetic password".toByteArray()
        val encrypted = cipher.encrypt(key, id, secret)
        assertArrayEquals(secret, cipher.decrypt(key, id, encrypted))
        assertThrows(AEADBadTagException::class.java) { cipher.decrypt(key, other, encrypted) }
    }
}
