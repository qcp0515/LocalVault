package com.localvault.data.backup

import androidx.room.withTransaction
import com.localvault.data.local.*
import com.localvault.data.security.FieldCipher
import com.localvault.data.security.VaultSession
import com.localvault.domain.model.EntryCategory
import com.localvault.domain.security.VaultState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.*
import java.util.UUID

/** Every database write remains uncommitted until the authenticated END and EOF. */
internal class WalletArchive(
    private val session: VaultSession,
    private val fields: FieldCipher,
) {
    private companion object {
        const val END = 0
        const val PASSWORD = 1
        const val DRAFT = 2
        const val WALLET = 3
    }

    private class RecordBuffer : ByteArrayOutputStream() {
        override fun close() { buf.fill(0) }
    }

    private inline fun BackupStream.Writer.record(body: DataOutputStream.() -> Unit) {
        RecordBuffer().use { buffer ->
            DataOutputStream(buffer).apply(body)
            frame(buffer.toByteArray())
        }
    }

    private fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray()
        try { writeInt(bytes.size); write(bytes) } finally { bytes.fill(0) }
    }

    private fun DataInputStream.bytes(max: Int): ByteArray {
        val size = readInt()
        require(size in 0..max && size <= available())
        return ByteArray(size).also { readFully(it) }
    }

    private fun DataInputStream.text(max: Int): String {
        val value = bytes(4 * max)
        return try {
            value.decodeToString(throwOnInvalidSequence = true).also { require(it.length <= max) }
        } finally { value.fill(0) }
    }

    private suspend fun checkActive(generation: Long) {
        currentCoroutineContext().ensureActive()
        session.requireGeneration(generation)
    }

    suspend fun write(output: OutputStream, passphrase: CharArray): Long {
        try {
            return session.withVault { db, key ->
                val generation = (session.state.value as VaultState.Unlocked).generation
                BackupStream.Writer(output, passphrase).use { writer ->
                    var cursor = ""
                    while (true) {
                        checkActive(generation)
                        val entry = db.entries().next(cursor) ?: break
                        writer.password(entry, key, db.wallet().get("pass:${entry.id}"), false)
                        cursor = entry.id
                    }
                    db.entries().readDraft()?.let {
                        writer.password(it.entry, key, db.wallet().get("draft:pass"), true)
                    }
                    cursor = ""
                    while (true) {
                        checkActive(generation)
                        val row = db.wallet().next(cursor) ?: break
                        val ids = row.checkedFiles()
                        writer.record {
                            writeByte(WALLET)
                            text(row.id)
                            text(row.kind)
                            text(row.content)
                            for (id in ids) {
                                val file = requireNotNull(db.wallet().file(id))
                                require(file.owner == row.id && file.length in 1..FILE_LIMIT)
                                writeLong(file.length)
                            }
                        }
                        for (id in ids) {
                            var left = requireNotNull(db.wallet().file(id)).length
                            var seq = 0
                            while (left > 0) {
                                checkActive(generation)
                                val block = requireNotNull(db.wallet().block(id, seq++))
                                try {
                                    require(block.size.toLong() == minOf(left, BLOCK_BYTES.toLong()))
                                    writer.frame(block)
                                    left -= block.size
                                } finally { block.fill(0) }
                            }
                        }
                        cursor = row.id
                    }
                    writer.frame(byteArrayOf(END.toByte()))
                    output.flush()
                    db.entries().revision()
                }
            }
        } finally { passphrase.fill('\u0000') }
    }

    private fun BackupStream.Writer.password(entry: EntryEntity, key: ByteArray, meta: WalletRow?, draft: Boolean) {
        meta?.checkedFiles()
        record {
            writeByte(if (draft) DRAFT else PASSWORD)
            text(entry.id)
            text(entry.title)
            text(entry.username)
            text(entry.website)
            text(entry.notes)
            text(entry.category)
            writeLong(entry.createdAt)
            writeLong(entry.updatedAt)
            writeBoolean(entry.favorite)
            text(meta?.content.orEmpty())
            val password = fields.decrypt(key, entry.id, entry.passwordCiphertext)
            try { writeInt(password.size); write(password) } finally { password.fill(0) }
        }
    }

    suspend fun read(input: InputStream, passphrase: CharArray, overwrite: Boolean?): Int {
        try {
            return session.withVault { db, key ->
                val generation = (session.state.value as VaultState.Unlocked).generation
                BackupStream.Reader(input, passphrase).use { reader ->
                    val restore = Restore(db, key, generation, reader, overwrite)
                    if (overwrite == null) restore.records() else db.withTransaction { restore.records() }
                }
            }
        } finally { passphrase.fill('\u0000') }
    }

    private inner class Restore(
        private val db: VaultDatabase,
        private val key: ByteArray,
        private val generation: Long,
        private val reader: BackupStream.Reader,
        private val overwrite: Boolean?,
    ) {
        private var count = 0
        private var lastPassword = ""
        private var lastWallet = ""
        private var draftSeen = false

        suspend fun records(): Int {
            while (true) {
                checkActive(generation)
                val bytes = reader.frame()
                try {
                    val record = DataInputStream(ByteArrayInputStream(bytes))
                    when (record.readUnsignedByte()) {
                        END -> {
                            require(record.read() == -1)
                            reader.requireEof()
                            checkActive(generation)
                            return count
                        }
                        PASSWORD -> {
                            require(lastWallet.isEmpty() && !draftSeen)
                            password(record, false)
                        }
                        DRAFT -> {
                            require(lastWallet.isEmpty() && !draftSeen)
                            draftSeen = true
                            password(record, true)
                        }
                        WALLET -> wallet(record)
                        else -> error("Invalid archive record")
                    }
                    require(record.read() == -1)
                } finally { bytes.fill(0) }
            }
        }

        private suspend fun password(input: DataInputStream, draft: Boolean) {
            val id = input.text(36)
            require(UUID.fromString(id).toString() == id)
            if (!draft) {
                require(lastPassword < id)
                lastPassword = id
            }
            val title = input.text(256)
            require(draft || title.isNotBlank())
            val user = input.text(1024)
            val site = input.text(2048)
            val notes = input.text(32768)
            val category = EntryCategory.valueOf(input.text(32)).name
            val created = input.readLong()
            val updated = input.readLong()
            require(created >= 0 && updated >= created)
            val favorite = input.readBoolean()
            val metadataId = if (draft) "draft:pass" else "pass:$id"
            val meta = input.text(ROW_LIMIT).takeIf { it.isNotEmpty() }?.let {
                WalletRow(metadataId, "pass", it).also { row -> row.checkedFiles() }
            }
            val password = input.bytes(16384)
            try {
                require(draft || password.isNotEmpty())
                if (overwrite == false && (if (draft) db.entries().readDraft() != null
                    else db.entries().favorite(id) != null)) return
                if (overwrite != null) {
                    val row = EntryEntity(id, title, user, fields.encrypt(key, id, password), site, notes,
                        category, created, updated, favorite)
                    if (draft) {
                        db.entries().writeDraft(EntryDraftEntity(row))
                    } else {
                        // Application associations are local authorizations, never portable.
                        db.entries().unlink(id)
                        db.entries().save(row)
                    }
                    if (meta != null) db.saveWalletRow(meta) else db.wallet().remove(metadataId)
                    db.entries().mark(BackupChange(if (draft) metadataId else id))
                }
                count++
            } finally { password.fill(0) }
        }

        private suspend fun wallet(input: DataInputStream) {
            val row = WalletRow(input.text(256), input.text(16), input.text(ROW_LIMIT))
            require(row.kind != "pass" && lastWallet < row.id)
            lastWallet = row.id
            val ids = row.checkedFiles()
            val dao = db.wallet()
            val save = overwrite != null && (overwrite || dao.get(row.id) == null)
            if (save) dao.releaseAll(row.id)
            for (id in ids) {
                val length = input.readLong()
                require(length in 1..FILE_LIMIT)
                if (save) dao.insertFile(Attachment(id, length, null))
                var left = length
                var seq = 0
                while (left > 0) {
                    checkActive(generation)
                    val block = reader.frame()
                    try {
                        require(block.size.toLong() == minOf(left, BLOCK_BYTES.toLong()))
                        if (save) dao.insertBlock(AttachmentBlock(id, seq++, block))
                        left -= block.size
                    } finally { block.fill(0) }
                }
            }
            if (save) db.saveWalletRow(row)
            if (save || overwrite == null) count++
        }
    }
}
