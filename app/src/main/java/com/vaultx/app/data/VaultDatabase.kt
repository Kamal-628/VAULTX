package com.vaultx.app.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [VaultDocument::class, VaultDocumentFile::class],
    version = 1,
    exportSchema = true
)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun dao(): VaultDao
}
