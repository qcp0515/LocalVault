package com.localvault.data.local

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [EntryEntity::class, EntryDraftEntity::class, BackupChange::class, AppLink::class,
        WalletRow::class, Attachment::class, AttachmentBlock::class],
    version = 4, exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4)],
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun entries(): EntryDao
    abstract fun wallet(): WalletDao
}
