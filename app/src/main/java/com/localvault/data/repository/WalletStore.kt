package com.localvault.data.repository

import androidx.room.withTransaction
import com.localvault.data.local.*
import com.localvault.data.security.VaultSession
import com.localvault.domain.security.VaultState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.InputStream
import java.io.OutputStream

// The caller holds the Room write transaction for both the read and the save.
internal suspend fun latestPreferences(read: suspend (String) -> WalletRow?, edit: (WalletRow) -> WalletRow) =
    edit(read("prefs") ?: WalletRow("prefs","prefs","{}"))

internal class WalletStore(private val session: VaultSession) {
    private suspend fun mutate(action: suspend VaultDatabase.(Long) -> Unit) {
        session.withVault { db, _ ->
            val generation = (session.state.value as VaultState.Unlocked).generation
            db.withTransaction {
                db.action(generation)
                session.requireGeneration(generation)
            }
        }
    }

    suspend fun put(rows: List<WalletRow>, clearDraft: Boolean = false) = mutate { generation ->
        require(!clearDraft || rows.size == 1)
        rows.forEach {
            session.requireGeneration(generation)
            saveWalletRow(it, clearDraft)
        }
    }

    suspend fun updatePreferences(edit: (WalletRow) -> WalletRow) = mutate {
        saveWalletRow(latestPreferences(wallet()::get,edit))
    }

    suspend fun setPins(rows: List<WalletRow>, favorites: Map<String, Boolean>) = mutate { generation ->
        favorites.forEach { (id, favorite) ->
            session.requireGeneration(generation)
            check(entries().setFavorite(id, favorite) == 1)
            entries().mark(BackupChange(id))
        }
        rows.forEach {
            session.requireGeneration(generation)
            saveWalletRow(it)
        }
    }

    suspend fun remove(id: String) = mutate {
        if (id == "draft:pass") clearPasswordDraft() else {
            wallet().releaseAll(id)
            wallet().remove(id)
            entries().mark(BackupChange("wallet:$id"))
        }
    }

    suspend fun store(id: String, input: InputStream) = mutate { generation ->
        requireFileId(id)
        val dao = wallet()
        dao.insertFile(Attachment(id, 0, null))
        val buffer = ByteArray(BLOCK_BYTES)
        var total = 0L
        var seq = 0
        try {
            while (true) {
                var size = 0
                while (size < buffer.size) {
                    currentCoroutineContext().ensureActive()
                    session.requireGeneration(generation)
                    val count = input.read(buffer, size, buffer.size - size)
                    if (count < 0) break
                    require(count > 0)
                    size += count
                }
                if (size == 0) break
                total += size
                require(total <= FILE_LIMIT)
                val bytes = if (size == buffer.size) buffer else buffer.copyOf(size)
                try { dao.insertBlock(AttachmentBlock(id, seq++, bytes)) }
                finally { bytes.fill(0) }
                if (size != buffer.size) break
            }
            require(total > 0)
            dao.finish(id, total)
        } finally { buffer.fill(0) }
    }

    suspend fun read(id: String, out: OutputStream) {
        requireFileId(id)
        session.withVault { db, _ ->
            val generation = (session.state.value as VaultState.Unlocked).generation
            val dao = db.wallet()
            val file = requireNotNull(dao.file(id))
            require(file.length in 1..FILE_LIMIT)
            var remaining = file.length
            var seq = 0
            while (remaining > 0) {
                currentCoroutineContext().ensureActive()
                val bytes = requireNotNull(dao.block(id, seq++))
                try {
                    require(bytes.size == minOf(remaining, BLOCK_BYTES.toLong()).toInt())
                    session.requireGeneration(generation)
                    out.write(bytes)
                    remaining -= bytes.size
                } finally { bytes.fill(0) }
            }
        }
    }

    suspend fun discard(id: String) = mutate { wallet().discard(id) }
}
