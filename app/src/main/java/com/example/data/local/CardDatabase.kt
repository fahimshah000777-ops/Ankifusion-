package com.example.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AnkiProfileEntity::class,
        DeckEntity::class,
        FlashcardEntity::class,
        ReviewHistoryEntity::class,
        QuickNoteEntity::class,
        SyncOperationEntity::class,
        UserPreferencesEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CardDatabase : RoomDatabase() {
    abstract fun cardDao(): CardDao

    companion object {
        const val DATABASE_NAME = "ankifusion_companion.db"

        /**
         * Explicit migration strategy template for schema evolution (e.g., v1 -> v2).
         * Add new Migration(n, n+1) objects here and register via .addMigrations(...)
         * without relying on destructive fallback.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Reserved for future additive schema changes (e.g., ALTER TABLE flashcards ADD COLUMN ...)
            }
        }
    }
}
