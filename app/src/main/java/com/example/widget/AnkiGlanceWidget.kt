package com.example.widget

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.MainActivity
import com.example.domain.model.AccountSlot
import com.example.domain.model.Flashcard
import com.example.domain.model.ReviewRating
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class AnkiGlanceWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition

    companion object {
        suspend fun refreshAll(context: Context) {
            val widget = AnkiGlanceWidget()
            val manager = GlanceAppWidgetManager(context)
            val ids = manager.getGlanceIds(AnkiGlanceWidget::class.java)
            ids.forEach { glanceId ->
                updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                    prefs.toMutablePreferences().apply {
                        this[WidgetStateKeys.REVISION] = System.currentTimeMillis()
                    }
                }
                widget.update(context, glanceId)
            }
        }
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java
        )

        val snapshot = withContext(Dispatchers.IO) {
            val prefs = entryPoint.preferencesRepository().observePreferences().first()
            val nextCard = entryPoint.cardRepository().getNextDueFlashcard(prefs.activeAccountFilter)
            val dueCount = entryPoint.cardDao().observeTotalDueCount().first()
            Triple(nextCard, dueCount, prefs.showDueBadgesInWidget)
        }

        provideContent {
            val widgetPrefs = currentState<Preferences>()
            val showingBack = widgetPrefs[WidgetStateKeys.SHOWING_BACK] ?: false
            val (card, dueCount, showBadges) = snapshot

            GlanceTheme {
                WidgetContent(
                    card = card,
                    totalDueCount = dueCount,
                    showingBack = showingBack,
                    showAccountBadge = showBadges
                )
            }
        }
    }

    @Composable
    private fun WidgetContent(
        card: Flashcard?,
        totalDueCount: Int,
        showingBack: Boolean,
        showAccountBadge: Boolean
    ) {
        val containerMod = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFF0F1B2E)))
            .let { mod ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    mod.cornerRadius(android.R.dimen.system_app_widget_background_radius)
                } else {
                    mod.cornerRadius(16.dp)
                }
            }
            .padding(14.dp)

        Column(
            modifier = containerMod,
            verticalAlignment = Alignment.Top,
            horizontalAlignment = Alignment.Start
        ) {
            // Top bar: Brand/Account badge + Due count + App launch
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (card != null && showAccountBadge) {
                    val isAccountA = card.accountSlot == AccountSlot.ACCOUNT_A
                    val badgeBg = if (isAccountA) Color(0xFF1E88E5) else Color(0xFFF59E0B)
                    Box(
                        modifier = GlanceModifier
                            .background(ColorProvider(badgeBg))
                            .cornerRadius(6.dp)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (isAccountA) "ACCT A" else "ACCT B",
                            style = TextStyle(
                                color = ColorProvider(Color.White),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(8.dp))
                }

                Text(
                    text = card?.deckName ?: "AnkiFusion",
                    maxLines = 1,
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFCBD5E1)),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    modifier = GlanceModifier.defaultWeight()
                )

                Text(
                    text = "$totalDueCount due",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF38BDF8)),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = GlanceModifier
                        .clickable(actionRunCallback<RefreshWidgetAction>())
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )

                Spacer(modifier = GlanceModifier.width(4.dp))

                Box(
                    modifier = GlanceModifier
                        .background(ColorProvider(Color(0xFF1E293B)))
                        .cornerRadius(8.dp)
                        .clickable(actionStartActivity<MainActivity>())
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Open",
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(10.dp))

            if (card == null) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "All caught up!",
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Spacer(modifier = GlanceModifier.height(4.dp))
                    Text(
                        text = "Import decks or sync AnkiDroid in the app.",
                        style = TextStyle(
                            color = ColorProvider(Color(0xFF94A3B8)),
                            fontSize = 12.sp
                        )
                    )
                }

                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Button(
                        text = "Refresh",
                        onClick = actionRunCallback<RefreshWidgetAction>(),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = ColorProvider(Color(0xFF1E293B)),
                            contentColor = ColorProvider(Color.White)
                        ),
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Button(
                        text = "Open AnkiFusion",
                        onClick = actionStartActivity<MainActivity>(),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = ColorProvider(Color(0xFF2563EB)),
                            contentColor = ColorProvider(Color.White)
                        ),
                        modifier = GlanceModifier.defaultWeight()
                    )
                }
            } else {
                // Card body
                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                        .background(ColorProvider(Color(0xFF17253B)))
                        .cornerRadius(12.dp)
                        .padding(12.dp)
                        .clickable(actionRunCallback<ToggleAnswerAction>()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = card.frontContent,
                        maxLines = if (showingBack) 2 else 4,
                        style = TextStyle(
                            color = ColorProvider(Color.White),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )

                    if (showingBack) {
                        Spacer(modifier = GlanceModifier.height(8.dp))
                        Text(
                            text = card.renderedBackWithNotes(),
                            maxLines = 4,
                            style = TextStyle(
                                color = ColorProvider(Color(0xFFBAE6FD)),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Normal
                            )
                        )
                    }
                }

                Spacer(modifier = GlanceModifier.height(10.dp))

                // Interactive buttons: Show Answer, Again, Good, Easy
                if (!showingBack) {
                    Button(
                        text = "Show Answer",
                        onClick = actionRunCallback<ToggleAnswerAction>(),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = ColorProvider(Color(0xFF2563EB)),
                            contentColor = ColorProvider(Color.White)
                        ),
                        modifier = GlanceModifier.fillMaxWidth()
                    )
                } else {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            text = "Hide",
                            onClick = actionRunCallback<ToggleAnswerAction>(),
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = ColorProvider(Color(0xFF334155)),
                                contentColor = ColorProvider(Color.White)
                            )
                        )
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        Button(
                            text = "Again",
                            onClick = actionRunCallback<RateCardAction>(
                                actionParametersOf(
                                    WidgetStateKeys.PARAM_CARD_ID to card.cardId,
                                    WidgetStateKeys.PARAM_EASE to ReviewRating.AGAIN.ankiEase
                                )
                            ),
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = ColorProvider(Color(0xFFDC2626)),
                                contentColor = ColorProvider(Color.White)
                            ),
                            modifier = GlanceModifier.defaultWeight()
                        )
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        Button(
                            text = "Good",
                            onClick = actionRunCallback<RateCardAction>(
                                actionParametersOf(
                                    WidgetStateKeys.PARAM_CARD_ID to card.cardId,
                                    WidgetStateKeys.PARAM_EASE to ReviewRating.GOOD.ankiEase
                                )
                            ),
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = ColorProvider(Color(0xFF16A34A)),
                                contentColor = ColorProvider(Color.White)
                            ),
                            modifier = GlanceModifier.defaultWeight()
                        )
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        Button(
                            text = "Easy",
                            onClick = actionRunCallback<RateCardAction>(
                                actionParametersOf(
                                    WidgetStateKeys.PARAM_CARD_ID to card.cardId,
                                    WidgetStateKeys.PARAM_EASE to ReviewRating.EASY.ankiEase
                                )
                            ),
                            colors = ButtonDefaults.buttonColors(
                                backgroundColor = ColorProvider(Color(0xFF0284C7)),
                                contentColor = ColorProvider(Color.White)
                            ),
                            modifier = GlanceModifier.defaultWeight()
                        )
                    }
                }
            }
        }
    }
}
