package com.example.domain.repository

import android.net.Uri
import com.example.domain.model.AccountFilter
import com.example.domain.model.AccountSlot
import com.example.domain.model.AnkiProfile
import com.example.domain.model.DashboardStats
import com.example.domain.model.Deck
import com.example.domain.model.Flashcard
import com.example.domain.model.ImportSummary
import com.example.domain.model.QuickNote
import com.example.domain.model.ReviewRating
import com.example.domain.model.ReviewRecord
import com.example.domain.model.SyncResultSummary
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import kotlinx.coroutines.flow.Flow

interface CardRepository {
    fun observeProfiles(): Flow<List<AnkiProfile>>
    fun observeDecks(accountFilter: AccountFilter): Flow<List<Deck>>
    fun observeDueFlashcards(accountFilter: AccountFilter, deckId: String? = null): Flow<List<Flashcard>>
    fun observeDashboardStats(): Flow<DashboardStats>
    fun observeRecentReviews(limit: Int = 30): Flow<List<ReviewRecord>>
    suspend fun ensureDefaultProfiles()
    suspend fun getNextDueFlashcard(accountFilter: AccountFilter = AccountFilter.ALL): Flashcard?
    suspend fun getFlashcardById(cardId: String): Flashcard?
    suspend fun updateProfileConfig(
        accountSlot: AccountSlot,
        displayName: String,
        collectionUploadConsent: Boolean
    ): Result<Unit>
    suspend fun submitReview(
        cardId: String,
        rating: ReviewRating,
        timeTakenMs: Long
    ): Result<ReviewRecord>
    suspend fun addQuickNote(cardId: String, content: String): Result<QuickNote>
    suspend fun updateQuickNote(noteId: String, newContent: String): Result<QuickNote>
    suspend fun deleteQuickNote(noteId: String): Result<Unit>
    suspend fun resetLocalSessionQueue(): Result<Unit>
}

interface AnkiSourceRepository {
    fun isAnkiDroidInstalled(): Boolean
    fun hasAnkiDroidPermission(): Boolean
    fun getActiveAnkiDroidAccountBinding(): AccountSlot?
    suspend fun syncFromAnkiDroid(accountSlot: AccountSlot): Result<ImportSummary>
    suspend fun importFromUri(accountSlot: AccountSlot, uri: Uri, displayFileName: String?): Result<ImportSummary>
    suspend fun disconnectProfile(accountSlot: AccountSlot): Result<Unit>
}

interface SyncRepository {
    val isSyncing: Flow<Boolean>
    val lastSyncMessage: Flow<String?>
    suspend fun triggerFullSync(userId: String): Result<SyncResultSummary>
    suspend fun processPendingQueue(userId: String?): Result<SyncResultSummary>
    fun schedulePeriodicBackgroundSync()
    fun triggerImmediateBackgroundSync()
}

interface PreferencesRepository {
    fun observePreferences(): Flow<UserPreferences>
    suspend fun setActiveAccountFilter(filter: AccountFilter)
    suspend fun setAutoSyncEnabled(enabled: Boolean)
    suspend fun setWifiOnlySync(wifiOnly: Boolean)
    suspend fun setShowDueBadgesInWidget(show: Boolean)
    suspend fun setSyncFullCollectionAllowed(allowed: Boolean)
    suspend fun setThemeMode(themeMode: ThemeMode)
    suspend fun setLastCloudSyncAt(timestamp: Long)
}
