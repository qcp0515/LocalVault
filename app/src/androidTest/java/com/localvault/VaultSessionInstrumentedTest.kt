package com.localvault

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.localvault.data.backup.BackupCipher
import com.localvault.data.backup.BackupRepository
import com.localvault.data.local.VaultDatabaseFactory
import com.localvault.data.repository.EncryptedVaultRepository
import com.localvault.data.security.*
import com.localvault.domain.model.EntryCategory
import com.localvault.domain.model.VaultEntry
import com.localvault.domain.security.VaultLockedException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class VaultSessionInstrumentedTest {
    @Test fun repositoryLockAndPortableBackupRoundTrip() = runBlocking {
        val fixture = Fixture()
        try {
            fixture.session.unlock("97531864".toCharArray(), create = true)
            val id = UUID.randomUUID().toString()
            VaultEntry(id, "测试", "user", "test-password".toByteArray(), "", "", EntryCategory.APP, 1, 2).use {
                fixture.repository.save(it)
            }
            val backup = fixture.backup.export("test independent phrase".toCharArray())
            fixture.repository.delete(id)
            assertNull(fixture.repository.get(id))
            assertEquals(1, fixture.backup.import(backup, "test independent phrase".toCharArray(), false))
            assertEquals(0, fixture.backup.import(backup, "test independent phrase".toCharArray(), false))
            fixture.repository.get(id)!!.use { assertArrayEquals("test-password".toByteArray(), it.password) }
            try {
                fixture.backup.import(backup, "wrong independent phrase".toCharArray(), true)
                fail("Wrong passphrase must fail")
            } catch (_: javax.crypto.AEADBadTagException) { /* Expected, no writes. */ }
            fixture.repository.get(id)!!.use { assertEquals("测试", it.title) }
            fixture.session.lock()
            try { fixture.repository.get(id); fail("Locked access must fail") }
            catch (_: VaultLockedException) { /* Expected. */ }
            fixture.session.unlock("97531864".toCharArray())
            fixture.repository.get(id)!!.close()
        } finally { fixture.close() }
    }

    @Test fun searchFavoritesAndBackupCheckpoint() = runBlocking {
        val fixture = Fixture()
        try {
            fixture.session.unlock("97531864".toCharArray(), create = true)
            val repo = fixture.repository
            val id = UUID.randomUUID().toString()
            val phrase = "fixture backup phrase"
            VaultEntry(id, "Work", "Employee42", "example".toByteArray(), "https://login.example.test/private-path",
                "", EntryCategory.APP, 4, 4).use { repo.save(it) }
            assertEquals(id, repo.observeSummaries("PLOYEE").first().single().id)
            assertEquals(id, repo.observeSummaries("EXAMPLE.TEST", EntryCategory.APP).first().single().id)
            assertTrue(repo.observeSummaries("private-path").first().isEmpty())
            assertTrue(repo.observeSummaries("work", EntryCategory.OTHER).first().isEmpty())
            repo.setFavorite(id, true)
            assertTrue(repo.observeSummaries().first().single().favorite)
            val snapshot = fixture.backup.snapshot(phrase.toCharArray())
            fixture.session.withVault { db, _ -> assertEquals(0, db.entries().changesSince(snapshot.revision).first()) }
            repo.delete(id)
            assertEquals(1, fixture.backup.verify(snapshot.bytes, phrase.toCharArray()))
            assertNull(repo.get(id))
            try { fixture.backup.verify(snapshot.bytes, "different secret".toCharArray()); fail("Wrong passphrase") }
            catch (_: javax.crypto.AEADBadTagException) { }
            fixture.backup.import(snapshot.bytes, phrase.toCharArray(), false)
            assertTrue(repo.get(id)!!.use { it.favorite })
            fixture.session.withVault { db, _ -> assertEquals(1, db.entries().changesSince(snapshot.revision).first()) }
        } finally { fixture.close() }
    }

    @Test fun draftSurvivesRelockAndIsSeparateFromEntries() = runBlocking {
        val fixture = Fixture()
        try {
            fixture.session.unlock("97531864".toCharArray(), create = true)
            val id = UUID.randomUUID().toString()
            val repo = fixture.repository
            VaultEntry(id, "", "", byteArrayOf(), "", "unfinished", EntryCategory.APP, 1, 2).use { repo.writeDraft(it) }
            assertNull(repo.get(id))
            fixture.session.lock()
            try { repo.readDraft(); fail("Locked access must fail") }
            catch (_: VaultLockedException) { /* Expected. */ }
            fixture.session.unlock("97531864".toCharArray())
            repo.readDraft()!!.use {
                assertEquals("unfinished", it.notes)
                try { repo.save(it, finishDraft = true); fail("Incomplete entry must fail") }
                catch (_: IllegalArgumentException) { /* Draft still present. */ }
            }
            repo.readDraft()!!.close()
            VaultEntry(id, "Title", "", "example".toByteArray(), "", "", EntryCategory.APP, 1, 3).use {
                repo.writeDraft(it)
                fixture.session.withVault { db, _ ->
                    assertTrue(db.entries().getAll(10).isEmpty())
                    assertFalse(it.password.contentEquals(db.entries().readDraft()!!.entry.passwordCiphertext))
                }
                repo.save(it, finishDraft = true)
            }
            assertNull(repo.readDraft())
            repo.get(id)!!.use { assertEquals("Title", it.title) }
        } finally { fixture.close() }
    }

    @Test fun inFlightSecretIsDiscardedAfterLock() = runBlocking {
        val fixture = Fixture()
        try {
            fixture.session.unlock("97531864".toCharArray(), create = true)
            val entered = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val secret = byteArrayOf(1, 2, 3)
            val operation = async(Dispatchers.IO) {
                try {
                    fixture.session.withVault(discard = { it.fill(0) }) { _, _ ->
                        entered.complete(Unit)
                        resume.await()
                        secret
                    }
                    false
                } catch (_: VaultLockedException) { true }
            }
            entered.await()
            fixture.session.lock()
            resume.complete(Unit)
            assertTrue(operation.await())
            assertTrue(secret.all { it == 0.toByte() })
        } finally { fixture.close() }
    }

    private class Fixture {
        private val target = InstrumentationRegistry.getInstrumentation().targetContext
        private val directory = File(target.cacheDir, "session-test-${UUID.randomUUID()}").apply { mkdirs() }
        private val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String) = File(directory, name)
        }
        private val aes = AesGcm()
        private val protector = object : DeviceKeyProtector {
            private val key = AesGcm.randomBytes(32)
            private val aad = "test".toByteArray()
            override fun sealNew(plaintext: ByteArray) = sealExisting(plaintext)
            override fun sealExisting(plaintext: ByteArray) = aes.encrypt(key, plaintext, aad)
            override fun open(ciphertext: ByteArray) = aes.decrypt(key, ciphertext, aad)
        }
        private val metadata = object : MetadataStore {
            private var bytes: ByteArray? = null
            override fun exists() = bytes != null
            override fun read() = requireNotNull(bytes).clone()
            override fun write(bytes: ByteArray) { this.bytes = bytes.clone() }
        }
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val session = VaultSession(VaultCredentials(metadata, protector, PinKdf(), aes),
            VaultDatabaseFactory(context), scope)
        val repository = EncryptedVaultRepository(session, FieldCipher(aes))
        val backup = BackupRepository(session, FieldCipher(aes), BackupCipher(aes, PinKdf()))
        suspend fun close() {
            session.lock()
            scope.coroutineContext[Job]?.children?.toList()?.joinAll()
            scope.cancel()
            directory.deleteRecursively()
        }
    }
}
