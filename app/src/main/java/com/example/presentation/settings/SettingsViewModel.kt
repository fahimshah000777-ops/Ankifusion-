package com.example.presentation.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import com.example.domain.repository.CardRepository
import com.example.domain.repository.PreferencesRepository
import com.example.domain.repository.SyncRepository
import com.example.widget.AnkiGlanceWidget
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val userEmail: String? = null,
    val isSyncing: Boolean = false,
    val statusMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val preferencesRepository: PreferencesRepository,
    private val syncRepository: SyncRepository,
    private val cardRepository: CardRepository,
    private val firebaseAuth: FirebaseAuth
) : ViewModel() {

    private val _statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.observePreferences(),
        syncRepository.isSyncing,
        _statusMessage
    ) { prefs, syncing, status ->
        SettingsUiState(
            preferences = prefs,
            userEmail = firebaseAuth.currentUser?.email,
            isSyncing = syncing,
            statusMessage = status
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = SettingsUiState(userEmail = firebaseAuth.currentUser?.email)
    )

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setAutoSync(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoSyncEnabled(enabled) }
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        viewModelScope.launch { preferencesRepository.setWifiOnlySync(wifiOnly) }
    }

    fun setShowWidgetBadges(show: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setShowDueBadgesInWidget(show)
            runCatching { AnkiGlanceWidget.refreshAll(appContext) }
        }
    }

    fun setFullCollectionConsent(allowed: Boolean) {
        viewModelScope.launch { preferencesRepository.setSyncFullCollectionAllowed(allowed) }
    }

    fun syncNow() {
        viewModelScope.launch {
            val uid = firebaseAuth.currentUser?.uid
            val result = if (!uid.isNullOrBlank()) {
                syncRepository.triggerFullSync(uid)
            } else {
                syncRepository.processPendingQueue(null)
            }
            result.onSuccess { summary ->
                _statusMessage.value = if (uid.isNullOrBlank()) {
                    "Local AnkiDroid queue processed (${summary.ankiDroidSyncedCount} synced). Cloud sync requires Google Sign-In."
                } else {
                    summary.message
                }
            }.onFailure { _statusMessage.value = it.localizedMessage ?: "Sync failed" }
        }
    }

    fun resetLocalSession() {
        viewModelScope.launch {
            cardRepository.resetLocalSessionQueue()
                .onSuccess {
                    _statusMessage.value = "Local review queue restored"
                    runCatching { AnkiGlanceWidget.refreshAll(appContext) }
                }
        }
    }

    fun clearStatus() {
        _statusMessage.value = null
    }
}
