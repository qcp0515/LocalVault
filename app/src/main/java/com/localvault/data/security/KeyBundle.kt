package com.localvault.data.security

import java.io.Closeable

/** Owned by one vault session. Never expose through UI state or data-class toString(). */
class KeyBundle(val databaseKey: ByteArray, val fieldKey: ByteArray) : Closeable {
    init { require(databaseKey.size == 32 && fieldKey.size == 32) }
    fun encode(): ByteArray = databaseKey + fieldKey
    override fun close() {
        databaseKey.fill(0)
        fieldKey.fill(0)
    }
    override fun toString(): String = "KeyBundle(REDACTED)"

    companion object {
        fun generate() = KeyBundle(AesGcm.randomBytes(32), AesGcm.randomBytes(32))
        fun decode(bytes: ByteArray): KeyBundle {
            require(bytes.size == 64) { "Invalid key bundle" }
            return KeyBundle(bytes.copyOfRange(0, 32), bytes.copyOfRange(32, 64))
        }
    }
}
