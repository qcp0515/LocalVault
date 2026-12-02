package com.localvault.domain.repository

import com.localvault.domain.model.EntryCategory
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.model.VaultEntry
import kotlinx.coroutines.flow.Flow

interface VaultRepository {
    fun observeSummaries(title: String = "", category: EntryCategory? = null): Flow<List<EntrySummary>>
    suspend fun get(id: String): VaultEntry?
    suspend fun readDraft(): VaultEntry?
    suspend fun writeDraft(entry: VaultEntry)
    suspend fun clearDraft()
    suspend fun save(entry: VaultEntry, finishDraft: Boolean = false)
    suspend fun setFavorite(id: String, value: Boolean)
    suspend fun delete(id: String)
}
