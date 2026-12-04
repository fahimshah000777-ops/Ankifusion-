package com.example.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AccountFilter
import com.example.domain.model.AnkiProfile
import com.example.domain.model.DashboardStats
import com.example.domain.model.ReviewRecord
import com.example.domain.model.UiState
import com.example.domain.repository.CardRepository
import com.example.domain.repository.PreferencesRepository
import com.example.domain.repository.SyncRepository
import com.example.domain.usecase.ObserveDashboardStatsUseCase
import com.example.domain.usecase.ObserveProfilesUseCase
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiData(
    val stats: DashboardStats = DashboardStats(),
    val profiles: List<AnkiProfile> = emptyList(),
    val recentReviews: List<ReviewRecord> = emptyList(),
    val activeFilter: AccountFilter = AccountFilter.ALL,
    val isSyncing: Boolean = false,
    val lastSyncMessage: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    observeDashboardStats: ObserveDashboardStatsUseCase,
    observeProfiles: ObserveProfilesUseCase,
    cardRepository: CardRepository,
    private val preferencesRepository: PreferencesRepository,
    private val syncRepository: SyncRepository,
    private val firebaseAuth: FirebaseAuth
) : ViewModel() {

    private val _statusBanner = MutableStateFlow<String?>(null)

    val uiState: StateFlow<UiState<HomeUiData>> = combine(
        observeDashboardStats(),
        observeProfiles(),
        cardRepository.observeRecentReviews(10),
        preferencesRepository.observePreferences(),
        syncRepository.isSyncing,
        syncRepository.lastSyncMessage,
        _statusBanner
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val stats = values[0] as DashboardStats
        @Suppress("UNCHECKED_CAST")
        val profiles = values[1] as List<AnkiProfile>
        @Suppress("UNCHECKED_CAST")
        val reviews = values[2] as List<ReviewRecord>
        val prefs = values[3] as com.example.domain.model.UserPreferences
        val syncing = values[4] as Boolean
        val syncMsg = values[5] as String?
        val localBanner = values[6] as String?

        UiState.Success(
            HomeUiData(
                stats = stats,
                profiles = profiles,
                recentReviews = reviews,
                activeFilter = prefs.activeAccountFilter,
                isSyncing = syncing,
                lastSyncMessage = localBanner ?: syncMsg
            )
        ) as UiState<HomeUiData>
    }
        .catch { e ->
            emit(UiState.Error(e.localizedMessage ?: "Failed to load dashboard"))
        }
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

    fun triggerManualSync() {
        viewModelScope.launch {
            val uid = firebaseAuth.currentUser?.uid
            val result = if (!uid.isNullOrBlank()) {
                syncRepository.triggerFullSync(uid)
            } else {
                syncRepository.processPendingQueue(null)
            }
            result.onSuccess { summary ->
                _statusBanner.value = if (uid.isNullOrBlank()) {
                    "Local AnkiDroid queue processed (${summary.ankiDroidSyncedCount} synced). Cloud sync requires Google Sign-In."
                } else {
                    summary.message
                }
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Sync error"
            }
        }
    }
}
