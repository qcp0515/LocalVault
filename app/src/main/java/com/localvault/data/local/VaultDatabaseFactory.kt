package com.localvault.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VaultDatabaseFactory @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    fun exists(): Boolean = context.getDatabasePath(NAME).exists()

    fun open(key: ByteArray): OpenDatabase {
        System.loadLibrary("sqlcipher")
        // Current SQLCipher's factory retains the byte[]; keep until close, then wipe.
        // Use printable random-key encoding so the passphrase path has no NUL ambiguity.
        val passphrase = encodePassphrase(key)
        var db: VaultDatabase? = null
        try {
            db = Room.databaseBuilder(context, VaultDatabase::class.java, NAME)
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                // No destructive fallback: a missing migration must fail closed.
                .build()
            // Force authentication now, not lazily on the first UI query.
            db.openHelper.writableDatabase.query("SELECT count(*) FROM sqlite_master").use {
                check(it.moveToFirst())
            }
            // The factory runs under the session mutex, before access to this generation.
            // Only unfinished picker imports lack an owner. Saved drafts own their files.
            if (!pickerInFlight) db.openHelper.writableDatabase.execSQL("DELETE FROM attachments WHERE owner IS NULL")
            return OpenDatabase(db, passphrase)
        } catch (failure: Throwable) {
            try { db?.close() } finally { passphrase.fill(0) }
            throw failure
        }
    }

    class OpenDatabase(val database: VaultDatabase, private val passphrase: ByteArray) : AutoCloseable {
        override fun close() {
            try { database.close() } finally { passphrase.fill(0) }
        }
    }

    companion object {
        const val NAME = "local-vault.db"
        fun encodePassphrase(key: ByteArray): ByteArray {
            require(key.size == 32)
            val alphabet = "0123456789abcdef".toByteArray(Charsets.US_ASCII)
            return ByteArray(key.size * 2) { i ->
                val value = key[i / 2].toInt() and 0xff
                alphabet[if (i % 2 == 0) value ushr 4 else value and 15]
            }
        }
    }
}

// Only in-memory. A process restart always sweeps unclaimed encrypted blocks.
@Volatile internal var pickerInFlight = false

