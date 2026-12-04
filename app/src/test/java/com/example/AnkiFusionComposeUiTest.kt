package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.anki.AnkiDroidProvider
import com.example.data.local.CardDao
import com.example.data.local.CardDatabase
import com.example.data.local.DeckEntity
import com.example.data.local.FlashcardEntity
import com.example.data.repository.CardRepositoryImpl
import com.example.data.repository.ContentHashUtil
import com.example.domain.model.AccountFilter
import com.example.domain.model.ProfileSourceType
import com.example.domain.model.SyncResultSummary
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import com.example.domain.repository.PreferencesRepository
import com.example.domain.repository.SyncRepository
import com.example.domain.usecase.AddQuickNoteUseCase
import com.example.domain.usecase.DeleteQuickNoteUseCase
import com.example.domain.usecase.EditQuickNoteUseCase
import com.example.domain.usecase.ObserveUnifiedQueueUseCase
import com.example.domain.usecase.SubmitReviewUseCase
import com.example.presentation.auth.AuthScreen
import com.example.presentation.review.QuickNoteBottomSheet
import com.example.presentation.review.ReviewScreen
import com.example.presentation.review.ReviewViewModel
import com.example.ui.theme.AnkiFusionTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeUiPreferencesRepository : PreferencesRepository {
    private val state = MutableStateFlow(UserPreferences())
    override fun observePreferences(): Flow<UserPreferences> = state
    override suspend fun setActiveAccountFilter(filter: AccountFilter) {
        state.value = state.value.copy(activeAccountFilter = filter)
    }
    override suspend fun setAutoSyncEnabled(enabled: Boolean) {
        state.value = state.value.copy(autoSyncEnabled = enabled)
    }
    override suspend fun setWifiOnlySync(wifiOnly: Boolean) {
        state.value = state.value.copy(wifiOnlySync = wifiOnly)
    }
    override suspend fun setShowDueBadgesInWidget(show: Boolean) {
        state.value = state.value.copy(showDueBadgesInWidget = show)
    }
    override suspend fun setSyncFullCollectionAllowed(allowed: Boolean) {
        state.value = state.value.copy(syncFullCollectionAllowed = allowed)
    }
    override suspend fun setThemeMode(themeMode: ThemeMode) {
        state.value = state.value.copy(themeMode = themeMode)
    }
    override suspend fun setLastCloudSyncAt(timestamp: Long) {
        state.value = state.value.copy(updatedAt = timestamp)
    }
}

private class FakeUiSyncRepository : SyncRepository {
    override val isSyncing: Flow<Boolean> = MutableStateFlow(false)
    override val lastSyncMessage: Flow<String?> = MutableStateFlow(null)
    override suspend fun triggerFullSync(userId: String): Result<SyncResultSummary> =
        Result.success(SyncResultSummary(true, 0, 0, 0, 0, 0, "OK"))
    override suspend fun processPendingQueue(userId: String?): Result<SyncResultSummary> =
        Result.success(SyncResultSummary(true, 0, 0, 0, 0, 0, "OK"))
    override fun schedulePeriodicBackgroundSync() {}
    override fun triggerImmediateBackgroundSync() {}
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnkiFusionComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: CardDatabase
    private lateinit var dao: CardDao
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        viewModelStore = ViewModelStore()
        db = Room.inMemoryDatabaseBuilder(context, CardDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.cardDao()
    }

    @After
    fun teardown() {
        viewModelStore.clear()
        db.close()
    }

