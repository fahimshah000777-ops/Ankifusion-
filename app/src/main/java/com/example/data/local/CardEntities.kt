package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "anki_profiles")
data class AnkiProfileEntity(
    @PrimaryKey val accountId: String,
    val displayName: String,
    val sourceType: String,
    val ankiDroidProfileTag: String? = null,
    val isConnected: Boolean = false,
    val lastSyncedAt: Long = 0L,
    val collectionUploadConsent: Boolean = false,
    val totalCardsImported: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "decks",
    foreignKeys = [
        ForeignKey(
            entity = AnkiProfileEntity::class,
            parentColumns = ["accountId"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["accountId", "sourceDeckId"], unique = true)
    ]
)
data class DeckEntity(
    @PrimaryKey val deckId: String,
    val accountId: String,
    val sourceDeckId: String,
    val name: String,
    val description: String = "",
    val sourceType: String,
    val isSourceAvailable: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "flashcards",
    foreignKeys = [
        ForeignKey(
            entity = AnkiProfileEntity::class,
            parentColumns = ["accountId"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = DeckEntity::class,
            parentColumns = ["deckId"],
            childColumns = ["deckId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["accountId"]),
        Index(value = ["deckId"]),
        Index(value = ["accountId", "sourceCardId"], unique = true),
        Index(value = ["accountId", "contentHash"]),
        Index(value = ["isDueNow", "dueTimestamp"])
    ]
)
data class FlashcardEntity(
    @PrimaryKey val cardId: String,
    val accountId: String,
    val deckId: String,
    val sourceCardId: String,
    val sourceNoteId: String,
    val sourceCardOrd: Int = 0,
    val sourceType: String,
    val contentHash: String,
    val frontContent: String,
    val backContent: String,
    val tags: String = "",
    val dueTimestamp: Long,
    val originalAnkiDueRaw: Long = 0L,
    val originalAnkiIntervalDays: Int = 0,
    val originalAnkiEaseFactor: Int = 2500,
    val originalAnkiReps: Int = 0,
    val originalAnkiLapses: Int = 0,
    val originalAnkiQueue: Int = 0,
    val isDueNow: Boolean = true,
    val localSessionReviewedAt: Long? = null,
    val reviewSyncState: String = "SYNCED",
    val isSourceDeleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "review_history",
    foreignKeys = [
        ForeignKey(
            entity = FlashcardEntity::class,
            parentColumns = ["cardId"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["cardId"]),
        Index(value = ["accountId"]),
        Index(value = ["dayKey"]),
        Index(value = ["reviewedAt"])
    ]
)
data class ReviewHistoryEntity(
    @PrimaryKey val reviewId: String,
    val cardId: String,
    val accountId: String,
    val deckId: String,
    val sourceCardId: String,
    val sourceNoteId: String,
    val rating: Int,
    val timeTakenMs: Long,
    val reviewedAt: Long,
    val dayKey: String,
    val isSyncedToAnkiDroid: Boolean = false,
    val isSyncedToCloud: Boolean = false,
    val preservedOriginalIntervalDays: Int = 0,
    val preservedOriginalEaseFactor: Int = 2500
)

@Entity(
    tableName = "quick_notes",
    foreignKeys = [
        ForeignKey(
            entity = FlashcardEntity::class,
            parentColumns = ["cardId"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["cardId"]),
        Index(value = ["accountId"]),
        Index(value = ["createdAt"])
    ]
)
data class QuickNoteEntity(
    @PrimaryKey val noteId: String,
    val cardId: String,
    val accountId: String,
    val sourceNoteId: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long,
    val ankiSyncStatus: String = "LOCAL_ONLY",
    val cloudSyncStatus: String = "PENDING",
    val isDeleted: Boolean = false
)

@Entity(
    tableName = "sync_operations",
    indices = [
        Index(value = ["status"]),
        Index(value = ["accountId"]),
        Index(value = ["dedupeKey"], unique = true)
    ]
)
data class SyncOperationEntity(
    @PrimaryKey val operationId: String,
    val targetSystem: String,
    val operationType: String,
    val accountId: String,
    val entityId: String,
    val payloadJson: String,
    val dedupeKey: String,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val status: String = "PENDING",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "user_preferences")
data class UserPreferencesEntity(
    @PrimaryKey val id: Int = 1,
    val activeAccountFilter: String = "ALL",
    val autoSyncEnabled: Boolean = true,
    val wifiOnlySync: Boolean = false,
    val showDueBadgesInWidget: Boolean = true,
    val syncFullCollectionAllowed: Boolean = false,
    val themeMode: String = "SYSTEM",
    val updatedAt: Long = System.currentTimeMillis()
)

data class FlashcardWithDeckAndNotes(
    @Embedded val card: FlashcardEntity,
    @Relation(
        parentColumn = "deckId",
        entityColumn = "deckId"
    )
    val deck: DeckEntity?,
    @Relation(
        parentColumn = "cardId",
        entityColumn = "cardId"
    )
    val notes: List<QuickNoteEntity>
)

data class DeckWithCounts(
    @Embedded val deck: DeckEntity,
    val totalCards: Int,
    val dueCards: Int
)
