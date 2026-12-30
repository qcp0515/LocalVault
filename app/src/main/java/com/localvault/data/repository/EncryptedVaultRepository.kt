package com.localvault.data.repository

import com.localvault.data.local.BackupChange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import androidx.room.withTransaction
import com.localvault.data.local.EntryDraftEntity
import com.localvault.data.local.EntryEntity
import com.localvault.data.local.WalletRow
import com.localvault.data.local.saveWalletRow
import com.localvault.data.local.clearPasswordDraft
import com.localvault.data.security.FieldCipher
import com.localvault.data.security.VaultSession
import com.localvault.domain.model.EntryCategory
import com.localvault.domain.model.EntrySummary
import com.localvault.domain.model.VaultEntry
import com.localvault.domain.repository.VaultRepository
import com.localvault.domain.security.VaultState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject

class EncryptedVaultRepository @Inject constructor(
    private val session: VaultSession,
    private val cipher: FieldCipher,
) : VaultRepository {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeSummaries(title: String, category: EntryCategory?): Flow<List<EntrySummary>> {
        require(title.length <= 256)
        return session.state.flatMapLatest { state ->
            if (state !is VaultState.Unlocked) flowOf(emptyList()) else flow {
                val rows = session.withVault { db, _ -> db.entries().observeSummaries(title, category?.name) }
                emitAll(rows.map { list ->
                    session.requireGeneration(state.generation)
                    list.map { EntrySummary(it.id, it.title, it.username, EntryCategory.valueOf(it.category),
                        it.updatedAt, it.favorite, it.appPackage, it.website) }
                })
            }.catch { error ->
                if (session.state.value != state) emit(emptyList()) else throw error
            }
        }.flowOn(Dispatchers.Default)
    }

    override suspend fun get(id: String): VaultEntry? =
        session.withVault(discard = { it?.close() }) { db, fieldKey ->
            val row = db.entries().get(id) ?: return@withVault null
            row.decrypt(fieldKey)
        }

    override suspend fun readDraft(): VaultEntry? =
        session.withVault(discard = { it?.close() }) { db, key ->
            db.entries().readDraft()?.entry?.decrypt(key)
        }

    override suspend fun writeDraft(entry: VaultEntry, metadata: WalletRow?) {
        validate(entry)
        session.withVault { db, key -> db.withTransaction {
            db.entries().writeDraft(EntryDraftEntity(entry.encrypt(key)))
            if (metadata != null) {
                require(metadata.kind == "pass" && metadata.id == "draft:pass")
                db.saveWalletRow(metadata)
            }
            db.entries().mark(BackupChange("draft:pass"))
        } }
    }

    override suspend fun clearDraft() {
        session.withVault { db, _ -> db.withTransaction { db.clearPasswordDraft() } }
    }

    override suspend fun save(entry: VaultEntry, finishDraft: Boolean, metadata: WalletRow?) {
        validate(entry)
        require(entry.title.isNotBlank() && entry.password.isNotEmpty())
        session.withVault { db, key ->
            db.withTransaction {
                db.entries().save(entry.encrypt(key, db.entries().favorite(entry.id) ?: entry.favorite))
                if (metadata != null) {
                    require(metadata.kind == "pass" && metadata.id == "pass:${entry.id}")
                    db.saveWalletRow(metadata)
                }
                db.entries().mark(BackupChange(entry.id))
                if (finishDraft) db.clearPasswordDraft()
            }
        }
    }

    private fun validate(entry: VaultEntry) {
        require(UUID.fromString(entry.id).toString() == entry.id)
        require(entry.title.length <= 256 && entry.username.length <= 1024 && entry.website.length <= 2048)
        require(entry.notes.length <= 32_768 && entry.password.size <= 16_384)
        require(entry.createdAt >= 0 && entry.updatedAt >= entry.createdAt)
    }

    private fun EntryEntity.decrypt(key: ByteArray) = VaultEntry(id, title, username,
        cipher.decrypt(key, id, passwordCiphertext), website, notes, EntryCategory.valueOf(category), createdAt, updatedAt, favorite)

    private fun VaultEntry.encrypt(key: ByteArray, starred: Boolean = favorite) = EntryEntity(id, title, username,
        cipher.encrypt(key, id, password), website, notes, category.name, createdAt, updatedAt, starred)

    override suspend fun setFavorite(id: String, value: Boolean) {
        session.withVault { db, _ -> db.withTransaction {
            check(db.entries().setFavorite(id, value) == 1)
            db.entries().mark(BackupChange(id))
        } }
    }

    override suspend fun delete(id: String) {
        session.withVault { db, _ -> db.withTransaction {
            db.entries().delete(id)
            db.wallet().remove("pass:$id")
            db.entries().mark(BackupChange(id))
        } }
    }
}
