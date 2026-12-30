package com.localvault.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "entries", indices = [Index("category"), Index("title")])
class EntryEntity(
    @PrimaryKey val id: String,
    val title: String,
    val username: String,
    val passwordCiphertext: ByteArray,
    val website: String,
    val notes: String,
    val category: String,
    val createdAt: Long,
    val updatedAt: Long,
    @androidx.room.ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
) {
    override fun toString() = "EntryEntity(REDACTED)"
}

@Entity(tableName = "entry_draft")
class EntryDraftEntity(
    @androidx.room.Embedded val entry: EntryEntity,
    @PrimaryKey val slot: Int = 1,
)

class EntrySummaryRow(
    val id: String,
    val title: String,
    val username: String,
    val category: String,
    val updatedAt: Long,
    val website: String,
    val favorite: Boolean,
    val appPackage: String? = null,
) {
    override fun toString() = "EntrySummaryRow(REDACTED)"
}

@Entity(tableName = "backup_changes", indices = [Index(value = ["entryId"], unique = true)])
class BackupChange(val entryId: String, @PrimaryKey(autoGenerate = true) val revision: Long = 0)

@Entity(tableName = "app_links", foreignKeys = [androidx.room.ForeignKey(
    entity = EntryEntity::class, parentColumns = ["id"], childColumns = ["entryId"],
    onDelete = androidx.room.ForeignKey.CASCADE)])
class AppLink(@PrimaryKey val entryId: String, val packageName: String, val signer: String)
