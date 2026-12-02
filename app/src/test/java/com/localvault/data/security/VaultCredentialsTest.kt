package com.localvault.data.security

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.AEADBadTagException

class VaultCredentialsTest {
    private val aes = AesGcm()
    private val storage = MemoryStore()
    private val protector = TestProtector(aes)
    private fun credentials() = VaultCredentials(storage, protector, PinKdf(), aes)
    private fun pin() = "97531864".toCharArray()

    @Test fun createUnlockAndWipeCallerPin() {
        val input = pin()
        val original = credentials().create(input)
        assertTrue(input.all { it == '\u0000' })
        val supplied = pin()
        credentials().unlock(supplied).use { restored ->
            assertArrayEquals(original.databaseKey, restored.databaseKey)
            assertArrayEquals(original.fieldKey, restored.fieldKey)
        }
        assertTrue(supplied.all { it == '\u0000' })
        original.close()
        assertTrue(original.databaseKey.all { it == 0.toByte() })
    }

    @Test fun wrongPinCannotUnwrapKeys() {
        credentials().create(pin()).close()
        val wrong = "97531865".toCharArray()
        assertThrows(WrongPinException::class.java) { credentials().unlock(wrong) }
        assertTrue(wrong.all { it == '\u0000' })
    }

    @Test fun cooldownSurvivesRecreatingCredentialService() {
        credentials().create(pin()).close()
        val now = 1_000_000L
        repeat(5) {
            assertThrows(WrongPinException::class.java) {
                credentials().unlock("97531865".toCharArray(), now)
            }
        }
        assertThrows(PinCooldownException::class.java) { credentials().unlock(pin(), now + 29_999) }
        assertThrows(PinCooldownException::class.java) { credentials().unlock(pin(), now - 60_000) }
        credentials().unlock(pin(), now + 30_000).close()
    }

    @Test fun changingPinPreservesDataKeysAndReadyState() {
        val oldKeys = credentials().create(pin())
        credentials().markDatabaseReady()
        val replacement = "713862".toCharArray()
        credentials().changePin(pin(), replacement)
        assertTrue(replacement.all { it == '\u0000' })
        assertTrue(credentials().isDatabaseReady())
        assertThrows(WrongPinException::class.java) { credentials().unlock(pin()) }
        credentials().unlock("713862".toCharArray()).use {
            assertArrayEquals(oldKeys.databaseKey, it.databaseKey)
            assertArrayEquals(oldKeys.fieldKey, it.fieldKey)
        }
        oldKeys.close()
    }

    @Test fun corruptMetadataAndLostDeviceKeyFailClosed() {
        credentials().create(pin()).close()
        val intact = storage.value!!.clone()
        storage.value!![20] = (storage.value!![20].toInt() xor 1).toByte()
        assertThrows(AEADBadTagException::class.java) { credentials().unlock(pin()) }
        storage.value = intact
        protector.unavailable = true
        assertThrows(IllegalStateException::class.java) { credentials().unlock(pin()) }
        assertArrayEquals(intact, storage.value)
    }

    @Test fun doesNotOverwriteExistingVault() {
        credentials().create(pin()).close()
        val before = storage.value!!.clone()
        assertThrows(IllegalStateException::class.java) { credentials().create(pin()) }
        assertArrayEquals(before, storage.value)
    }

    @Test fun failedWriteNeverReportsSuccessfulPinChange() {
        credentials().create(pin()).close()
        storage.failWrites = true
        assertThrows(java.io.IOException::class.java) {
            credentials().changePin(pin(), "86420975".toCharArray())
        }
        storage.failWrites = false
        credentials().unlock(pin()).close()
    }

    @Test fun legacyPinUpgradesOnlyAfterSuccessfulAuthentication() {
        val kdf = PinKdf()
        val verificationSalt = AesGcm.randomBytes(16)
        val wrappingSalt = AesGcm.randomBytes(16)
        KeyBundle.generate().use { keys ->
            CredentialRecord(1, PinKdf.ITERATIONS, verificationSalt, kdf.derive(pin(), verificationSalt),
                wrappingSalt, aes.encrypt(kdf.derive(pin(), wrappingSalt), keys.encode(),
                    "localvault/pin-key-bundle/v1".toByteArray()), databaseReady = true).use {
                storage.write(protector.sealNew(it.encode()))
            }
            fun version() = CredentialRecord.decode(protector.open(storage.read())).use { it.version }
            assertThrows(WrongPinException::class.java) { credentials().unlock("713862".toCharArray()) }
            assertEquals(1, version())
            storage.failWrites = true
            assertThrows(java.io.IOException::class.java) { credentials().unlock(pin()) }
            assertEquals(1, version())
            storage.failWrites = false
            credentials().unlock(pin()).use { assertArrayEquals(keys.databaseKey, it.databaseKey) }
            assertTrue(credentials().isDatabaseReady())
            assertEquals(2, version())
            storage.failWrites = true // Routine successful unlock no longer rewrites metadata.
            credentials().unlock(pin()).use { assertArrayEquals(keys.fieldKey, it.fieldKey) }
        }
    }

    @Test fun initializationMarkerRequiresExplicitCompletion() {
        credentials().create(pin()).close()
        assertFalse(credentials().isDatabaseReady())
        credentials().markDatabaseReady()
        assertTrue(credentials().isDatabaseReady())
    }

    private class MemoryStore : MetadataStore {
        var value: ByteArray? = null
        var failWrites = false
        override fun exists() = value != null
        override fun read() = requireNotNull(value).clone()
        override fun write(bytes: ByteArray) {
            if (failWrites) throw java.io.IOException("Synthetic storage failure")
            value = bytes.clone()
        }
    }

    private class TestProtector(private val aes: AesGcm) : DeviceKeyProtector {
        private val key = AesGcm.randomBytes(32)
        private val aad = "test-device".toByteArray()
        var unavailable = false
        override fun sealNew(plaintext: ByteArray) = sealExisting(plaintext)
        override fun sealExisting(plaintext: ByteArray): ByteArray {
            check(!unavailable)
            return aes.encrypt(key, plaintext, aad)
        }
        override fun open(ciphertext: ByteArray): ByteArray {
            check(!unavailable)
            return aes.decrypt(key, ciphertext, aad)
        }
    }
}
