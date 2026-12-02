package com.localvault

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.localvault.data.local.EntryEntity
import com.localvault.data.local.VaultDatabaseFactory
import com.localvault.data.security.AesGcm
import com.localvault.data.security.FieldCipher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseInstrumentedTest {
    @Test fun encryptedFileRejectsWrongKeyAndDaoKeepsPasswordEncrypted() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(target.cacheDir, "test-vault-${UUID.randomUUID()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String): File = File(directory, name)
        }
        val key = AesGcm.randomBytes(32)
        val fieldKey = AesGcm.randomBytes(32)
        val factory = VaultDatabaseFactory(isolated)
        val field = FieldCipher(AesGcm())
        val id = UUID.randomUUID().toString()
        val secret = "synthetic-password-never-in-db".toByteArray()
        try {
            factory.open(key).use { opened ->
                val dao = opened.database.entries()
                val ciphertext = field.encrypt(fieldKey, id, secret)
                dao.save(EntryEntity(id, "UniqueTitleForStorageCheck", "user", ciphertext,
                    "https://example.test", "note", "WEBSITE", 1, 1))
                val row = requireNotNull(dao.get(id))
                assertFalse(secret.contentEquals(row.passwordCiphertext))
                assertArrayEquals(secret, field.decrypt(fieldKey, id, row.passwordCiphertext))
                assertEquals(1, dao.observeSummaries("Storage", "WEBSITE").first().size)
                assertTrue(dao.observeSummaries("Storage", "APP").first().isEmpty())
                assertTrue(dao.observeSummaries("%", null).first().isEmpty())
            }
            val file = isolated.getDatabasePath(VaultDatabaseFactory.NAME).readBytes()
            assertFalse(file.copyOfRange(0, 16).contentEquals("SQLite format 3\u0000".toByteArray()))
            assertFalse(file.toString(Charsets.ISO_8859_1).contains("UniqueTitleForStorageCheck"))
            assertFalse(file.toString(Charsets.ISO_8859_1).contains(secret.toString(Charsets.UTF_8)))
            assertThrows(Exception::class.java) { factory.open(AesGcm.randomBytes(32)).close() }
            factory.open(key).use { opened ->
                assertNotNull(opened.database.entries().get(id))
                opened.database.entries().delete(id)
                assertNull(opened.database.entries().get(id))
            }
        } finally {
            key.fill(0)
            fieldKey.fill(0)
            // Only the unique test directory is removed; never the user's vault.
            directory.deleteRecursively()
        }
    }
}
