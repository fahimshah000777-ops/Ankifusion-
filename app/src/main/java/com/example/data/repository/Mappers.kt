package com.example.data.repository

import com.example.data.local.AnkiProfileEntity
import com.example.data.local.DeckWithCounts
import com.example.data.local.FlashcardWithDeckAndNotes
import com.example.data.local.QuickNoteEntity
import com.example.data.local.ReviewHistoryEntity
import com.example.data.local.UserPreferencesEntity
import com.example.domain.model.AccountFilter
import com.example.domain.model.AnkiProfile
import com.example.domain.model.Deck
import com.example.domain.model.Flashcard
import com.example.domain.model.NoteSyncStatus
import com.example.domain.model.ProfileSourceType
import com.example.domain.model.QuickNote
import com.example.domain.model.ReviewRating
import com.example.domain.model.ReviewRecord
import com.example.domain.model.ReviewSyncState
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun AnkiProfileEntity.toDomain(): AnkiProfile = AnkiProfile(
    accountId = accountId,
    displayName = displayName,
    sourceType = ProfileSourceType.fromRaw(sourceType),
    ankiDroidProfileTag = ankiDroidProfileTag,
    isConnected = isConnected,
    lastSyncedAt = lastSyncedAt,
    collectionUploadConsent = collectionUploadConsent,
    totalCardsImported = totalCardsImported,
    updatedAt = updatedAt
)

fun DeckWithCounts.toDomain(): Deck = Deck(
    deckId = deck.deckId,
    accountId = deck.accountId,
    sourceDeckId = deck.sourceDeckId,
    name = deck.name,
    description = deck.description,
    sourceType = ProfileSourceType.fromRaw(deck.sourceType),
    isSourceAvailable = deck.isSourceAvailable,
    totalCards = totalCards,
    dueCards = dueCards,
    updatedAt = deck.updatedAt
)

fun QuickNoteEntity.toDomain(): QuickNote = QuickNote(
    noteId = noteId,
    cardId = cardId,
    accountId = accountId,
    sourceNoteId = sourceNoteId,
    content = content,
    createdAt = createdAt,
    updatedAt = updatedAt,
    ankiSyncStatus = NoteSyncStatus.fromRaw(ankiSyncStatus),
    isCloudSynced = cloudSyncStatus == "SYNCED"
)

fun FlashcardWithDeckAndNotes.toDomain(): Flashcard = Flashcard(
    cardId = card.cardId,
    accountId = card.accountId,
    deckId = card.deckId,
    deckName = deck?.name ?: "Imported Deck",
    sourceCardId = card.sourceCardId,
    sourceNoteId = card.sourceNoteId,
    sourceCardOrd = card.sourceCardOrd,
    sourceType = ProfileSourceType.fromRaw(card.sourceType),
    frontContent = card.frontContent,
    backContent = card.backContent,
    tags = card.tags,
    dueTimestamp = card.dueTimestamp,
    originalAnkiDueRaw = card.originalAnkiDueRaw,
    originalAnkiIntervalDays = card.originalAnkiIntervalDays,
    originalAnkiEaseFactor = card.originalAnkiEaseFactor,
    originalAnkiReps = card.originalAnkiReps,
    originalAnkiLapses = card.originalAnkiLapses,
    originalAnkiQueue = card.originalAnkiQueue,
    isDueNow = card.isDueNow,
    localSessionReviewedAt = card.localSessionReviewedAt,
    reviewSyncState = ReviewSyncState.fromRaw(card.reviewSyncState),
    isSourceDeleted = card.isSourceDeleted,
    quickNotes = notes
        .filter { !it.isDeleted }
        .sortedBy { it.createdAt }
        .map { it.toDomain() },
    updatedAt = card.updatedAt
)

fun ReviewHistoryEntity.toDomain(): ReviewRecord = ReviewRecord(
    reviewId = reviewId,
    cardId = cardId,
    accountId = accountId,
    deckId = deckId,
    rating = ReviewRating.fromEase(rating),
    timeTakenMs = timeTakenMs,
    reviewedAt = reviewedAt,
    dayKey = dayKey,
    isSyncedToAnkiDroid = isSyncedToAnkiDroid,
    isSyncedToCloud = isSyncedToCloud,
    preservedOriginalIntervalDays = preservedOriginalIntervalDays,
    preservedOriginalEaseFactor = preservedOriginalEaseFactor
)

fun UserPreferencesEntity.toDomain(): UserPreferences = UserPreferences(
    activeAccountFilter = AccountFilter.fromRaw(activeAccountFilter),
    autoSyncEnabled = autoSyncEnabled,
    wifiOnlySync = wifiOnlySync,
    showDueBadgesInWidget = showDueBadgesInWidget,
    syncFullCollectionAllowed = syncFullCollectionAllowed,
    themeMode = ThemeMode.fromRaw(themeMode),
    updatedAt = updatedAt
)

object ContentHashUtil {
    fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun cardHash(accountId: String, front: String, back: String): String {
        val normalizedFront = front.trim().replace(Regex("\\s+"), " ").lowercase()
        val normalizedBack = back.trim().replace(Regex("\\s+"), " ").lowercase()
        return sha256("$accountId::$normalizedFront::$normalizedBack")
    }

    fun currentDayKey(epochMillis: Long = System.currentTimeMillis()): String {
        return Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(DateTimeFormatter.ISO_LOCAL_DATE)
    }
}
