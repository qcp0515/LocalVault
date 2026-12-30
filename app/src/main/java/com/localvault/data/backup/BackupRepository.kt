package com.localvault.data.backup

import android.util.Base64
import com.localvault.data.local.BackupChange
import androidx.room.withTransaction
import com.localvault.data.local.EntryEntity
import com.localvault.data.local.checkedFiles
import com.localvault.data.security.FieldCipher
import com.localvault.data.security.PinKdf
import com.localvault.data.security.VaultSession
import com.localvault.domain.model.EntryCategory
import com.localvault.domain.security.VaultState
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import javax.inject.Inject

class BackupSnapshot(val bytes: ByteArray, val revision: Long)

class BackupRepository @Inject constructor(
    private val session: VaultSession,
    private val fields: FieldCipher,
    private val cipher: BackupCipher,
) {
    private val archive = WalletArchive(session, fields)

    suspend fun write(output: OutputStream, passphrase: CharArray): Long =
        archive.write(output, passphrase)

    /** Pass null to verify. Only the legacy JSON reader buffers a bounded file. */
    suspend fun read(input: InputStream, passphrase: CharArray, overwrite: Boolean?): Int {
        try {
            val source = PushbackInputStream(input, 1)
            val first = source.read()
            require(first >= 0)
            source.unread(first)
            if (first == BackupStream.header.first().toInt()) {
                return archive.read(source, passphrase, overwrite)
            }
            val json = ByteArrayOutputStream()
            val bytes = ByteArray(8192)
            while (true) {
                val size = source.read(bytes)
                if (size < 0) break
                require(size > 0 && json.size() + size <= MAX_FILE_SIZE)
                json.write(bytes, 0, size)
            }
            return process(json.toByteArray(), passphrase, overwrite)
        } finally { passphrase.fill('\u0000') }
    }

    /** Compatibility fixture for v1 imports. Production exports use write(). */
    suspend fun export(passphrase: CharArray): ByteArray = snapshot(passphrase).bytes

    suspend fun snapshot(passphrase: CharArray): BackupSnapshot {
        try {
            return session.withVault { db, key ->
                val rows = db.entries().getAll(MAX_ENTRIES + 1)
                require(rows.size <= MAX_ENTRIES) { "Backup entry limit exceeded" }
                val array = JSONArray()
                var payloadLength = 0L
                rows.forEach { row ->
                    val password = fields.decrypt(key, row.id, row.passwordCiphertext)
                    try {
                        val item = JSONObject().put("id", row.id).put("title", row.title)
                            .put("username", row.username).put("password", password.toString(Charsets.UTF_8))
                            .put("website", row.website).put("notes", row.notes).put("category", row.category)
                            .put("createdAt", row.createdAt).put("updatedAt", row.updatedAt).put("favorite", row.favorite)
                        payloadLength += item.toString().length
                        require(payloadLength <= BackupCipher.MAX_PLAINTEXT)
                        array.put(item)
                    } finally { password.fill(0) }
                }
                val plain = JSONObject().put("version", 1).put("entries", array).toString().toByteArray(Charsets.UTF_8)
                val encrypted = try { cipher.encrypt(plain, passphrase) } finally { plain.fill(0) }
                val bytes = JSONObject().put("format", "localvault-backup").put("version", 1)
                    .put("kdf", "PBKDF2-HMAC-SHA256").put("iterations", PinKdf.ITERATIONS)
                    .put("salt", base64(encrypted.salt)).put("ciphertext", base64(encrypted.ciphertext))
                    .toString(2).toByteArray(Charsets.UTF_8)
                BackupSnapshot(bytes, db.entries().revision())
            }
        } finally { passphrase.fill('\u0000') }
    }

    /** Authentication and validation of every entry happen before the write transaction. */
    suspend fun import(bytes: ByteArray, passphrase: CharArray, overwrite: Boolean): Int =
        process(bytes, passphrase, overwrite)

    suspend fun verify(bytes: ByteArray, passphrase: CharArray): Int = process(bytes, passphrase, null)

    private suspend fun process(bytes: ByteArray, passphrase: CharArray, overwrite: Boolean?): Int {
        try {
            require(bytes.size in 1..MAX_FILE_SIZE)
            return session.withVault { db, key ->
                val outerText = bytes.toString(Charsets.UTF_8).also { JsonLimits.check(it) }
                val outer = JSONObject(outerText)
                require(outer.getString("format") == "localvault-backup" && outer.getInt("version") == 1)
                require(outer.getString("kdf") == "PBKDF2-HMAC-SHA256")
                require(outer.getInt("iterations") == PinKdf.ITERATIONS)
                val payload = BackupPayload(Base64.decode(outer.getString("salt"), Base64.NO_WRAP),
                    Base64.decode(outer.getString("ciphertext"), Base64.NO_WRAP))
                val plain = cipher.decrypt(payload, passphrase)
                val root = try {
                    val text = plain.toString(Charsets.UTF_8).also { JsonLimits.check(it) }
                    JSONObject(text)
                } finally { plain.fill(0) }
                require(root.getInt("version") == 1)
                val array = root.getJSONArray("entries")
                require(array.length() <= MAX_ENTRIES)
                val seen = hashSetOf<String>()
                val rows = (0 until array.length()).map { i ->
                    val item = array.getJSONObject(i)
                    val id = item.getString("id")
                    require(UUID.fromString(id).toString() == id && seen.add(id))
                    val title = item.getString("title").also { require(it.isNotBlank() && it.length <= 256) }
                    val username = bounded(item, "username", 1024)
                    val website = bounded(item, "website", 2048)
                    val notes = bounded(item, "notes", 32_768)
                    val category = EntryCategory.valueOf(item.getString("category")).name
                    val created = item.getLong("createdAt").also { require(it >= 0) }
                    val updated = item.getLong("updatedAt").also { require(it >= created) }
                    val password = bounded(item, "password", 16_384).toByteArray(Charsets.UTF_8)
                    try {
                        require(password.size in 1..16_384)
                        EntryEntity(id, title, username, fields.encrypt(key, id, password),
                            website, notes, category, created, updated,
                            if (item.has("favorite")) item.getBoolean("favorite") else false)
                    } finally { password.fill(0) }
                }
                if (overwrite == null) return@withVault rows.size
                val generation = (session.state.value as VaultState.Unlocked).generation
                db.withTransaction {
                    var count = 0
                    rows.forEach { row ->
                        session.requireGeneration(generation)
                        if (overwrite || db.entries().get(row.id) == null) {
                            db.entries().unlink(row.id)
                            db.entries().save(row)
                            // A v1 overwrite restores one category. Keep unrelated v2 metadata,
                            // especially the device-only purpose that protects autofill.
                            if (overwrite) db.wallet().get("pass:${row.id}")?.let { metadata ->
                                val extras = JSONObject(metadata.content)
                                if (extras.has("categories")) {
                                    extras.remove("categories")
                                    val updated = metadata.copy(content = extras.toString())
                                    updated.checkedFiles()
                                    db.wallet().save(updated)
                                }
                            }
                            db.entries().mark(BackupChange(row.id))
                            count++
                        }
                    }
                    session.requireGeneration(generation)
                    count
                }
            }
        } finally { passphrase.fill('\u0000') }
    }

    private fun bounded(item: JSONObject, key: String, max: Int) =
        item.getString(key).also { require(it.length <= max) }
    private fun base64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    companion object {
        const val MAX_FILE_SIZE = 1_500_000
        const val MAX_ENTRIES = 1000
    }
}
