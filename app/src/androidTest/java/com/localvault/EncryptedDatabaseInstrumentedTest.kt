package com.localvault

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.json.JSONObject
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
    @Test fun opensFrozenV3SchemaWithoutLosingEntriesDraftsOrLinks() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val directory = File(target.cacheDir, "schema-${UUID.randomUUID()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getDatabasePath(name: String) = File(directory, name)
        }
        val schema = instrumentation.context.assets.open("com.localvault.data.local.VaultDatabase/3.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val callback = object : SupportSQLiteOpenHelper.Callback(3) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                val tables = schema.getJSONArray("entities")
                for (i in 0 until tables.length()) {
                    val table = tables.getJSONObject(i)
                    fun create(raw: JSONObject) {
                        db.execSQL(raw.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName")))
                    }
                    create(table)
                    val indices = table.optJSONArray("indices") ?: continue
                    for (j in 0 until indices.length()) create(indices.getJSONObject(j))
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                error("Expected an empty isolated fixture")
        }
        val key = AesGcm.randomBytes(32)
        val fieldKey = AesGcm.randomBytes(32)
        val phrase = VaultDatabaseFactory.encodePassphrase(key)
        val cipher = FieldCipher(AesGcm())
        val id = UUID.randomUUID().toString()
        val secret = byteArrayOf(7, 8, 9)
        try {
            System.loadLibrary("sqlcipher")
            val config = SupportSQLiteOpenHelper.Configuration.builder(isolated)
                .name(VaultDatabaseFactory.NAME).callback(callback).build()
            SupportOpenHelperFactory(phrase).create(config).use {
                val db = it.writableDatabase
                db.execSQL("INSERT INTO entries VALUES(?, 'synthetic', '', ?, '', '', 'BANK_CARD', 1, 2, 1)",
                    arrayOf(id, cipher.encrypt(fieldKey, id, secret)))
                db.execSQL("INSERT INTO entry_draft SELECT 1, * FROM entries")
                db.execSQL("INSERT INTO app_links VALUES(?, 'example.test', 'signer')", arrayOf(id))
            }
            VaultDatabaseFactory(isolated).open(key).use {
                val dao = it.database.entries()
                val row = requireNotNull(dao.get(id))
                assertEquals("BANK_CARD", row.category)
                assertTrue(row.favorite)
                assertArrayEquals(secret, cipher.decrypt(fieldKey, id, row.passwordCiphertext))
                assertEquals(id, dao.readDraft()?.entry?.id)
                assertEquals("example.test", dao.linkFor(id)?.packageName)
                assertEquals("example.test", dao.summaries(null).first().single().appPackage)
                assertTrue(it.database.wallet().observe().first().isEmpty())
            }
        } finally {
            key.fill(0)
            fieldKey.fill(0)
            phrase.fill(0)
            directory.deleteRecursively()
        }
    }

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
