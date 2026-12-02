package com.localvault.data.local

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [EntryEntity::class, EntryDraftEntity::class, BackupChange::class, AppLink::class], version = 3, exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun entries(): EntryDao
}
