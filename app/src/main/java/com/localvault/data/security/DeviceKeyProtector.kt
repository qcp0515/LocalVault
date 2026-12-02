package com.localvault.data.security

/** sealNew is used only at vault creation. open/sealExisting must never recreate a lost key. */
interface DeviceKeyProtector {
    fun sealNew(plaintext: ByteArray): ByteArray
    fun sealExisting(plaintext: ByteArray): ByteArray
    fun open(ciphertext: ByteArray): ByteArray
}

interface MetadataStore {
    fun exists(): Boolean
    fun read(): ByteArray
    fun write(bytes: ByteArray)
}
