package com.localvault.domain.model

import java.io.Closeable

enum class EntryCategory { WEBSITE, APP, BANK_CARD, OTHER }

class EntrySummary(
    val id: String,
    val title: String,
    val username: String,
    val category: EntryCategory,
    val updatedAt: Long,
    val favorite: Boolean = false,
    val appPackage: String? = null,
    val website: String = "",
) {
    override fun toString() = "EntrySummary(REDACTED)"
}

/** Caller owns password bytes and must close this object after use. */
class VaultEntry(
    val id: String,
    val title: String,
    val username: String,
    val password: ByteArray,
    val website: String,
    val notes: String,
    val category: EntryCategory,
    val createdAt: Long,
    val updatedAt: Long,
    val favorite: Boolean = false,
) : Closeable {
    override fun close() = password.fill(0)
    override fun toString() = "VaultEntry(REDACTED)"
}
