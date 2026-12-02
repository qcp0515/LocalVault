package com.localvault.data.security

import java.util.UUID
import javax.inject.Inject

class FieldCipher @Inject constructor(private val aes: AesGcm) {
    fun encrypt(key: ByteArray, id: String, plaintext: ByteArray): ByteArray =
        aes.encrypt(key, plaintext, aad(id))

    fun decrypt(key: ByteArray, id: String, ciphertext: ByteArray): ByteArray =
        aes.decrypt(key, ciphertext, aad(id))

    private fun aad(id: String): ByteArray {
        require(UUID.fromString(id).toString() == id)
        return "localvault/entry/$id/password/v1".toByteArray(Charsets.UTF_8)
    }
}