    @Test
    fun quickNoteBottomSheetRequiresTextAndInvokesSave() {
        var savedContent = ""
        composeRule.setContent {
            AnkiFusionTheme {
                QuickNoteBottomSheet(
                    initialText = "",
                    isEditing = false,
                    cardFrontPreview = "What does ACE convert?",
                    onDismiss = {},
                    onSave = { savedContent = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("quick_note_save_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("quick_note_text_field")
            .performTextInput("Converts Angiotensin I to II")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("quick_note_save_button").assertIsEnabled()
        composeRule.onNodeWithTag("quick_note_save_button").performClick()
        composeRule.waitForIdle()

        assertEquals("Converts Angiotensin I to II", savedContent)
    }

    @Test
    fun reviewScreenRevealsBackAppendsQuickNoteAndRecordsRating() {
        val prefsRepo = FakeUiPreferencesRepository()
        val cardRepo = CardRepositoryImpl(dao, AnkiDroidProvider(context), prefsRepo)
        val syncRepo = FakeUiSyncRepository()
        val now = System.currentTimeMillis()

        runBlocking {
            cardRepo.ensureDefaultProfiles()
            dao.upsertDecks(
                listOf(DeckEntity("ACCOUNT_A::1", "ACCOUNT_A", "1", "Cardiology", "", "CSV", true, now, now))
            )
            dao.upsertFlashcards(
                listOf(
                    FlashcardEntity(
                        cardId = "ACCOUNT_A::10",
                        accountId = "ACCOUNT_A",
                        deckId = "ACCOUNT_A::1",
                        sourceCardId = "10",
                        sourceNoteId = "10",
                        sourceCardOrd = 0,
                        sourceType = ProfileSourceType.CSV.name,
                        contentHash = ContentHashUtil.cardHash("ACCOUNT_A", "Pacemaker of heart?", "SA Node"),
                        frontContent = "Pacemaker of heart?",
                        backContent = "SA Node",
                        dueTimestamp = now - 1000,
                        isDueNow = true,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            )
        }

        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ReviewViewModel(
                    appContext = context,
                    observeUnifiedQueue = ObserveUnifiedQueueUseCase(cardRepo),
                    submitReviewUseCase = SubmitReviewUseCase(cardRepo),
                    addQuickNoteUseCase = AddQuickNoteUseCase(cardRepo),
                    editQuickNoteUseCase = EditQuickNoteUseCase(cardRepo),
                    deleteQuickNoteUseCase = DeleteQuickNoteUseCase(cardRepo),
                    cardRepository = cardRepo,
                    preferencesRepository = prefsRepo,
                    syncRepository = syncRepo
                ) as T
            }
        }
        val viewModel = ViewModelProvider(viewModelStore, factory)[ReviewViewModel::class.java]

        composeRule.setContent {
            AnkiFusionTheme {
                ReviewScreen(
                    deckIdFilter = null,
                    onOpenProfiles = {},
                    viewModel = viewModel
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            Thread.sleep(25)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            composeRule.onAllNodesWithTag("flashcard_front_text", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("flashcard_front_text", useUnmergedTree = true)
            .assertTextContains("Pacemaker of heart?")
        composeRule.onNodeWithTag("review_deck_name", useUnmergedTree = true)
            .assertTextContains("Cardiology")

        // Reveal back
        composeRule.onNodeWithTag("show_answer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("flashcard_back_text", useUnmergedTree = true)
            .assertTextContains("SA Node")

        // Open Quick Note sheet via FAB and append a note
        composeRule.onNodeWithTag("quick_note_fab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("quick_note_text_field")
            .performTextInput("Located in right atrium")
        composeRule.onNodeWithTag("quick_note_save_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            Thread.sleep(25)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            composeRule.onAllNodesWithText("Located in right atrium", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Original back content remains intact and quick note is displayed
        composeRule.onNodeWithTag("flashcard_back_text", useUnmergedTree = true)
            .assertTextContains("SA Node")
        composeRule.onNodeWithText("Located in right atrium", useUnmergedTree = true).assertExists()

        // Submit Good rating
        composeRule.onNodeWithTag("rating_good_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            Thread.sleep(25)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            composeRule.onAllNodesWithText("Queue Complete!").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("Queue Complete!").assertExists()
    }

    @Test
    fun authScreenShowsContinueOfflineWhenUnconfigured() {
        var continuedOffline = false
        composeRule.setContent {
            AnkiFusionTheme {
                AuthScreen(
                    onAuthSuccess = {},
                    onContinueOffline = { continuedOffline = true },
                    googleSignInAvailableOverride = false
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("google_sign_in_button").assertDoesNotExist()
        composeRule.onNodeWithTag("continue_offline_button")
            .performScrollTo()
            .assertIsEnabled()
        composeRule.onNodeWithTag("continue_offline_button").performClick()
        composeRule.waitForIdle()

        assertEquals(true, continuedOffline)
    }

    @Test
    fun authScreenRequiresGoogleSignInWhenConfigured() {
        composeRule.setContent {
            AnkiFusionTheme {
                AuthScreen(
                    onAuthSuccess = {},
                    onContinueOffline = null,
                    googleSignInAvailableOverride = true
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("google_sign_in_button").assertExists()
        composeRule.onNodeWithTag("continue_offline_button").assertDoesNotExist()
    }
}
