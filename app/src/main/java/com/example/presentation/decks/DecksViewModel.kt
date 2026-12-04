package com.example.presentation.decks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AccountFilter
import com.example.domain.model.Deck
import com.example.domain.model.UiState
import com.example.domain.repository.PreferencesRepository
import com.example.domain.usecase.ObserveDecksUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DecksUiData(
    val decks: List<Deck> = emptyList(),
    val activeFilter: AccountFilter = AccountFilter.ALL
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DecksViewModel @Inject constructor(
    observeDecksUseCase: ObserveDecksUseCase,
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    private val decksFlow = preferencesRepository.observePreferences()
        .flatMapLatest { prefs ->
            observeDecksUseCase(prefs.activeAccountFilter)
        }

    val uiState: StateFlow<UiState<DecksUiData>> = combine(
        decksFlow,
        preferencesRepository.observePreferences()
    ) { decks, prefs ->
        UiState.Success(DecksUiData(decks = decks, activeFilter = prefs.activeAccountFilter)) as UiState<DecksUiData>
    }
        .catch { e -> emit(UiState.Error(e.localizedMessage ?: "Failed to load decks")) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    fun setFilter(filter: AccountFilter) {
        viewModelScope.launch {
            preferencesRepository.setActiveAccountFilter(filter)
        }
    }
}
