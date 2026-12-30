package com.localvault

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.localvault.data.backup.BackupCipher
import com.localvault.data.backup.BackupRepository
import com.localvault.data.autofill.FillAccounts
import com.localvault.data.autofill.FillTarget
import com.localvault.data.local.VaultDatabaseFactory
import com.localvault.data.local.WalletRow
import com.localvault.data.local.AppLink
import com.localvault.data.repository.WalletStore
import java.io.ByteArrayOutputStream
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
    @Test fun devicePasswordsNeverAppearOrReleaseAfterPurposeChanges() = runBlocking {
        val fixture = Fixture()
        val secret = AesGcm.randomBytes(24)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fill = FillAccounts(context, fixture.session, FieldCipher(AesGcm()))
        val pkg = context.packageName
        val target = FillTarget(pkg, requireNotNull(fill.signer(pkg)), null)
        val id = UUID.randomUUID().toString()
        val another = UUID.randomUUID().toString()
        val store = WalletStore(fixture.session)
        fun metadata(purpose: String) = WalletRow("pass:$id", "pass",
            """{"alias":"test alias","purpose":"$purpose","icon":"computer"}""")
        try {
            fixture.session.unlock("97531864".toCharArray(), create = true)
            for (key in listOf(id, another)) {
                VaultEntry(key, "test", "", secret.clone(), "", "", EntryCategory.APP, 1, 1).use {
                    fixture.repository.save(it, metadata = if (key == id) metadata("学习") else null)
                }
            }
            // Synthetic link to our own test process; no third-party app receives any test data.
            fixture.session.withVault { db, _ -> db.entries().link(AppLink(id,pkg,target.signer)) }
            val choice = fill.choices(target).single()
            assertEquals(id, choice.id)
            assertEquals("test alias", choice.alias)
            val value = fill.credential(target,choice.id)
            try { assertTrue(secret.contentEquals(value.second)) } finally { value.second.fill(0) }
            // A matching icon does not confer fill permission. Check both discovery and release.
            store.put(listOf(metadata("设备解锁")))
            assertTrue(fill.choices(target).isEmpty())
            try { fill.credential(target,id); fail("Device password was disclosed") }
            catch (_: IllegalArgumentException) { }
            store.put(listOf(metadata("学习")))
            try { fill.credential(target,another); fail("Unlinked credential was disclosed") }
            catch (_: IllegalArgumentException) { }
            try { fill.choices(target.copy(signer="changed")); fail("Invalid signer was accepted") }
            catch (_: IllegalArgumentException) { }
        } finally {
            secret.fill(0)
            fixture.close()
        }
    }

    @Test fun encryptedWalletArchiveIsAtomicAndPreservesDraftAttachments() = runBlocking {
        val fixture = Fixture()
        val session = fixture.session
        val store = WalletStore(session)
        val backup = fixture.backup
        fun phrase() = "fixture encrypted export".toCharArray()
        fun id() = UUID.randomUUID().toString()
        val file = id()
        val thumbnail = id()
        val docId = id()
        val passId = id()
        val unused = id()
        val files = """{"files":["$file","$thumbnail"],"title":"test fixture"}"""
        val doc = WalletRow(docId, "doc", files)
        val draft = doc.copy(id = "draft:doc")
        val pass = WalletRow("pass:$passId", "pass", """{"alias":"research"}""")
        val sub = WalletRow(id(), "sub", """{"account":"$passId","title":"quota"}""")
        val unfinished = WalletRow("draft:sub", "sub", """{"title":""}""")
        val data = ByteArray(1_600_021) { (it % 251).toByte() }
        try {
            session.unlock("97531864".toCharArray(), create = true)
            VaultEntry(passId, "test", "", byteArrayOf(1), "", "", EntryCategory.APP, 1, 1).use {
                fixture.repository.save(it, metadata = pass)
            }
            VaultEntry(id(), "", "", byteArrayOf(), "", "notes", EntryCategory.APP, 1, 1).use {
                fixture.repository.writeDraft(it, WalletRow("draft:pass", "pass", """{"alias":"draft"}"""))
            }
            store.store(file, data.inputStream())
            store.store(thumbnail, byteArrayOf(11).inputStream())
            store.store(unused, byteArrayOf(12).inputStream())
            store.put(listOf(draft, unfinished, sub))
            session.lock()
            session.unlock("97531864".toCharArray())
            session.withVault { db, _ ->
                assertNull(db.wallet().file(unused))
                assertNull(db.wallet().block(unused, 0))
                assertEquals(draft.id, db.wallet().file(file)?.owner)
                assertEquals(draft.id, db.wallet().file(thumbnail)?.owner)
            }
            store.put(listOf(doc), clearDraft = true)
            session.withVault { db, _ ->
                assertNull(db.wallet().get(draft.id))
                assertEquals(doc.id, db.wallet().file(file)?.owner)
                assertEquals(unfinished, db.wallet().get(unfinished.id))
                db.entries().link(AppLink(passId, "test.package", "synthetic"))
            }
            val output = ByteArrayOutputStream()
            backup.write(output, phrase())
            val archive = output.toByteArray()
            assertTrue(archive.size > BackupRepository.MAX_FILE_SIZE)
            assertEquals(5, backup.read(archive.inputStream(), phrase(), null))
            store.remove(docId)
            fixture.repository.delete(passId)
            fixture.repository.clearDraft()
            store.remove(sub.id)
            store.remove(unfinished.id)
            try {
                backup.read(archive.inputStream(0, archive.size - 2), phrase(), true)
                fail("Truncated archive accepted")
            } catch (_: java.io.EOFException) { }
            session.withVault { db, _ ->
                assertNull(db.entries().get(passId))
                assertNull(db.entries().readDraft())
                assertNull(db.wallet().get(docId))
                assertNull(db.wallet().file(file))
            }
            assertEquals(5, backup.read(archive.inputStream(), phrase(), false))
            assertEquals(0, backup.read(archive.inputStream(), phrase(), false))
            session.withVault { db, _ ->
                assertEquals(doc, db.wallet().get(docId))
                assertEquals(pass, db.wallet().get(pass.id))
                assertEquals(sub, db.wallet().get(sub.id))
                assertEquals(unfinished, db.wallet().get(unfinished.id))
                assertNotNull(db.wallet().get("draft:pass"))
                assertNotNull(db.entries().readDraft())
                assertNull(db.entries().linkFor(passId))
            }
            val restored = ByteArrayOutputStream()
            store.read(file, restored)
            assertArrayEquals(data, restored.toByteArray())
            val legacy = backup.export(phrase())
            assertEquals(1, backup.read(legacy.inputStream(), phrase(), null))
        } finally { fixture.close() }
    }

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
