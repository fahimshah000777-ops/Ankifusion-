package com.example.data.repository

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.anki.AnkiDroidProvider
import com.example.data.local.AnkiProfileEntity
import com.example.data.local.CardDao
import com.example.data.local.DeckEntity
import com.example.data.local.FlashcardEntity
import com.example.data.local.QuickNoteEntity
import com.example.data.local.ReviewHistoryEntity
import com.example.data.local.UserPreferencesEntity
import com.example.data.remote.FirebaseDataSource
import com.example.data.remote.SyncWorker
import com.example.domain.model.NoteSyncStatus
import com.example.domain.model.ReviewSyncState
import com.example.domain.model.SyncResultSummary
import com.example.domain.repository.PreferencesRepository
import com.example.domain.repository.SyncRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cardDao: CardDao,
    private val ankiDroidProvider: AnkiDroidProvider,
    private val firebaseDataSource: FirebaseDataSource,
    private val preferencesRepository: PreferencesRepository
) : SyncRepository {

    companion object {
        private const val PERIODIC_SYNC_WORK = "ankifusion_periodic_sync"
        private const val IMMEDIATE_SYNC_WORK = "ankifusion_immediate_sync"
    }

    private val _isSyncing = MutableStateFlow(false)
    override val isSyncing: Flow<Boolean> = _isSyncing.asStateFlow()

    private val _lastSyncMessage = MutableStateFlow<String?>(null)
    override val lastSyncMessage: Flow<String?> = _lastSyncMessage.asStateFlow()

    override suspend fun processPendingQueue(userId: String?): Result<SyncResultSummary> {
        val pending = cardDao.getPendingSyncOperations()
        var ankiSynced = 0
        var pushed = 0
        val now = System.currentTimeMillis()

        for (op in pending) {
            if (op.targetSystem == "ANKIDROID") {
                val success = executeAnkiDroidOp(op.operationType, op.payloadJson, op.entityId, now)
                if (success) {
                    ankiSynced++
                    cardDao.updateSyncOperationStatus(op.operationId, "COMPLETED", op.retryCount, null, now)
                } else {
                    cardDao.updateSyncOperationStatus(
                        op.operationId,
                        "FAILED",
                        op.retryCount + 1,
                        "AnkiDroid unavailable or permission missing",
                        now
                    )
                }
            } else if (op.targetSystem == "FIRESTORE" && !userId.isNullOrBlank()) {
                val ok = executeFirestoreQueueOp(userId, op.operationType, op.entityId)
                if (ok) {
                    pushed++
                    cardDao.updateSyncOperationStatus(op.operationId, "COMPLETED", op.retryCount, null, now)
                } else {
                    cardDao.updateSyncOperationStatus(
                        op.operationId,
                        "FAILED",
                        op.retryCount + 1,
                        "Firestore sync retry needed",
                        now
                    )
                }
            }
        }
        cardDao.purgeCompletedSyncOperations()
        val remaining = cardDao.getPendingSyncOperations().size
        return Result.success(
            SyncResultSummary(
                success = true,
                pushedCount = pushed,
                pulledCount = 0,
                conflictsResolved = 0,
                ankiDroidSyncedCount = ankiSynced,
                pendingRemaining = remaining,
                message = "Processed queue ($ankiSynced AnkiDroid, $pushed cloud)."
            )
        )
    }

    override suspend fun triggerFullSync(userId: String): Result<SyncResultSummary> {
        if (_isSyncing.value) {
            return Result.success(
                SyncResultSummary(true, 0, 0, 0, 0, cardDao.getPendingSyncOperations().size, "Sync already in progress")
            )
        }
        _isSyncing.value = true
        return try {
            val now = System.currentTimeMillis()
            val queueResult = processPendingQueue(userId).getOrThrow()
            var pushed = queueResult.pushedCount
            var pulled = 0
            var conflicts = 0

            val prefs = preferencesRepository.observePreferences().first()

            // 1. Push local profiles & reconcile timestamp-based conflicts
            val localProfiles = cardDao.getAllProfiles()
            localProfiles.forEach { profile ->
                val map = mapOf(
                    "accountId" to profile.accountId,
                    "displayName" to profile.displayName,
                    "sourceType" to profile.sourceType,
                    "ankiDroidProfileTag" to (profile.ankiDroidProfileTag ?: ""),
                    "connected" to profile.isConnected,
                    "collectionUploadConsent" to profile.collectionUploadConsent,
                    "totalCardsImported" to profile.totalCardsImported.toLong(),
                    "clientUpdatedAt" to profile.updatedAt
                )
                if (firebaseDataSource.upsertProfile(userId, map).isSuccess) pushed++
            }

            firebaseDataSource.fetchProfiles(userId).getOrNull()?.forEach { remote ->
                val local = cardDao.getProfileById(remote.accountId)
                if (local == null || remote.clientUpdatedAt > local.updatedAt) {
                    cardDao.upsertProfile(
                        AnkiProfileEntity(
                            accountId = remote.accountId,
                            displayName = remote.displayName.ifBlank { remote.accountId },
                            sourceType = remote.sourceType,
                            ankiDroidProfileTag = remote.ankiDroidProfileTag.ifBlank { null },
                            isConnected = remote.connected,
                            lastSyncedAt = now,
                            collectionUploadConsent = remote.collectionUploadConsent,
                            totalCardsImported = remote.totalCardsImported.toInt(),
                            updatedAt = remote.clientUpdatedAt
                        )
                    )
                    if (local != null) conflicts++ else pulled++
                }
            }

            // 2. Push & pull decks metadata
            val consentedAccounts = localProfiles
                .filter { it.collectionUploadConsent || prefs.syncFullCollectionAllowed }
                .map { it.accountId }
                .toSet()

            cardDao.getAllDecks().forEach { deck ->
                val payload = mapOf(
                    "deckId" to deck.deckId,
                    "accountId" to deck.accountId,
                    "sourceDeckId" to deck.sourceDeckId,
                    "name" to deck.name,
                    "description" to deck.description,
                    "sourceType" to deck.sourceType,
                    "sourceAvailable" to deck.isSourceAvailable,
                    "clientUpdatedAt" to deck.updatedAt
                )
                if (firebaseDataSource.upsertDeck(userId, deck.deckId, payload).isSuccess) pushed++
            }

            firebaseDataSource.fetchDecks(userId).getOrNull()?.forEach { remote ->
                val local = cardDao.getDecksForAccount(remote.accountId).firstOrNull { it.deckId == remote.deckId }
                if (local == null || remote.clientUpdatedAt > local.updatedAt) {
                    cardDao.upsertDecks(
                        listOf(
                            DeckEntity(
                                deckId = remote.deckId,
                                accountId = remote.accountId,
                                sourceDeckId = remote.sourceDeckId,
                                name = remote.name,
                                description = remote.description,
                                sourceType = remote.sourceType,
                                isSourceAvailable = remote.sourceAvailable,
                                createdAt = local?.createdAt ?: remote.clientUpdatedAt,
                                updatedAt = remote.clientUpdatedAt
                            )
                        )
                    )
                    if (local != null) conflicts++ else pulled++
                }
            }

            // 3. Cached flashcards sync: strictly requires explicit collection upload consent
            if (consentedAccounts.isNotEmpty()) {
                cardDao.getAllFlashcards()
                    .filter { it.accountId in consentedAccounts }
                    .forEach { card ->
                        val payload = mapOf(
                            "cardId" to card.cardId,
                            "accountId" to card.accountId,
                            "deckId" to card.deckId,
                            "sourceCardId" to card.sourceCardId,
                            "sourceNoteId" to card.sourceNoteId,
                            "sourceCardOrd" to card.sourceCardOrd.toLong(),
                            "sourceType" to card.sourceType,
                            "contentHash" to card.contentHash,
                            "frontContent" to card.frontContent,
                            "backContent" to card.backContent,
                            "tags" to card.tags,
                            "dueTimestamp" to card.dueTimestamp,
                            "originalAnkiDueRaw" to card.originalAnkiDueRaw,
                            "originalAnkiIntervalDays" to card.originalAnkiIntervalDays.toLong(),
                            "originalAnkiEaseFactor" to card.originalAnkiEaseFactor.toLong(),
                            "originalAnkiReps" to card.originalAnkiReps.toLong(),
                            "originalAnkiLapses" to card.originalAnkiLapses.toLong(),
                            "originalAnkiQueue" to card.originalAnkiQueue.toLong(),
                            "dueNow" to card.isDueNow,
                            "reviewSyncState" to card.reviewSyncState,
                            "sourceDeleted" to card.isSourceDeleted,
                            "clientUpdatedAt" to card.updatedAt
                        )
                        if (firebaseDataSource.upsertCard(userId, card.cardId, payload).isSuccess) pushed++
                    }
            }

            firebaseDataSource.fetchCards(userId).getOrNull()?.forEach { remote ->
                val local = cardDao.getFlashcardById(remote.cardId)
                // AnkiDroid local scheduling takes precedence for live ANKIDROID-sourced cards
                val localIsAnkiDroidTruth = local?.sourceType == "ANKIDROID" && local.reviewSyncState == "SYNCED"
                if (local == null) {
                    cardDao.upsertFlashcards(
                        listOf(
                            FlashcardEntity(
                                cardId = remote.cardId,
                                accountId = remote.accountId,
                                deckId = remote.deckId,
                                sourceCardId = remote.sourceCardId,
                                sourceNoteId = remote.sourceNoteId,
                                sourceCardOrd = remote.sourceCardOrd.toInt(),
                                sourceType = remote.sourceType,
                                contentHash = remote.contentHash,
                                frontContent = remote.frontContent,
                                backContent = remote.backContent,
                                tags = remote.tags,
                                dueTimestamp = remote.dueTimestamp,
                                originalAnkiDueRaw = remote.originalAnkiDueRaw,
                                originalAnkiIntervalDays = remote.originalAnkiIntervalDays.toInt(),
                                originalAnkiEaseFactor = remote.originalAnkiEaseFactor.toInt(),
                                originalAnkiReps = remote.originalAnkiReps.toInt(),
                                originalAnkiLapses = remote.originalAnkiLapses.toInt(),
                                originalAnkiQueue = remote.originalAnkiQueue.toInt(),
                                isDueNow = remote.dueNow,
                                reviewSyncState = remote.reviewSyncState,
                                isSourceDeleted = remote.sourceDeleted,
                                createdAt = remote.clientUpdatedAt,
                                updatedAt = remote.clientUpdatedAt
                            )
                        )
                    )
                    pulled++
                } else if (!localIsAnkiDroidTruth && remote.clientUpdatedAt > local.updatedAt) {
                    cardDao.updateFlashcard(
                        local.copy(
                            isDueNow = remote.dueNow,
                            reviewSyncState = remote.reviewSyncState,
                            isSourceDeleted = remote.sourceDeleted,
                            updatedAt = remote.clientUpdatedAt
                        )
                    )
                    conflicts++
                }
            }

            // 4. Review history push & pull (append-only deduplicated by reviewId)
            val unsyncedReviews = cardDao.getUnsyncedReviews()
            val syncedReviewIds = mutableListOf<String>()
            unsyncedReviews.forEach { review ->
                val payload = mapOf(
                    "reviewId" to review.reviewId,
                    "cardId" to review.cardId,
                    "accountId" to review.accountId,
                    "deckId" to review.deckId,
                    "sourceCardId" to review.sourceCardId,
                    "sourceNoteId" to review.sourceNoteId,
                    "rating" to review.rating.toLong(),
                    "timeTakenMs" to review.timeTakenMs,
                    "reviewedAt" to review.reviewedAt,
                    "dayKey" to review.dayKey,
                    "syncedToAnkiDroid" to review.isSyncedToAnkiDroid,
                    "preservedOriginalIntervalDays" to review.preservedOriginalIntervalDays.toLong(),
                    "preservedOriginalEaseFactor" to review.preservedOriginalEaseFactor.toLong()
                )
                if (firebaseDataSource.upsertReview(userId, review.reviewId, payload).isSuccess) {
                    syncedReviewIds.add(review.reviewId)
                    pushed++
                }
            }
            if (syncedReviewIds.isNotEmpty()) {
                cardDao.markReviewsSyncedToCloud(syncedReviewIds)
            }

            firebaseDataSource.fetchReviews(userId).getOrNull()?.forEach { remote ->
                val existsLocally = cardDao.getAllReviews().any { it.reviewId == remote.reviewId }
                val cardExists = cardDao.getFlashcardById(remote.cardId) != null
                if (!existsLocally && cardExists) {
                    cardDao.insertReview(
                        ReviewHistoryEntity(
                            reviewId = remote.reviewId,
                            cardId = remote.cardId,
                            accountId = remote.accountId,
                            deckId = remote.deckId,
                            sourceCardId = remote.sourceCardId,
                            sourceNoteId = remote.sourceNoteId,
                            rating = remote.rating.toInt(),
                            timeTakenMs = remote.timeTakenMs,
                            reviewedAt = remote.reviewedAt,
                            dayKey = remote.dayKey,
                            isSyncedToAnkiDroid = remote.syncedToAnkiDroid,
                            isSyncedToCloud = true,
                            preservedOriginalIntervalDays = remote.preservedOriginalIntervalDays.toInt(),
                            preservedOriginalEaseFactor = remote.preservedOriginalEaseFactor.toInt()
                        )
                    )
                    pulled++
                }
            }

            // 5. Quick notes push & timestamp-based LWW conflict resolution
            val unsyncedNotes = cardDao.getUnsyncedNotes()
            val syncedNoteIds = mutableListOf<String>()
            unsyncedNotes.forEach { note ->
                val payload = mapOf(
                    "noteId" to note.noteId,
                    "cardId" to note.cardId,
                    "accountId" to note.accountId,
                    "sourceNoteId" to note.sourceNoteId,
                    "content" to note.content,
                    "ankiSyncStatus" to note.ankiSyncStatus,
                    "deleted" to note.isDeleted,
                    "clientCreatedAt" to note.createdAt,
                    "clientUpdatedAt" to note.updatedAt
                )
                if (firebaseDataSource.upsertQuickNote(userId, note.noteId, payload).isSuccess) {
                    syncedNoteIds.add(note.noteId)
                    pushed++
                }
            }
            if (syncedNoteIds.isNotEmpty()) {
                cardDao.markNotesSyncedToCloud(syncedNoteIds)
            }

            firebaseDataSource.fetchQuickNotes(userId).getOrNull()?.forEach { remote ->
                val local = cardDao.getNoteById(remote.noteId)
                val cardExists = cardDao.getFlashcardById(remote.cardId) != null
                if (cardExists && (local == null || remote.clientUpdatedAt > local.updatedAt)) {
                    cardDao.upsertQuickNote(
                        QuickNoteEntity(
                            noteId = remote.noteId,
                            cardId = remote.cardId,
                            accountId = remote.accountId,
                            sourceNoteId = remote.sourceNoteId,
                            content = remote.content,
                            createdAt = remote.clientCreatedAt,
                            updatedAt = remote.clientUpdatedAt,
                            ankiSyncStatus = remote.ankiSyncStatus,
                            cloudSyncStatus = "SYNCED",
                            isDeleted = remote.deleted
                        )
                    )
                    if (local != null) conflicts++ else pulled++
                }
            }

            // 6. Preferences sync
            val prefPayload = mapOf(
                "activeAccountFilter" to prefs.activeAccountFilter.name,
                "autoSyncEnabled" to prefs.autoSyncEnabled,
                "wifiOnlySync" to prefs.wifiOnlySync,
                "showDueBadgesInWidget" to prefs.showDueBadgesInWidget,
                "syncFullCollectionAllowed" to prefs.syncFullCollectionAllowed,
                "themeMode" to prefs.themeMode.name,
                "clientUpdatedAt" to now
            )
            if (firebaseDataSource.upsertPreferences(userId, prefPayload).isSuccess) pushed++
            firebaseDataSource.fetchPreferences(userId).getOrNull()?.let { remotePrefs ->
                if (remotePrefs.clientUpdatedAt > prefs.updatedAt) {
                    cardDao.upsertPreferences(
                        UserPreferencesEntity(
                            id = 1,
                            activeAccountFilter = remotePrefs.activeAccountFilter,
                            autoSyncEnabled = remotePrefs.autoSyncEnabled,
                            wifiOnlySync = remotePrefs.wifiOnlySync,
                            showDueBadgesInWidget = remotePrefs.showDueBadgesInWidget,
                            syncFullCollectionAllowed = remotePrefs.syncFullCollectionAllowed,
                            themeMode = remotePrefs.themeMode,
                            updatedAt = remotePrefs.clientUpdatedAt
                        )
                    )
                }
            }

            preferencesRepository.setLastCloudSyncAt(now)
            val remaining = cardDao.getPendingSyncOperations().size
            val summary = SyncResultSummary(
                success = true,
                pushedCount = pushed,
                pulledCount = pulled,
                conflictsResolved = conflicts,
                ankiDroidSyncedCount = queueResult.ankiDroidSyncedCount,
                pendingRemaining = remaining,
                message = "Synced: $pushed pushed, $pulled pulled, $conflicts resolved."
            )
            _lastSyncMessage.value = summary.message
            Result.success(summary)
        } catch (e: Exception) {
            _lastSyncMessage.value = e.localizedMessage ?: "Cloud sync failed"
            Result.failure(e)
        } finally {
            _isSyncing.value = false
        }
    }

    override fun schedulePeriodicBackgroundSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_SYNC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    override fun triggerImmediateBackgroundSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_SYNC_WORK,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private suspend fun executeAnkiDroidOp(
        operationType: String,
        payloadJson: String,
        entityId: String,
        now: Long
    ): Boolean {
        return runCatching {
            val json = JSONObject(payloadJson)
            when (operationType) {
                "SUBMIT_REVIEW" -> {
                    val outcome = ankiDroidProvider.submitReview(
                        sourceNoteId = json.getString("sourceNoteId"),
                        cardOrd = json.getInt("cardOrd"),
                        ease = json.getInt("ease"),
                        timeTakenMs = json.getLong("timeTakenMs")
                    )
                    if (outcome is AnkiDroidProvider.AnkiWriteOutcome.Synced) {
                        cardDao.markReviewSyncedToAnkiDroid(entityId)
                        true
                    } else false
                }
                "APPEND_QUICK_NOTE" -> {
                    val outcome = ankiDroidProvider.appendQuickNoteToAnkiNote(
                        sourceNoteId = json.getString("sourceNoteId"),
                        noteText = json.getString("content")
                    )
                    if (outcome is AnkiDroidProvider.AnkiWriteOutcome.Synced) {
                        cardDao.updateQuickNoteAnkiStatus(entityId, NoteSyncStatus.SYNCED.name, now)
                        true
                    } else false
                }
                else -> true
            }
        }.getOrDefault(false)
    }

    private suspend fun executeFirestoreQueueOp(
        userId: String,
        operationType: String,
        entityId: String
    ): Boolean {
        return when (operationType) {
            "PUSH_REVIEW" -> {
                val review = cardDao.getAllReviews().firstOrNull { it.reviewId == entityId } ?: return true
                val payload = mapOf(
                    "reviewId" to review.reviewId,
                    "cardId" to review.cardId,
                    "accountId" to review.accountId,
                    "deckId" to review.deckId,
                    "sourceCardId" to review.sourceCardId,
                    "sourceNoteId" to review.sourceNoteId,
                    "rating" to review.rating.toLong(),
                    "timeTakenMs" to review.timeTakenMs,
                    "reviewedAt" to review.reviewedAt,
                    "dayKey" to review.dayKey,
                    "syncedToAnkiDroid" to review.isSyncedToAnkiDroid,
                    "preservedOriginalIntervalDays" to review.preservedOriginalIntervalDays.toLong(),
                    "preservedOriginalEaseFactor" to review.preservedOriginalEaseFactor.toLong()
                )
                val ok = firebaseDataSource.upsertReview(userId, review.reviewId, payload).isSuccess
                if (ok) cardDao.markReviewsSyncedToCloud(listOf(review.reviewId))
                ok
            }
            "PUSH_QUICK_NOTE", "DELETE_QUICK_NOTE" -> {
                val note = cardDao.getNoteById(entityId) ?: return true
                val payload = mapOf(
                    "noteId" to note.noteId,
                    "cardId" to note.cardId,
                    "accountId" to note.accountId,
                    "sourceNoteId" to note.sourceNoteId,
                    "content" to note.content,
                    "ankiSyncStatus" to note.ankiSyncStatus,
                    "deleted" to note.isDeleted,
                    "clientCreatedAt" to note.createdAt,
                    "clientUpdatedAt" to note.updatedAt
                )
                val ok = firebaseDataSource.upsertQuickNote(userId, note.noteId, payload).isSuccess
                if (ok) cardDao.markNotesSyncedToCloud(listOf(note.noteId))
                ok
            }
            else -> true
        }
    }
}
