package com.example.presentation.profiles

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.domain.model.AccountSlot
import com.example.domain.model.AnkiProfile
import com.example.domain.model.UiState
import com.example.domain.repository.AnkiSourceRepository
import com.example.domain.repository.CardRepository
import com.example.domain.usecase.ImportProfileSourceUseCase
import com.example.domain.usecase.ObserveProfilesUseCase
import com.example.widget.AnkiGlanceWidget
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfilesUiData(
    val profiles: List<AnkiProfile> = emptyList(),
    val isAnkiDroidInstalled: Boolean = false,
    val hasAnkiDroidPermission: Boolean = false,
    val isImportingAccount: AccountSlot? = null,
    val statusMessage: String? = null
)

@HiltViewModel
class ProfilesViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    observeProfilesUseCase: ObserveProfilesUseCase,
    private val ankiSourceRepository: AnkiSourceRepository,
    private val importProfileSourceUseCase: ImportProfileSourceUseCase,
    private val cardRepository: CardRepository
) : ViewModel() {

    private val _busySlot = MutableStateFlow<AccountSlot?>(null)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _permissionRefreshTick = MutableStateFlow(0)

    val uiState: StateFlow<UiState<ProfilesUiData>> = combine(
        observeProfilesUseCase(),
        _busySlot,
        _statusMessage,
        _permissionRefreshTick
    ) { profiles, busy, status, _ ->
        UiState.Success(
            ProfilesUiData(
                profiles = profiles,
                isAnkiDroidInstalled = ankiSourceRepository.isAnkiDroidInstalled(),
                hasAnkiDroidPermission = ankiSourceRepository.hasAnkiDroidPermission(),
                isImportingAccount = busy,
                statusMessage = status
            )
        ) as UiState<ProfilesUiData>
    }
        .catch { e -> emit(UiState.Error(e.localizedMessage ?: "Failed to load profiles")) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    fun refreshAnkiDroidStatus() {
        _permissionRefreshTick.value++
    }

    fun syncFromAnkiDroid(accountSlot: AccountSlot) {
        viewModelScope.launch {
            _busySlot.value = accountSlot
            val result = importProfileSourceUseCase.syncAnkiDroid(accountSlot)
            result.onSuccess { summary ->
                _statusMessage.value = summary.message
                runCatching { AnkiGlanceWidget.refreshAll(appContext) }
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "AnkiDroid sync failed"
            }
            _busySlot.value = null
            _permissionRefreshTick.value++
        }
    }

    fun importFileForAccount(accountSlot: AccountSlot, uri: Uri) {
        viewModelScope.launch {
            _busySlot.value = accountSlot
            val fileName = resolveFileName(uri)
            val result = importProfileSourceUseCase.importFile(accountSlot, uri, fileName)
            result.onSuccess { summary ->
                _statusMessage.value = "${accountSlot.defaultLabel}: ${summary.message}"
                runCatching { AnkiGlanceWidget.refreshAll(appContext) }
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "File import failed"
            }
            _busySlot.value = null
        }
    }

    fun updateProfile(accountSlot: AccountSlot, displayName: String, uploadConsent: Boolean) {
        viewModelScope.launch {
            cardRepository.updateProfileConfig(accountSlot, displayName, uploadConsent)
                .onSuccess { _statusMessage.value = "Updated ${accountSlot.defaultLabel}" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Update failed" }
        }
    }

    fun disconnectAccount(accountSlot: AccountSlot) {
        viewModelScope.launch {
            importProfileSourceUseCase.disconnect(accountSlot)
                .onSuccess {
                    _statusMessage.value = "Disconnected ${accountSlot.defaultLabel}"
                    runCatching { AnkiGlanceWidget.refreshAll(appContext) }
                }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to disconnect" }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private fun resolveFileName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        }.getOrNull() ?: uri.lastPathSegment
    }
}
