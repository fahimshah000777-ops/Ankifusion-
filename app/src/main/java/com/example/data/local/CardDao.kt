package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CardDao {

    // --- Profiles ---
    @Query("SELECT * FROM anki_profiles ORDER BY accountId ASC")
    fun observeProfiles(): Flow<List<AnkiProfileEntity>>

    @Query("SELECT * FROM anki_profiles ORDER BY accountId ASC")
    suspend fun getAllProfiles(): List<AnkiProfileEntity>

    @Query("SELECT * FROM anki_profiles WHERE accountId = :accountId LIMIT 1")
    suspend fun getProfileById(accountId: String): AnkiProfileEntity?

    @Upsert
    suspend fun upsertProfile(profile: AnkiProfileEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProfilesIfAbsent(profiles: List<AnkiProfileEntity>)

    // --- Decks ---
    @Query(
        """
        SELECT d.*, 
               COUNT(CASE WHEN c.isSourceDeleted = 0 THEN 1 END) AS totalCards,
               COUNT(CASE WHEN c.isDueNow = 1 AND c.isSourceDeleted = 0 THEN 1 END) AS dueCards
        FROM decks d
        LEFT JOIN flashcards c ON d.deckId = c.deckId
        WHERE (:accountFilter = 'ALL' OR d.accountId = :accountFilter)
        GROUP BY d.deckId
        ORDER BY d.accountId ASC, d.name ASC
        """
    )
    fun observeDecksWithCounts(accountFilter: String): Flow<List<DeckWithCounts>>

    @Query("SELECT * FROM decks WHERE accountId = :accountId")
    suspend fun getDecksForAccount(accountId: String): List<DeckEntity>

    @Query("SELECT * FROM decks")
    suspend fun getAllDecks(): List<DeckEntity>

    @Upsert
    suspend fun upsertDecks(decks: List<DeckEntity>)

    @Query("UPDATE decks SET isSourceAvailable = 0, updatedAt = :now WHERE accountId = :accountId AND deckId NOT IN (:activeDeckIds)")
    suspend fun markMissingDecksUnavailable(accountId: String, activeDeckIds: List<String>, now: Long)

    @Query("DELETE FROM decks WHERE accountId = :accountId")
    suspend fun deleteDecksForAccount(accountId: String)

    // --- Flashcards ---
    @Transaction
    @Query(
        """
        SELECT * FROM flashcards
        WHERE isDueNow = 1
          AND isSourceDeleted = 0
          AND (:accountFilter = 'ALL' OR accountId = :accountFilter)
          AND (:deckId IS NULL OR deckId = :deckId)
        ORDER BY dueTimestamp ASC, updatedAt ASC
        """
    )
    fun observeDueFlashcards(accountFilter: String, deckId: String? = null): Flow<List<FlashcardWithDeckAndNotes>>

    @Transaction
    @Query(
        """
        SELECT * FROM flashcards
        WHERE isDueNow = 1
          AND isSourceDeleted = 0
          AND (:accountFilter = 'ALL' OR accountId = :accountFilter)
        ORDER BY dueTimestamp ASC, updatedAt ASC
        LIMIT 1
        """
    )
    suspend fun getNextDueFlashcard(accountFilter: String): FlashcardWithDeckAndNotes?

    @Transaction
    @Query("SELECT * FROM flashcards WHERE cardId = :cardId LIMIT 1")
    suspend fun getFlashcardWithDetails(cardId: String): FlashcardWithDeckAndNotes?

    @Query("SELECT * FROM flashcards WHERE cardId = :cardId LIMIT 1")
    suspend fun getFlashcardById(cardId: String): FlashcardEntity?

    @Query("SELECT * FROM flashcards WHERE accountId = :accountId")
    suspend fun getFlashcardsForAccount(accountId: String): List<FlashcardEntity>

    @Query("SELECT * FROM flashcards")
    suspend fun getAllFlashcards(): List<FlashcardEntity>

    @Query("SELECT contentHash FROM flashcards WHERE accountId = :accountId")
    suspend fun getContentHashesForAccount(accountId: String): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM flashcards WHERE accountId = :accountId AND (sourceCardId = :sourceCardId OR contentHash = :contentHash))")
    suspend fun existsCardInAccount(accountId: String, sourceCardId: String, contentHash: String): Boolean

    @Upsert
    suspend fun upsertFlashcards(cards: List<FlashcardEntity>)

    @Update
    suspend fun updateFlashcard(card: FlashcardEntity)

    @Query("SELECT COUNT(*) FROM flashcards WHERE isDueNow = 1 AND isSourceDeleted = 0")
    fun observeTotalDueCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM flashcards WHERE accountId = :accountId AND isDueNow = 1 AND isSourceDeleted = 0")
    fun observeAccountDueCount(accountId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM flashcards WHERE accountId = :accountId AND isSourceDeleted = 0")
    suspend fun countActiveCardsForAccount(accountId: String): Int

    @Query("UPDATE flashcards SET isSourceDeleted = 1, isDueNow = 0, reviewSyncState = 'UNAVAILABLE_SOURCE', updatedAt = :now WHERE accountId = :accountId AND cardId NOT IN (:activeCardIds)")
    suspend fun markMissingCardsDeleted(accountId: String, activeCardIds: List<String>, now: Long)

    // --- Review History ---
    @Query("SELECT * FROM review_history ORDER BY reviewedAt DESC LIMIT :limit")
    fun observeRecentReviews(limit: Int = 50): Flow<List<ReviewHistoryEntity>>

    @Query("SELECT COUNT(*) FROM review_history WHERE dayKey = :dayKey")
    fun observeTodayReviewCount(dayKey: String): Flow<Int>

    @Query("SELECT EXISTS(SELECT 1 FROM review_history WHERE cardId = :cardId AND reviewedAt >= :sinceMillis)")
    suspend fun hasRecentReview(cardId: String, sinceMillis: Long): Boolean

    @Query("SELECT * FROM review_history WHERE isSyncedToCloud = 0")
    suspend fun getUnsyncedReviews(): List<ReviewHistoryEntity>

    @Query("SELECT * FROM review_history")
    suspend fun getAllReviews(): List<ReviewHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReview(review: ReviewHistoryEntity)

    @Query("UPDATE review_history SET isSyncedToAnkiDroid = 1 WHERE reviewId = :reviewId")
    suspend fun markReviewSyncedToAnkiDroid(reviewId: String)

    @Query("UPDATE review_history SET isSyncedToCloud = 1 WHERE reviewId IN (:reviewIds)")
    suspend fun markReviewsSyncedToCloud(reviewIds: List<String>)

    // --- Quick Notes ---
    @Query("SELECT * FROM quick_notes WHERE cardId = :cardId AND isDeleted = 0 ORDER BY createdAt ASC")
    fun observeNotesForCard(cardId: String): Flow<List<QuickNoteEntity>>

    @Query("SELECT * FROM quick_notes WHERE noteId = :noteId LIMIT 1")
    suspend fun getNoteById(noteId: String): QuickNoteEntity?

    @Query("SELECT * FROM quick_notes WHERE cloudSyncStatus != 'SYNCED'")
    suspend fun getUnsyncedNotes(): List<QuickNoteEntity>

    @Query("SELECT * FROM quick_notes")
    suspend fun getAllNotes(): List<QuickNoteEntity>

    @Upsert
    suspend fun upsertQuickNote(note: QuickNoteEntity)

    @Query("UPDATE quick_notes SET isDeleted = 1, cloudSyncStatus = 'PENDING', updatedAt = :now WHERE noteId = :noteId")
    suspend fun softDeleteQuickNote(noteId: String, now: Long)

    @Query("UPDATE quick_notes SET ankiSyncStatus = :status, updatedAt = :now WHERE noteId = :noteId")
    suspend fun updateQuickNoteAnkiStatus(noteId: String, status: String, now: Long)

    @Query("UPDATE quick_notes SET cloudSyncStatus = 'SYNCED' WHERE noteId IN (:noteIds)")
    suspend fun markNotesSyncedToCloud(noteIds: List<String>)

    // --- Sync Operations ---
    @Query("SELECT COUNT(*) FROM sync_operations WHERE status IN ('PENDING', 'FAILED')")
    fun observePendingSyncCount(): Flow<Int>

    @Query("SELECT * FROM sync_operations WHERE status IN ('PENDING', 'FAILED') ORDER BY createdAt ASC")
    suspend fun getPendingSyncOperations(): List<SyncOperationEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueueSyncOperation(operation: SyncOperationEntity): Long

    @Query("UPDATE sync_operations SET status = :status, retryCount = :retryCount, lastError = :lastError, updatedAt = :now WHERE operationId = :operationId")
    suspend fun updateSyncOperationStatus(
        operationId: String,
        status: String,
        retryCount: Int,
        lastError: String?,
        now: Long
    )

    @Query("DELETE FROM sync_operations WHERE status = 'COMPLETED'")
    suspend fun purgeCompletedSyncOperations()

    // --- Preferences ---
    @Query("SELECT * FROM user_preferences WHERE id = 1")
    fun observePreferences(): Flow<UserPreferencesEntity?>

    @Query("SELECT * FROM user_preferences WHERE id = 1")
    suspend fun getPreferences(): UserPreferencesEntity?

    @Upsert
    suspend fun upsertPreferences(prefs: UserPreferencesEntity)

    // --- Transactions ---
    @Transaction
    suspend fun importAccountCollectionTransaction(
        profile: AnkiProfileEntity,
        decks: List<DeckEntity>,
        cards: List<FlashcardEntity>,
        markMissingAsDeleted: Boolean,
        now: Long
    ) {
        upsertProfile(profile)
        if (decks.isNotEmpty()) {
            upsertDecks(decks)
        }
        if (cards.isNotEmpty()) {
            upsertFlashcards(cards)
        }
        if (markMissingAsDeleted && decks.isNotEmpty()) {
            markMissingDecksUnavailable(profile.accountId, decks.map { it.deckId }, now)
        }
        if (markMissingAsDeleted && cards.isNotEmpty()) {
            markMissingCardsDeleted(profile.accountId, cards.map { it.cardId }, now)
        }
        val activeCount = countActiveCardsForAccount(profile.accountId)
        upsertProfile(profile.copy(totalCardsImported = activeCount, updatedAt = now))
    }

    @Transaction
    suspend fun recordReviewTransaction(
        updatedCard: FlashcardEntity,
        review: ReviewHistoryEntity,
        syncOperations: List<SyncOperationEntity>
    ) {
        updateFlashcard(updatedCard)
        insertReview(review)
        syncOperations.forEach { enqueueSyncOperation(it) }
    }

    @Transaction
    suspend fun saveQuickNoteTransaction(
        note: QuickNoteEntity,
        syncOperations: List<SyncOperationEntity>
    ) {
        upsertQuickNote(note)
        syncOperations.forEach { enqueueSyncOperation(it) }
    }
}
