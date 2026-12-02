package com.localvault.data.security

import com.localvault.domain.security.PinPolicy
import com.localvault.domain.security.RetryPolicy
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

class WrongPinException(val retryAfterMillis: Long) : Exception("PIN verification failed")
class PinCooldownException(val remainingMillis: Long) : Exception("PIN verification temporarily delayed")
class InvalidPinException : Exception("PIN does not meet policy")

/** All calls are serialized by VaultSession, run on IO, and consume/wipe the supplied PIN. */
@Singleton
class VaultCredentials @Inject constructor(
    private val store: MetadataStore,
    private val protector: DeviceKeyProtector,
    private val kdf: PinKdf,
    private val aes: AesGcm,
) {
    fun isInitialized(): Boolean = store.exists()

    fun isDatabaseReady(): Boolean = load().use { it.databaseReady }

    fun markDatabaseReady() = load().use {
        if (!it.databaseReady) {
            it.databaseReady = true
            persist(it)
        }
    }

    fun create(pin: CharArray): KeyBundle {
        try {
            check(!store.exists()) { "Vault already exists" }
            if (!PinPolicy.isAcceptable(pin)) throw InvalidPinException()
            val keys = KeyBundle.generate()
            try {
                recordFor(pin, keys).use { persist(it, newKey = true) }
                return keys
            } catch (failure: Throwable) {
                keys.close()
                throw failure
            }
        } finally { pin.fill('\u0000') }
    }

    fun unlock(pin: CharArray, now: Long = System.currentTimeMillis()): KeyBundle {
        try {
            return load().use { record ->
                val remaining = RetryPolicy.remainingMillis(record.failures, record.failedAt, now)
                if (remaining > 0) throw PinCooldownException(remaining)
                if (!PinPolicy.isNumeric(pin)) rejectPin(record, now)
                val legacy = record.version == 1
                if (legacy && !kdf.verify(pin, record.verificationSalt, record.verifier, record.iterations)) {
                    rejectPin(record, now)
                }
                val wrappingKey = kdf.derive(pin, record.wrappingSalt, record.iterations)
                val raw = try {
                    val verifier = verifierFor(wrappingKey, record.verificationSalt)
                    try {
                        if (legacy) verifier.copyInto(record.verifier)
                        else if (!MessageDigest.isEqual(verifier, record.verifier)) rejectPin(record, now)
                    } finally { verifier.fill(0) }
                    aes.decrypt(wrappingKey, record.wrappedKeys, PIN_AAD)
                } finally { wrappingKey.fill(0) }
                val keys = try { KeyBundle.decode(raw) } finally { raw.fill(0) }
                try {
                    if (legacy || record.failures != 0) {
                        record.version = 2
                        record.failures = 0
                        record.failedAt = 0
                        persist(record)
                    }
                    keys
                } catch (failure: Throwable) {
                    keys.close()
                    throw failure
                }
            }
        } finally { pin.fill('\u0000') }
    }

    private fun rejectPin(record: CredentialRecord, now: Long): Nothing {
        record.failures = (record.failures + 1).coerceAtMost(1000)
        record.failedAt = now
        persist(record)
        throw WrongPinException(RetryPolicy.delayMillis(record.failures))
    }

    // A domain-separated hash of the high-cost derived key is sufficient
    // for constant-time PIN verification. The hash cannot unwrap the key bundle.
    private fun verifierFor(key: ByteArray, salt: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").run {
            update("localvault/pin-verifier/v2".toByteArray(Charsets.US_ASCII))
            update(salt)
            digest(key)
        }

    fun changePin(oldPin: CharArray, newPin: CharArray) {
        try {
            if (!PinPolicy.isAcceptable(newPin)) throw InvalidPinException()
            unlock(oldPin).use { keys ->
                val ready = isDatabaseReady()
                recordFor(newPin, keys).use {
                    it.databaseReady = ready
                    persist(it)
                }
            }
        } finally {
            oldPin.fill('\u0000')
            newPin.fill('\u0000')
        }
    }

    private fun recordFor(pin: CharArray, keys: KeyBundle): CredentialRecord {
        val verificationSalt = AesGcm.randomBytes(16)
        val wrappingSalt = AesGcm.randomBytes(16)
        val wrappingKey = kdf.derive(pin, wrappingSalt)
        val verifier = verifierFor(wrappingKey, verificationSalt)
        val raw = keys.encode()
        return try {
            CredentialRecord(2, PinKdf.ITERATIONS, verificationSalt, verifier, wrappingSalt,
                aes.encrypt(wrappingKey, raw, PIN_AAD))
        } catch (failure: Throwable) {
            verifier.fill(0)
            throw failure
        } finally {
            wrappingKey.fill(0)
            raw.fill(0)
        }
    }

    private fun load(): CredentialRecord {
        val raw = protector.open(store.read())
        return try { CredentialRecord.decode(raw) } finally { raw.fill(0) }
    }

    private fun persist(record: CredentialRecord, newKey: Boolean = false) {
        val raw = record.encode()
        try {
            store.write(if (newKey) protector.sealNew(raw) else protector.sealExisting(raw))
        } finally { raw.fill(0) }
    }

    companion object {
        private val PIN_AAD = "localvault/pin-key-bundle/v1".toByteArray(Charsets.UTF_8)
    }
}
