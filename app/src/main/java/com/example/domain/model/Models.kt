package com.example.domain.model

import kotlinx.serialization.Serializable

enum class AccountSlot(val id: String, val defaultLabel: String, val badgeCode: String) {
    ACCOUNT_A("ACCOUNT_A", "Account A", "A"),
    ACCOUNT_B("ACCOUNT_B", "Account B", "B");

    companion object {
        fun fromId(raw: String): AccountSlot =
            entries.firstOrNull { it.id == raw } ?: ACCOUNT_A
    }
}

enum class ProfileSourceType {
    UNCONFIGURED,
    ANKIDROID,
    APKG,
    CSV;

    companion object {
        fun fromRaw(raw: String): ProfileSourceType =
            entries.firstOrNull { it.name == raw } ?: UNCONFIGURED
    }
}

enum class ReviewRating(val ankiEase: Int, val label: String) {
    AGAIN(1, "Again"),
    HARD(2, "Hard"),
    GOOD(3, "Good"),
    EASY(4, "Easy");

    companion object {
        fun fromEase(ease: Int): ReviewRating =
            entries.firstOrNull { it.ankiEase == ease } ?: GOOD
    }
}

enum class ReviewSyncState {
    SYNCED,
    LOCAL_ONLY,
    PENDING_ANKIDROID,
    UNAVAILABLE_SOURCE;

    companion object {
        fun fromRaw(raw: String): ReviewSyncState =
            entries.firstOrNull { it.name == raw } ?: LOCAL_ONLY
    }
}

enum class NoteSyncStatus {
    LOCAL_ONLY,
    PENDING_SYNC,
    SYNCED,
    UNSUPPORTED;

    companion object {
        fun fromRaw(raw: String): NoteSyncStatus =
            entries.firstOrNull { it.name == raw } ?: LOCAL_ONLY
    }
}

enum class AccountFilter(val label: String) {
    ALL("All"),
    ACCOUNT_A("Account A"),
    ACCOUNT_B("Account B");

    companion object {
        fun fromRaw(raw: String): AccountFilter =
            entries.firstOrNull { it.name == raw } ?: ALL
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromRaw(raw: String): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

@Serializable
data class AnkiProfile(
    val accountId: String,
    val displayName: String,
    val sourceType: ProfileSourceType,
    val ankiDroidProfileTag: String? = null,
    val isConnected: Boolean = false,
    val lastSyncedAt: Long = 0L,
    val collectionUploadConsent: Boolean = false,
    val totalCardsImported: Int = 0,
    val updatedAt: Long = 0L
)

@Serializable
data class Deck(
    val deckId: String,
    val accountId: String,
    val sourceDeckId: String,
    val name: String,
    val description: String = "",
    val sourceType: ProfileSourceType,
    val isSourceAvailable: Boolean = true,
    val totalCards: Int = 0,
    val dueCards: Int = 0,
    val updatedAt: Long = 0L
)

@Serializable
data class QuickNote(
    val noteId: String,
    val cardId: String,
    val accountId: String,
    val sourceNoteId: String,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long,
    val ankiSyncStatus: NoteSyncStatus,
    val isCloudSynced: Boolean = false
)

@Serializable
data class Flashcard(
    val cardId: String,
    val accountId: String,
    val deckId: String,
    val deckName: String,
    val sourceCardId: String,
    val sourceNoteId: String,
    val sourceCardOrd: Int,
    val sourceType: ProfileSourceType,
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
    val reviewSyncState: ReviewSyncState = ReviewSyncState.SYNCED,
    val isSourceDeleted: Boolean = false,
    val quickNotes: List<QuickNote> = emptyList(),
    val updatedAt: Long = 0L
) {
    val accountSlot: AccountSlot get() = AccountSlot.fromId(accountId)

    fun renderedBackWithNotes(): String {
        if (quickNotes.isEmpty()) return backContent
        val notesBlock = quickNotes.joinToString("\n\n") { note ->
            "[Quick Note] ${note.content}"
        }
        return if (backContent.isBlank()) notesBlock else "$backContent\n\n---\n$notesBlock"
    }
}

@Serializable
data class ReviewRecord(
    val reviewId: String,
    val cardId: String,
    val accountId: String,
    val deckId: String,
    val rating: ReviewRating,
    val timeTakenMs: Long,
    val reviewedAt: Long,
    val dayKey: String,
    val isSyncedToAnkiDroid: Boolean,
    val isSyncedToCloud: Boolean,
    val preservedOriginalIntervalDays: Int,
    val preservedOriginalEaseFactor: Int
)

@Serializable
data class DashboardStats(
    val totalDueCount: Int = 0,
    val accountADueCount: Int = 0,
    val accountBDueCount: Int = 0,
    val reviewedTodayCount: Int = 0,
    val pendingSyncOperations: Int = 0,
    val lastCloudSyncAt: Long = 0L
)

@Serializable
data class UserPreferences(
    val activeAccountFilter: AccountFilter = AccountFilter.ALL,
    val autoSyncEnabled: Boolean = true,
    val wifiOnlySync: Boolean = false,
    val showDueBadgesInWidget: Boolean = true,
    val syncFullCollectionAllowed: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val updatedAt: Long = 0L
)

@Serializable
data class ImportSummary(
    val accountId: String,
    val sourceType: ProfileSourceType,
    val decksImported: Int,
    val cardsImported: Int,
    val duplicatesSkipped: Int,
    val message: String
)

@Serializable
data class SyncResultSummary(
    val success: Boolean,
    val pushedCount: Int,
    val pulledCount: Int,
    val conflictsResolved: Int,
    val ankiDroidSyncedCount: Int,
    val pendingRemaining: Int,
    val message: String
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
