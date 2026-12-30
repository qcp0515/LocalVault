package com.localvault.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import com.localvault.data.backup.JsonLimits
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.util.UUID

/** Inside the SQLCipher database. Content must never contain passwords or raw attachments. */
@Entity(tableName = "wallet_rows", indices = [Index("kind")])
data class WalletRow(@PrimaryKey val id: String, val kind: String, val content: String) {
    override fun toString() = "WalletRow(REDACTED)"
}

/** An attachment is staged without an owner, then claimed in the same transaction as its row. */
@Entity(tableName = "attachments", indices = [Index("owner")])
class Attachment(@PrimaryKey val id: String, val length: Long, val owner: String?)

@Entity(tableName = "attachment_blocks", primaryKeys = ["fileId", "seq"],
    foreignKeys = [ForeignKey(entity = Attachment::class, parentColumns = ["id"],
        childColumns = ["fileId"], onDelete = ForeignKey.CASCADE)])
class AttachmentBlock(val fileId: String, val seq: Int, val bytes: ByteArray)

@Dao
interface WalletDao {
    @Query("SELECT * FROM wallet_rows ORDER BY id")
    fun observe(): Flow<List<WalletRow>>

    @Query("SELECT * FROM wallet_rows WHERE id = :id")
    suspend fun get(id: String): WalletRow?

    @Query("SELECT * FROM wallet_rows WHERE kind != 'pass' AND id > :after ORDER BY id LIMIT 1")
    suspend fun next(after: String): WalletRow?

    @Upsert suspend fun save(row: WalletRow)

    @Query("DELETE FROM wallet_rows WHERE id = :id")
    suspend fun remove(id: String)

    @Query("SELECT * FROM attachments WHERE id = :id")
    suspend fun file(id: String): Attachment?

    @Query("SELECT id FROM attachments WHERE owner = :owner")
    suspend fun ownedBy(owner: String): List<String>

    @Insert suspend fun insertFile(file: Attachment)
    @Insert suspend fun insertBlock(block: AttachmentBlock)

    @Query("UPDATE attachments SET length = :length WHERE id = :id")
    suspend fun finish(id: String, length: Long)

    @Query("UPDATE attachments SET owner = :owner WHERE id = :id")
    suspend fun claim(id: String, owner: String)

    @Query("SELECT bytes FROM attachment_blocks WHERE fileId = :id AND seq = :seq")
    suspend fun block(id: String, seq: Int): ByteArray?

    @Query("DELETE FROM attachments WHERE id = :id AND owner IS NULL")
    suspend fun discard(id: String)

    @Query("DELETE FROM attachments WHERE id = :id AND owner = :owner")
    suspend fun release(id: String, owner: String)

    @Query("DELETE FROM attachments WHERE owner = :owner")
    suspend fun releaseAll(owner: String)
}

internal const val BLOCK_BYTES = 128 * 1024
internal const val FILE_LIMIT = 256L * 1024 * 1024
internal const val ROW_LIMIT = 512 * 1024

internal fun requireFileId(id: String) {
    require(id.length == 36 && UUID.fromString(id).toString() == id)
}

internal fun WalletRow.checkedFiles(): List<String> {
    require(id.isNotBlank() && id.length <= 256 && '\u0000' !in id)
    require(kind in setOf("doc", "sub", "pass", "icon", "prefs"))
    if (id.startsWith("draft:")) require(id == "draft:$kind" && kind in setOf("doc", "sub", "pass"))
    if (kind == "pass" && id != "draft:pass") {
        require(id.startsWith("pass:"))
        requireFileId(id.substringAfter(':'))
    } else require(!id.startsWith("pass:"))
    require(content.length <= ROW_LIMIT && content.toByteArray().size <= ROW_LIMIT)
    JsonLimits.check(content, maxDepth = 16)
    val obj = JSONObject(content)
    if (!obj.has("files")) return emptyList()
    val array = obj.getJSONArray("files")
    require(array.length() <= 1024)
    if (array.length() > 0) require(kind == "doc" || kind == "icon")
    val ids = List(array.length()) { array.getString(it).also(::requireFileId) }
    require(ids.distinct().size == ids.size)
    return ids
}

// Callers hold a Room transaction. Never reassign another record's file by ID.
internal suspend fun VaultDatabase.saveWalletRow(row: WalletRow, clearDraft: Boolean = false) {
    val dao = wallet()
    val files = row.checkedFiles()
    val existing = dao.get(row.id)
    require(existing == null || existing.kind == row.kind)
    val source = "draft:${row.kind}"
    if (clearDraft) require(row.id != source && row.kind in setOf("doc", "sub"))
    if (row.kind == "pass") {
        if (row.id == "draft:pass") require(entries().readDraft() != null)
        else require(entries().favorite(row.id.substringAfter(':')) != null)
    }
    for (id in files) {
        val file = requireNotNull(dao.file(id))
        require(file.length in 1..FILE_LIMIT)
        require(file.owner == null || file.owner == row.id || clearDraft && file.owner == source)
        if (file.owner != row.id) dao.claim(id, row.id)
    }
    dao.ownedBy(row.id).filterNot(files::contains).forEach { dao.release(it, row.id) }
    dao.save(row)
    entries().mark(BackupChange(if (row.kind == "pass" && row.id.startsWith("pass:"))
        row.id.substringAfter(':') else "wallet:${row.id}"))
    if (clearDraft) {
        dao.releaseAll(source)
        dao.remove(source)
    }
}

internal suspend fun VaultDatabase.clearPasswordDraft() {
    if (entries().readDraft() != null) entries().mark(BackupChange("draft:pass"))
    entries().clearDraft()
    wallet().remove("draft:pass")
}
