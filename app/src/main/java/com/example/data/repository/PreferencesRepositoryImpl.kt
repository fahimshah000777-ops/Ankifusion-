package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.CardDao
import com.example.data.local.UserPreferencesEntity
import com.example.domain.model.AccountFilter
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import com.example.domain.repository.PreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.ankiFusionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ankifusion_preferences"
)

@Singleton
class PreferencesRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cardDao: CardDao
) : PreferencesRepository {

    private object Keys {
        val ACTIVE_FILTER = stringPreferencesKey("active_account_filter")
        val AUTO_SYNC = booleanPreferencesKey("auto_sync_enabled")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_sync")
        val SHOW_WIDGET_BADGES = booleanPreferencesKey("show_due_badges_in_widget")
        val FULL_COLLECTION_CONSENT = booleanPreferencesKey("sync_full_collection_allowed")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LAST_CLOUD_SYNC_AT = longPreferencesKey("last_cloud_sync_at")
    }

    override fun observePreferences(): Flow<UserPreferences> {
        val dsFlow = context.ankiFusionDataStore.data.map { prefs ->
            UserPreferences(
                activeAccountFilter = AccountFilter.fromRaw(prefs[Keys.ACTIVE_FILTER] ?: "ALL"),
                autoSyncEnabled = prefs[Keys.AUTO_SYNC] ?: true,
                wifiOnlySync = prefs[Keys.WIFI_ONLY] ?: false,
                showDueBadgesInWidget = prefs[Keys.SHOW_WIDGET_BADGES] ?: true,
                syncFullCollectionAllowed = prefs[Keys.FULL_COLLECTION_CONSENT] ?: false,
                themeMode = ThemeMode.fromRaw(prefs[Keys.THEME_MODE] ?: "SYSTEM"),
                updatedAt = prefs[Keys.LAST_CLOUD_SYNC_AT] ?: 0L
            )
        }
        return combine(dsFlow, cardDao.observePreferences()) { dsPrefs, roomPrefs ->
            if (roomPrefs != null && roomPrefs.updatedAt > dsPrefs.updatedAt) {
                roomPrefs.toDomain()
            } else {
                dsPrefs
            }
        }
    }

    override suspend fun setActiveAccountFilter(filter: AccountFilter) {
        updateBoth { prefs -> prefs.copy(activeAccountFilter = filter.name) }
    }

    override suspend fun setAutoSyncEnabled(enabled: Boolean) {
        updateBoth { prefs -> prefs.copy(autoSyncEnabled = enabled) }
    }

    override suspend fun setWifiOnlySync(wifiOnly: Boolean) {
        updateBoth { prefs -> prefs.copy(wifiOnlySync = wifiOnly) }
    }

    override suspend fun setShowDueBadgesInWidget(show: Boolean) {
        updateBoth { prefs -> prefs.copy(showDueBadgesInWidget = show) }
    }

    override suspend fun setSyncFullCollectionAllowed(allowed: Boolean) {
        updateBoth { prefs -> prefs.copy(syncFullCollectionAllowed = allowed) }
    }

    override suspend fun setThemeMode(themeMode: ThemeMode) {
        updateBoth { prefs -> prefs.copy(themeMode = themeMode.name) }
    }

    override suspend fun setLastCloudSyncAt(timestamp: Long) {
        context.ankiFusionDataStore.edit { prefs ->
            prefs[Keys.LAST_CLOUD_SYNC_AT] = timestamp
        }
        val current = cardDao.getPreferences() ?: UserPreferencesEntity()
        cardDao.upsertPreferences(current.copy(updatedAt = timestamp))
    }

    private suspend fun updateBoth(transform: (UserPreferencesEntity) -> UserPreferencesEntity) {
        val now = System.currentTimeMillis()
        val current = cardDao.getPreferences() ?: UserPreferencesEntity()
        val updated = transform(current).copy(updatedAt = now)
        cardDao.upsertPreferences(updated)
        context.ankiFusionDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_FILTER] = updated.activeAccountFilter
            prefs[Keys.AUTO_SYNC] = updated.autoSyncEnabled
            prefs[Keys.WIFI_ONLY] = updated.wifiOnlySync
            prefs[Keys.SHOW_WIDGET_BADGES] = updated.showDueBadgesInWidget
            prefs[Keys.FULL_COLLECTION_CONSENT] = updated.syncFullCollectionAllowed
            prefs[Keys.THEME_MODE] = updated.themeMode
        }
    }
}
