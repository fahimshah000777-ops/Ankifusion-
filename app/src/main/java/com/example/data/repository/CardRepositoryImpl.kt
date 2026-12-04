package com.example.data.repository

import com.example.data.anki.AnkiDroidProvider
import com.example.data.local.AnkiProfileEntity
import com.example.data.local.CardDao
import com.example.data.local.QuickNoteEntity
import com.example.data.local.ReviewHistoryEntity
import com.example.data.local.SyncOperationEntity
import com.example.domain.model.AccountFilter
import com.example.domain.model.AccountSlot
import com.example.domain.model.AnkiProfile
import com.example.domain.model.DashboardStats
import com.example.domain.model.Deck
import com.example.domain.model.Flashcard
import com.example.domain.model.NoteSyncStatus
import com.example.domain.model.ProfileSourceType
import com.example.domain.model.QuickNote
import com.example.domain.model.ReviewRating
import com.example.domain.model.ReviewRecord
import com.example.domain.model.ReviewSyncState
import com.example.domain.repository.CardRepository
import com.example.domain.repository.PreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CardRepositoryImpl @Inject constructor(
    private val cardDao: CardDao,
    private val ankiDroidProvider: AnkiDroidProvider,
    private val preferencesRepository: PreferencesRepository
) : CardRepository {

    override fun observeProfiles(): Flow<List<AnkiProfile>> =
        cardDao.observeProfiles().map { list -> list.map { it.toDomain() } }

    override fun observeDecks(accountFilter: AccountFilter): Flow<List<Deck>> =
        cardDao.observeDecksWithCounts(accountFilter.name).map { list -> list.map { it.toDomain() } }

    override fun observeDueFlashcards(accountFilter: AccountFilter, deckId: String?): Flow<List<Flashcard>> =
        cardDao.observeDueFlashcards(accountFilter.name, deckId).map { list -> list.map { it.toDomain() } }

    override fun observeDashboardStats(): Flow<DashboardStats> {
        val todayKey = ContentHashUtil.currentDayKey()
        return combine(
            cardDao.observeTotalDueCount(),
            cardDao.observeAccountDueCount(AccountSlot.ACCOUNT_A.id),
            cardDao.observeAccountDueCount(AccountSlot.ACCOUNT_B.id),
            cardDao.observeTodayReviewCount(todayKey),
            cardDao.observePendingSyncCount(),
            preferencesRepository.observePreferences()
        ) { values ->
            DashboardStats(
                totalDueCount = values[0] as Int,
                accountADueCount = values[1] as Int,
                accountBDueCount = values[2] as Int,
                reviewedTodayCount = values[3] as Int,
                pendingSyncOperations = values[4] as Int,
                lastCloudSyncAt = (values[5] as com.example.domain.model.UserPreferences).updatedAt
            )
        }
    }

    override fun observeRecentReviews(limit: Int): Flow<List<ReviewRecord>> =
        cardDao.observeRecentReviews(limit).map { list -> list.map { it.toDomain() } }

    override suspend fun ensureDefaultProfiles() {
        val now = System.currentTimeMillis()
        cardDao.insertProfilesIfAbsent(
            listOf(
                AnkiProfileEntity(
                    accountId = AccountSlot.ACCOUNT_A.id,
                    displayName = "Account A · Primary",
                    sourceType = ProfileSourceType.UNCONFIGURED.name,
                    updatedAt = now
                ),
                AnkiProfileEntity(
                    accountId = AccountSlot.ACCOUNT_B.id,
                    displayName = "Account B · Secondary",
                    sourceType = ProfileSourceType.UNCONFIGURED.name,
                    updatedAt = now
                )
            )
        )
    }

    override suspend fun getNextDueFlashcard(accountFilter: AccountFilter): Flashcard? =
        cardDao.getNextDueFlashcard(accountFilter.name)?.toDomain()

    override suspend fun getFlashcardById(cardId: String): Flashcard? =
        cardDao.getFlashcardWithDetails(cardId)?.toDomain()

    override suspend fun updateProfileConfig(
        accountSlot: AccountSlot,
        displayName: String,
        collectionUploadConsent: Boolean
    ): Result<Unit> = runCatching {
        val sanitizedName = displayName.trim().take(48)
        require(sanitizedName.isNotBlank()) { "Profile name cannot be blank" }
        val now = System.currentTimeMillis()
        val current = cardDao.getProfileById(accountSlot.id)
            ?: AnkiProfileEntity(
                accountId = accountSlot.id,
                displayName = sanitizedName,
                sourceType = ProfileSourceType.UNCONFIGURED.name
            )
        cardDao.upsertProfile(
            current.copy(
                displayName = sanitizedName,
                collectionUploadConsent = collectionUploadConsent,
                updatedAt = now
            )
        )
    }

    /**
     * Records a review locally immediately without inventing or replacing Anki's scheduling algorithm.
     * Preserves original Anki interval/ease/due metadata, prevents duplicate rapid submissions,
     * attempts live AnkiDroid ContentProvider submission if sourced from AnkiDroid, and queues
     * pending sync operations for retry + cloud sync.
     */
    override suspend fun submitReview(
        cardId: String,
        rating: ReviewRating,
        timeTakenMs: Long
    ): Result<ReviewRecord> = runCatching {
        val now = System.currentTimeMillis()
        val card = cardDao.getFlashcardById(cardId)
            ?: throw IllegalStateException("Flashcard $cardId not found")

        // Duplicate submission guard: reject double-taps within 1500ms for the same card
        if (cardDao.hasRecentReview(cardId, now - 1500L)) {
            throw IllegalStateException("Duplicate review submission prevented")
        }

        val reviewId = UUID.randomUUID().toString()
        val dayKey = ContentHashUtil.currentDayKey(now)
        val isAnkiDroidCard = card.sourceType == ProfileSourceType.ANKIDROID.name

        // Attempt AnkiDroid ContentProvider rating submission when sourced from AnkiDroid
        val ankiWriteOutcome = if (isAnkiDroidCard) {
            ankiDroidProvider.submitReview(
                sourceNoteId = card.sourceNoteId,
                cardOrd = card.sourceCardOrd,
                ease = rating.ankiEase,
                timeTakenMs = timeTakenMs
            )
        } else {
            AnkiDroidProvider.AnkiWriteOutcome.NotInstalled
        }

        val syncedToAnkiDroid = ankiWriteOutcome is AnkiDroidProvider.AnkiWriteOutcome.Synced
        val nextReviewSyncState = when {
            isAnkiDroidCard && syncedToAnkiDroid -> ReviewSyncState.SYNCED.name
            isAnkiDroidCard -> ReviewSyncState.PENDING_ANKIDROID.name
            else -> ReviewSyncState.LOCAL_ONLY.name
        }

        // Preserve original Anki scheduling columns untouched; only update local session due flag
        val keepInSessionQueue = rating == ReviewRating.AGAIN
        val updatedCard = card.copy(
            isDueNow = keepInSessionQueue,
            dueTimestamp = if (keepInSessionQueue) now + 60_000L else card.dueTimestamp,
            localSessionReviewedAt = now,
            reviewSyncState = nextReviewSyncState,
            updatedAt = now
        )

        val reviewEntity = ReviewHistoryEntity(
            reviewId = reviewId,
            cardId = card.cardId,
            accountId = card.accountId,
            deckId = card.deckId,
            sourceCardId = card.sourceCardId,
            sourceNoteId = card.sourceNoteId,
            rating = rating.ankiEase,
            timeTakenMs = timeTakenMs.coerceAtLeast(100L),
            reviewedAt = now,
            dayKey = dayKey,
            isSyncedToAnkiDroid = syncedToAnkiDroid,
            isSyncedToCloud = false,
            preservedOriginalIntervalDays = card.originalAnkiIntervalDays,
            preservedOriginalEaseFactor = card.originalAnkiEaseFactor
        )

        val queuedOps = mutableListOf<SyncOperationEntity>()

        if (isAnkiDroidCard && !syncedToAnkiDroid) {
            val payload = JSONObject().apply {
                put("reviewId", reviewId)
                put("sourceNoteId", card.sourceNoteId)
                put("cardOrd", card.sourceCardOrd)
                put("ease", rating.ankiEase)
                put("timeTakenMs", timeTakenMs)
            }.toString()
            queuedOps.add(
                SyncOperationEntity(
                    operationId = UUID.randomUUID().toString(),
                    targetSystem = "ANKIDROID",
                    operationType = "SUBMIT_REVIEW",
                    accountId = card.accountId,
                    entityId = reviewId,
                    payloadJson = payload,
                    dedupeKey = "ANKIDROID_REVIEW_${card.cardId}_${dayKey}_${now / 2000L}",
                    createdAt = now,
                    updatedAt = now
                )
            )
        }

        queuedOps.add(
            SyncOperationEntity(
                operationId = UUID.randomUUID().toString(),
                targetSystem = "FIRESTORE",
                operationType = "PUSH_REVIEW",
                accountId = card.accountId,
                entityId = reviewId,
                payloadJson = JSONObject().apply {
                    put("reviewId", reviewId)
                    put("cardId", card.cardId)
                }.toString(),
                dedupeKey = "FIRESTORE_REVIEW_$reviewId",
                createdAt = now,
                updatedAt = now
            )
        )

        cardDao.recordReviewTransaction(updatedCard, reviewEntity, queuedOps)
        reviewEntity.toDomain()
    }

    override suspend fun addQuickNote(cardId: String, content: String): Result<QuickNote> = runCatching {
        val trimmed = content.trim()
        require(trimmed.isNotBlank()) { "Quick note cannot be empty" }
        require(trimmed.length <= 2000) { "Quick note exceeds 2000 character limit" }

        val card = cardDao.getFlashcardById(cardId)
            ?: throw IllegalStateException("Card $cardId not found")
        val now = System.currentTimeMillis()
        val noteId = UUID.randomUUID().toString()
        val isAnkiDroid = card.sourceType == ProfileSourceType.ANKIDROID.name

        val ankiStatus = if (isAnkiDroid) {
            when (ankiDroidProvider.appendQuickNoteToAnkiNote(card.sourceNoteId, trimmed)) {
                AnkiDroidProvider.AnkiWriteOutcome.Synced -> NoteSyncStatus.SYNCED
                AnkiDroidProvider.AnkiWriteOutcome.NotInstalled,
                AnkiDroidProvider.AnkiWriteOutcome.PermissionDenied,
                is AnkiDroidProvider.AnkiWriteOutcome.Failed -> NoteSyncStatus.PENDING_SYNC
            }
        } else {
            NoteSyncStatus.LOCAL_ONLY
        }

        val noteEntity = QuickNoteEntity(
            noteId = noteId,
            cardId = card.cardId,
            accountId = card.accountId,
            sourceNoteId = card.sourceNoteId,
            content = trimmed,
            createdAt = now,
            updatedAt = now,
            ankiSyncStatus = ankiStatus.name,
            cloudSyncStatus = "PENDING",
            isDeleted = false
        )

        val ops = mutableListOf<SyncOperationEntity>()
        if (isAnkiDroid && ankiStatus == NoteSyncStatus.PENDING_SYNC) {
            ops.add(
                SyncOperationEntity(
                    operationId = UUID.randomUUID().toString(),
                    targetSystem = "ANKIDROID",
                    operationType = "APPEND_QUICK_NOTE",
                    accountId = card.accountId,
                    entityId = noteId,
                    payloadJson = JSONObject().apply {
                        put("noteId", noteId)
                        put("sourceNoteId", card.sourceNoteId)
                        put("content", trimmed)
                    }.toString(),
                    dedupeKey = "ANKIDROID_NOTE_$noteId",
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        ops.add(
            SyncOperationEntity(
                operationId = UUID.randomUUID().toString(),
                targetSystem = "FIRESTORE",
                operationType = "PUSH_QUICK_NOTE",
                accountId = card.accountId,
                entityId = noteId,
                payloadJson = JSONObject().apply { put("noteId", noteId) }.toString(),
                dedupeKey = "FIRESTORE_NOTE_$noteId",
                createdAt = now,
                updatedAt = now
            )
        )

        cardDao.saveQuickNoteTransaction(noteEntity, ops)
        noteEntity.toDomain()
    }

    override suspend fun updateQuickNote(noteId: String, newContent: String): Result<QuickNote> = runCatching {
        val trimmed = newContent.trim()
        require(trimmed.isNotBlank()) { "Quick note cannot be empty" }
        require(trimmed.length <= 2000) { "Quick note exceeds 2000 character limit" }
        val existing = cardDao.getNoteById(noteId)
            ?: throw IllegalStateException("Quick note $noteId not found")
        val now = System.currentTimeMillis()
        val updated = existing.copy(
            content = trimmed,
            updatedAt = now,
            cloudSyncStatus = "PENDING"
        )
        cardDao.saveQuickNoteTransaction(
            updated,
            listOf(
                SyncOperationEntity(
                    operationId = UUID.randomUUID().toString(),
                    targetSystem = "FIRESTORE",
                    operationType = "PUSH_QUICK_NOTE",
                    accountId = existing.accountId,
                    entityId = noteId,
                    payloadJson = JSONObject().apply { put("noteId", noteId) }.toString(),
                    dedupeKey = "FIRESTORE_NOTE_EDIT_${noteId}_$now",
                    createdAt = now,
                    updatedAt = now
                )
            )
        )
        updated.toDomain()
    }

    override suspend fun deleteQuickNote(noteId: String): Result<Unit> = runCatching {
        val existing = cardDao.getNoteById(noteId)
            ?: throw IllegalStateException("Quick note $noteId not found")
        val now = System.currentTimeMillis()
        cardDao.softDeleteQuickNote(noteId, now)
        cardDao.enqueueSyncOperation(
            SyncOperationEntity(
                operationId = UUID.randomUUID().toString(),
                targetSystem = "FIRESTORE",
                operationType = "DELETE_QUICK_NOTE",
                accountId = existing.accountId,
                entityId = noteId,
                payloadJson = JSONObject().apply { put("noteId", noteId) }.toString(),
                dedupeKey = "FIRESTORE_NOTE_DELETE_$noteId",
                createdAt = now,
                updatedAt = now
            )
        )
    }

    override suspend fun resetLocalSessionQueue(): Result<Unit> = runCatching {
        val now = System.currentTimeMillis()
        val cards = cardDao.getAllFlashcards()
            .filter { !it.isSourceDeleted }
            .map { it.copy(isDueNow = true, updatedAt = now) }
        if (cards.isNotEmpty()) {
            cardDao.upsertFlashcards(cards)
        }
    }
}
