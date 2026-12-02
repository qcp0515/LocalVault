package com.localvault.data.backup

import com.localvault.data.security.AesGcm
import com.localvault.data.security.PinKdf
import javax.inject.Inject

class BackupPayload(val salt: ByteArray, val ciphertext: ByteArray)

class BackupCipher @Inject constructor(private val aes: AesGcm, private val kdf: PinKdf) {
    fun encrypt(plaintext: ByteArray, passphrase: CharArray): BackupPayload {
        try {
            require(passphrase.size in 12..64) { "Backup passphrase must contain 12–64 characters" }
            require(plaintext.size <= MAX_PLAINTEXT)
            val salt = AesGcm.randomBytes(16)
            val key = kdf.derive(passphrase, salt)
            return try { BackupPayload(salt, aes.encrypt(key, plaintext, AAD)) } finally { key.fill(0) }
        } finally { passphrase.fill('\u0000') }
    }

    fun decrypt(payload: BackupPayload, passphrase: CharArray): ByteArray {
        try {
            require(passphrase.size in 12..64)
            require(payload.ciphertext.size in 29..MAX_PLAINTEXT + 29)
            val key = kdf.derive(passphrase, payload.salt)
            return try { aes.decrypt(key, payload.ciphertext, AAD) } finally { key.fill(0) }
        } finally { passphrase.fill('\u0000') }
    }

    companion object {
        const val MAX_PLAINTEXT = 1024 * 1024
        private val AAD = "localvault/backup/v1/PBKDF2-HMAC-SHA256/600000".toByteArray()
    }
}
