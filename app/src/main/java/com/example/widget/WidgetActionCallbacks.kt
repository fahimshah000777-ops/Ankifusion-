package com.example.widget

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.example.data.local.CardDao
import com.example.domain.model.ReviewRating
import com.example.domain.repository.CardRepository
import com.example.domain.repository.PreferencesRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun cardDao(): CardDao
    fun cardRepository(): CardRepository
    fun preferencesRepository(): PreferencesRepository
}

object WidgetStateKeys {
    val SHOWING_BACK = booleanPreferencesKey("widget_showing_back")
    val CURRENT_CARD_ID = stringPreferencesKey("widget_current_card_id")
    val REVISION = longPreferencesKey("widget_revision")

    val PARAM_CARD_ID = ActionParameters.Key<String>("param_card_id")
    val PARAM_EASE = ActionParameters.Key<Int>("param_ease")
}

class ToggleAnswerAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            val current = prefs[WidgetStateKeys.SHOWING_BACK] ?: false
            prefs.toMutablePreferences().apply {
                this[WidgetStateKeys.SHOWING_BACK] = !current
                this[WidgetStateKeys.REVISION] = System.currentTimeMillis()
            }
        }
        AnkiGlanceWidget().update(context, glanceId)
    }
}

class RateCardAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val cardId = parameters[WidgetStateKeys.PARAM_CARD_ID] ?: return
        val ease = parameters[WidgetStateKeys.PARAM_EASE] ?: ReviewRating.GOOD.ankiEase
        val rating = ReviewRating.fromEase(ease)

        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java
        )

        withContext(Dispatchers.IO) {
            entryPoint.cardRepository().submitReview(
                cardId = cardId,
                rating = rating,
                timeTakenMs = 3500L
            )
            val prefs = entryPoint.preferencesRepository().observePreferences().first()
            val nextCard = entryPoint.cardRepository().getNextDueFlashcard(prefs.activeAccountFilter)

            updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { state: Preferences ->
                state.toMutablePreferences().apply {
                    this[WidgetStateKeys.SHOWING_BACK] = false
                    if (nextCard != null) {
                        this[WidgetStateKeys.CURRENT_CARD_ID] = nextCard.cardId
                    } else {
                        remove(WidgetStateKeys.CURRENT_CARD_ID)
                    }
                    this[WidgetStateKeys.REVISION] = System.currentTimeMillis()
                }
            }
        }
        AnkiGlanceWidget().update(context, glanceId)
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[WidgetStateKeys.SHOWING_BACK] = false
                this[WidgetStateKeys.REVISION] = System.currentTimeMillis()
            }
        }
        AnkiGlanceWidget().update(context, glanceId)
    }
}
