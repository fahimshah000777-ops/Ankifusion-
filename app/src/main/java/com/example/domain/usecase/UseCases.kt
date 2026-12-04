package com.example.domain.usecase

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
import com.example.domain.repository.AnkiSourceRepository
import com.example.domain.repository.CardRepository
import com.example.domain.repository.SyncRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveDashboardStatsUseCase @Inject constructor(
    private val cardRepository: CardRepository
) {
    operator fun invoke(): Flow<DashboardStats> = cardRepository.observeDashboardStats()
}

class ObserveProfilesUseCase @Inject constructor(
    private val cardRepository: CardRepository
) {
    operator fun invoke(): Flow<List<AnkiProfile>> = cardRepository.observeProfiles()
}

class ObserveDecksUseCase @Inject constructor(
    private val cardRepository: CardRepository
) {
    operator fun invoke(accountFilter: AccountFilter): Flow<List<Deck>> =
        cardRepository.observeDecks(accountFilter)
}

class ObserveUnifiedQueueUseCase @Inject constructor(
    private val cardRepository: CardRepository
) {
    operator fun invoke(accountFilter: AccountFilter, deckId: String? = null): Flow<List<Flashcard>> =
        cardRepository.observeDueFlashcards(accountFilter, deckId)
}

class SubmitReviewUseCase @Inject constructor(
    private val cardRepository: CardRepository
) {
    suspend operator fun invoke(
        cardId: String,
        rating: ReviewRating,
        timeTakenMs: Long
    ): Result<ReviewRecord> = cardRepository.submitReview(cardId, rating, timeTakenMs)
}

class AddQuickNoteUseCase @Inject constructor(
    private val cardRepository: CardRepository
) {
    suspend operator fun invoke(cardId: String, content: String): Result<QuickNote> =
        cardRepository.addQuickNote(cardId, content)
}

class EditQuickNoteUseCase @Inject constructor(
    private val cardRepository: CardRepository
) {
    suspend operator fun invoke(noteId: String, newContent: String): Result<QuickNote> =
        cardRepository.updateQuickNote(noteId, newContent)
}

class DeleteQuickNoteUseCase @Inject constructor(
    private val cardRepository: CardRepository
) {
    suspend operator fun invoke(noteId: String): Result<Unit> =
        cardRepository.deleteQuickNote(noteId)
}

class ImportProfileSourceUseCase @Inject constructor(
    private val ankiSourceRepository: AnkiSourceRepository
) {
    suspend fun syncAnkiDroid(accountSlot: AccountSlot): Result<ImportSummary> =
        ankiSourceRepository.syncFromAnkiDroid(accountSlot)

    suspend fun importFile(accountSlot: AccountSlot, uri: Uri, fileName: String?): Result<ImportSummary> =
        ankiSourceRepository.importFromUri(accountSlot, uri, fileName)

    suspend fun disconnect(accountSlot: AccountSlot): Result<Unit> =
        ankiSourceRepository.disconnectProfile(accountSlot)
}

class SyncCloudUseCase @Inject constructor(
    private val syncRepository: SyncRepository
) {
    suspend operator fun invoke(userId: String): Result<SyncResultSummary> =
        syncRepository.triggerFullSync(userId)
}
