package com.localvault.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import com.localvault.domain.model.WebAddress

@Dao
interface EntryDao {
    @Query("""SELECT id, title, username, website, category, updatedAt, favorite FROM entries
        WHERE (:category IS NULL OR category = :category) ORDER BY favorite DESC, updatedAt DESC, id""")
    fun summaries(category: String?): Flow<List<EntrySummaryRow>>

    fun observeSummaries(title: String, category: String?): Flow<List<EntrySummaryRow>> =
        summaries(category).map { rows ->
            val term = title.trim()
            if (term.isEmpty()) rows else rows.filter {
                it.title.contains(term, true) || it.username.contains(term, true) ||
                    WebAddress.host(it.website)?.contains(term, true) == true
            }
        }

    @Query("SELECT favorite FROM entries WHERE id = :id")
    suspend fun favorite(id: String): Boolean?

    @Query("UPDATE entries SET favorite = :value WHERE id = :id")
    suspend fun setFavorite(id: String, value: Boolean): Int

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun mark(change: BackupChange)

    @Query("SELECT COALESCE(MAX(revision), 0) FROM backup_changes")
    suspend fun revision(): Long

    @Query("SELECT COUNT(*) FROM backup_changes WHERE revision > :revision")
    fun changesSince(revision: Long): Flow<Int>

    @Upsert
    suspend fun link(link: AppLink)

    @Query("SELECT * FROM app_links WHERE entryId = :id")
    suspend fun linkFor(id: String): AppLink?

    @Query("DELETE FROM app_links WHERE entryId = :id")
    suspend fun unlink(id: String)

    @Query("""SELECT e.id, e.title, e.username, e.website, e.category, e.updatedAt, e.favorite FROM entries e
        JOIN app_links l ON e.id=l.entryId WHERE l.packageName=:pkg AND l.signer=:signer
        ORDER BY e.favorite DESC, e.title""")
    suspend fun nativeCandidates(pkg: String, signer: String): List<EntrySummaryRow>

    @Query("SELECT id,title,username,website,category,updatedAt,favorite FROM entries WHERE website != '' ORDER BY favorite DESC, title")
    suspend fun websiteCandidates(): List<EntrySummaryRow>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun get(id: String): EntryEntity?

    @Query("SELECT * FROM entries ORDER BY id LIMIT :limit")
    suspend fun getAll(limit: Int): List<EntryEntity>

    @Upsert
    suspend fun save(entry: EntryEntity)

    @Query("SELECT * FROM entry_draft WHERE slot = 1")
    suspend fun readDraft(): EntryDraftEntity?

    @Upsert
    suspend fun writeDraft(draft: EntryDraftEntity)

    @Query("DELETE FROM entry_draft WHERE slot = 1")
    suspend fun clearDraft()

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: String)
}
