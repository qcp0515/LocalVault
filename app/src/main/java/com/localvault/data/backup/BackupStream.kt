package com.localvault.data.backup

import com.localvault.data.security.AesGcm
import com.localvault.data.security.PinKdf
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * v2 on disk: fixed header + per-export salt, then length-prefixed AES-GCM envelopes.
 * Every envelope binds the record position; the encrypted END record and strict EOF
 * distinguish a complete archive from a prefix. KDF parameters are fixed by version.
 */
internal object BackupStream {
    val header: ByteArray get() = "LocalVault/2\n".toByteArray()
    private const val MAX_FRAME = 1024 * 1024
    private val aes = AesGcm()
    private val kdf = PinKdf()

    private fun associatedData(position: Long) =
        "localvault/backup/v2/PBKDF2-HMAC-SHA256/${PinKdf.ITERATIONS}/$position".toByteArray()

    private fun key(passphrase: CharArray, salt: ByteArray): ByteArray {
        try {
            require(passphrase.size in 12..64)
            return kdf.derive(passphrase, salt)
        } finally { passphrase.fill('\u0000') }
    }

    class Writer(output: OutputStream, passphrase: CharArray) : AutoCloseable {
        private val stream = DataOutputStream(output)
        private val salt = AesGcm.randomBytes(PinKdf.SALT_SIZE)
        private val secret = key(passphrase, salt)
        private var index = 0L
        init {
            try {
                stream.write(header)
                stream.write(salt)
            } catch (failure: Throwable) {
                close()
                throw failure
            }
        }

        fun frame(plain: ByteArray) {
            try {
                require(plain.size in 1..MAX_FRAME)
                val envelope = aes.encrypt(secret, plain, associatedData(index++))
                stream.writeInt(envelope.size)
                stream.write(envelope)
            } finally { plain.fill(0) }
        }

        override fun close() { secret.fill(0) }
    }

    class Reader(input: InputStream, passphrase: CharArray) : AutoCloseable {
        private val stream = DataInputStream(input)
        private val secret: ByteArray
        private var index = 0L
        init {
            try {
                val prefix = ByteArray(header.size)
                stream.readFully(prefix)
                require(prefix.contentEquals(header))
                val salt = ByteArray(PinKdf.SALT_SIZE)
                stream.readFully(salt)
                secret = key(passphrase, salt)
            } finally { passphrase.fill('\u0000') }
        }

        fun frame(): ByteArray {
            val size = stream.readInt()
            require(size in 30..MAX_FRAME + 29)
            val encrypted = ByteArray(size)
            stream.readFully(encrypted)
            return aes.decrypt(secret, encrypted, associatedData(index++))
        }

        fun requireEof() { require(stream.read() == -1) }
        override fun close() { secret.fill(0) }
    }
}
