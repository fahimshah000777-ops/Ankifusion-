package com.example.presentation.review

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AccountFilter
import com.example.domain.model.Flashcard
import com.example.domain.model.ReviewRating
import com.example.domain.repository.CardRepository
import com.example.domain.repository.PreferencesRepository
import com.example.domain.repository.SyncRepository
import com.example.domain.usecase.AddQuickNoteUseCase
import com.example.domain.usecase.DeleteQuickNoteUseCase
import com.example.domain.usecase.EditQuickNoteUseCase
import com.example.domain.usecase.ObserveUnifiedQueueUseCase
import com.example.domain.usecase.SubmitReviewUseCase
import com.example.widget.AnkiGlanceWidget
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ReviewUiState(
    val queue: List<Flashcard> = emptyList(),
    val currentIndex: Int = 0,
    val totalInitialCount: Int = 0,
    val reviewedInSession: Int = 0,
    val isBackRevealed: Boolean = false,
    val isSubmittingReview: Boolean = false,
    val activeFilter: AccountFilter = AccountFilter.ALL,
    val deckFilterId: String? = null,
    val feedbackMessage: String? = null,
    val isQuickNoteSheetOpen: Boolean = false,
    val editingNoteId: String? = null,
    val editingNoteText: String = ""
) {
    val currentCard: Flashcard?
        get() = queue.firstOrNull()
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReviewViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val observeUnifiedQueue: ObserveUnifiedQueueUseCase,
    private val submitReviewUseCase: SubmitReviewUseCase,
    private val addQuickNoteUseCase: AddQuickNoteUseCase,
    private val editQuickNoteUseCase: EditQuickNoteUseCase,
    private val deleteQuickNoteUseCase: DeleteQuickNoteUseCase,
    private val cardRepository: CardRepository,
    private val preferencesRepository: PreferencesRepository,
    private val syncRepository: SyncRepository
) : ViewModel() {

    private val _deckFilterId = MutableStateFlow<String?>(null)
    private val _isBackRevealed = MutableStateFlow(false)
    private val _isSubmitting = MutableStateFlow(false)
    private val _reviewedInSession = MutableStateFlow(0)
    private val _feedbackMessage = MutableStateFlow<String?>(null)
    private val _sheetOpen = MutableStateFlow(false)
    private val _editingNoteId = MutableStateFlow<String?>(null)
    private val _editingNoteText = MutableStateFlow("")

    private var cardShownAtMillis = System.currentTimeMillis()
    private var lastCardId: String? = null

    private val queueFlow = combine(
        preferencesRepository.observePreferences(),
        _deckFilterId
    ) { prefs, deckId ->
        prefs.activeAccountFilter to deckId
    }.flatMapLatest { (filter, deckId) ->
        observeUnifiedQueue(filter, deckId)
    }

    val uiState: StateFlow<ReviewUiState> = combine(
        queueFlow,
        preferencesRepository.observePreferences(),
        _deckFilterId,
        _isBackRevealed,
        _isSubmitting,
        _reviewedInSession,
        _feedbackMessage,
        _sheetOpen,
        _editingNoteId,
        _editingNoteText
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val queue = values[0] as List<Flashcard>
        val prefs = values[1] as com.example.domain.model.UserPreferences
        val deckId = values[2] as String?
        val backRevealed = values[3] as Boolean
        val submitting = values[4] as Boolean
        val reviewedCount = values[5] as Int
        val feedback = values[6] as String?
        val sheetOpen = values[7] as Boolean
        val editId = values[8] as String?
        val editText = values[9] as String

        val headId = queue.firstOrNull()?.cardId
        if (headId != null && headId != lastCardId) {
            lastCardId = headId
            cardShownAtMillis = System.currentTimeMillis()
        }

        ReviewUiState(
            queue = queue,
            totalInitialCount = queue.size + reviewedCount,
            reviewedInSession = reviewedCount,
            isBackRevealed = backRevealed,
            isSubmittingReview = submitting,
            activeFilter = prefs.activeAccountFilter,
            deckFilterId = deckId,
            feedbackMessage = feedback,
            isQuickNoteSheetOpen = sheetOpen,
            editingNoteId = editId,
            editingNoteText = editText
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ReviewUiState()
    )

    fun applyDeckFilter(deckId: String?) {
        _deckFilterId.value = deckId
        _isBackRevealed.value = false
    }

    fun setAccountFilter(filter: AccountFilter) {
        viewModelScope.launch {
            preferencesRepository.setActiveAccountFilter(filter)
            _isBackRevealed.value = false
        }
    }

    fun toggleRevealBack() {
        _isBackRevealed.value = !_isBackRevealed.value
    }

    fun revealBack() {
        _isBackRevealed.value = true
    }

    fun submitRating(rating: ReviewRating) {
        val current = uiState.value.currentCard ?: return
        if (_isSubmitting.value) return

        viewModelScope.launch {
            _isSubmitting.value = true
            val elapsed = (System.currentTimeMillis() - cardShownAtMillis).coerceAtLeast(300L)
            val result = submitReviewUseCase(current.cardId, rating, elapsed)
            result.onSuccess { record ->
                _isBackRevealed.value = false
                _reviewedInSession.value = _reviewedInSession.value + 1
                _feedbackMessage.value = if (record.isSyncedToAnkiDroid) {
                    "Rated ${rating.label} · Synced to AnkiDroid"
                } else {
                    "Rated ${rating.label} · Saved locally"
                }
                syncRepository.triggerImmediateBackgroundSync()
                runCatching { AnkiGlanceWidget.refreshAll(appContext) }
            }.onFailure { err ->
                _feedbackMessage.value = err.localizedMessage ?: "Failed to save review"
            }
            _isSubmitting.value = false
        }
    }

    fun openNewQuickNoteSheet() {
        _editingNoteId.value = null
        _editingNoteText.value = ""
        _sheetOpen.value = true
    }

    fun openEditQuickNoteSheet(noteId: String, currentContent: String) {
        _editingNoteId.value = noteId
        _editingNoteText.value = currentContent
        _sheetOpen.value = true
    }

    fun closeQuickNoteSheet() {
        _sheetOpen.value = false
        _editingNoteId.value = null
        _editingNoteText.value = ""
    }

    fun saveQuickNote(text: String) {
        val card = uiState.value.currentCard ?: return
        val editId = _editingNoteId.value
        viewModelScope.launch {
            val result = if (editId != null) {
                editQuickNoteUseCase(editId, text).map { "Quick note updated" }
            } else {
                addQuickNoteUseCase(card.cardId, text).map { note ->
                    if (note.ankiSyncStatus.name == "SYNCED") {
                        "Quick note appended & synced to AnkiDroid"
                    } else {
                        "Quick note appended to card back"
                    }
                }
            }
            result.onSuccess { msg ->
                _feedbackMessage.value = msg
                _isBackRevealed.value = true
                closeQuickNoteSheet()
                syncRepository.triggerImmediateBackgroundSync()
                runCatching { AnkiGlanceWidget.refreshAll(appContext) }
            }.onFailure { err ->
                _feedbackMessage.value = err.localizedMessage ?: "Could not save note"
            }
        }
    }

    fun deleteQuickNote(noteId: String) {
        viewModelScope.launch {
            deleteQuickNoteUseCase(noteId)
                .onSuccess {
                    _feedbackMessage.value = "Quick note deleted"
                    syncRepository.triggerImmediateBackgroundSync()
                    runCatching { AnkiGlanceWidget.refreshAll(appContext) }
                }
                .onFailure { err ->
                    _feedbackMessage.value = err.localizedMessage ?: "Failed to delete note"
                }
        }
    }

    fun resetSessionQueue() {
        viewModelScope.launch {
            cardRepository.resetLocalSessionQueue()
            _reviewedInSession.value = 0
            _isBackRevealed.value = false
            runCatching { AnkiGlanceWidget.refreshAll(appContext) }
        }
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }
}
