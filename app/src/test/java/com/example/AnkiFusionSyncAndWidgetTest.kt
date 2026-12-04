package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.anki.AnkiDroidProvider
import com.example.data.local.CardDao
import com.example.data.local.CardDatabase
import com.example.data.local.DeckEntity
import com.example.data.local.FlashcardEntity
import com.example.data.local.SyncOperationEntity
import com.example.data.repository.CardRepositoryImpl
import com.example.data.repository.ContentHashUtil
import com.example.domain.model.AccountFilter
import com.example.domain.model.AccountSlot
import com.example.domain.model.ProfileSourceType
import com.example.domain.model.ReviewRating
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import com.example.domain.repository.PreferencesRepository
import com.example.widget.RateCardAction
import com.example.widget.RefreshWidgetAction
import com.example.widget.ToggleAnswerAction
import com.example.widget.WidgetStateKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class WidgetPrefsFake : PreferencesRepository {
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnkiFusionSyncAndWidgetTest {

    private lateinit var context: Context
    private lateinit var db: CardDatabase
    private lateinit var dao: CardDao
    private lateinit var cardRepo: CardRepositoryImpl

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CardDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.cardDao()
        cardRepo = CardRepositoryImpl(dao, AnkiDroidProvider(context), WidgetPrefsFake())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun syncOperationQueueDeduplicatesAndPurgesCompleted() = runTest {
        val now = 1_700_000_000_000L
        val op1 = SyncOperationEntity(
            operationId = "op-1",
            targetSystem = "FIRESTORE",
            operationType = "PUSH_QUICK_NOTE",
            accountId = "ACCOUNT_A",
            entityId = "note-1",
            payloadJson = """{"noteId":"note-1"}""",
            dedupeKey = "DEDUPE_NOTE_1",
            createdAt = now,
            updatedAt = now
        )
        val duplicateOp = op1.copy(operationId = "op-2")

        val row1 = dao.enqueueSyncOperation(op1)
        val row2 = dao.enqueueSyncOperation(duplicateOp)
        assertTrue(row1 > 0L)
        assertEquals(-1L, row2)

        assertEquals(1, dao.getPendingSyncOperations().size)

        dao.updateSyncOperationStatus("op-1", "FAILED", 1, "Offline", now + 1000)
        assertEquals(1, dao.getPendingSyncOperations().size)
        assertEquals(1, dao.getPendingSyncOperations().single().retryCount)

        dao.updateSyncOperationStatus("op-1", "COMPLETED", 1, null, now + 2000)
        dao.purgeCompletedSyncOperations()
        assertTrue(dao.getPendingSyncOperations().isEmpty())
    }

    @Test
    fun consentDefaultsRequireExplicitOptInBeforeFullCollectionUpload() = runTest {
        cardRepo.ensureDefaultProfiles()
        val profiles = dao.getAllProfiles()
        assertEquals(2, profiles.size)
        assertTrue(profiles.none { it.collectionUploadConsent })

        cardRepo.updateProfileConfig(
            accountSlot = AccountSlot.ACCOUNT_A,
            displayName = "Medical Profile",
            collectionUploadConsent = true
        )
        val updatedA = dao.getProfileById("ACCOUNT_A")!!
        val untouchedB = dao.getProfileById("ACCOUNT_B")!!
        assertTrue(updatedA.collectionUploadConsent)
        assertEquals(false, untouchedB.collectionUploadConsent)
    }

    @Test
    fun widgetNextDueCardAndActionCallbacksContractWorkOffline() = runTest {
        val now = 1_700_000_000_000L
        cardRepo.ensureDefaultProfiles()
        dao.upsertDecks(
            listOf(DeckEntity("ACCOUNT_A::1", "ACCOUNT_A", "1", "Biochem", "", "CSV", true, now, now))
        )
        dao.upsertFlashcards(
            listOf(
                FlashcardEntity(
                    cardId = "ACCOUNT_A::c1",
                    accountId = "ACCOUNT_A",
                    deckId = "ACCOUNT_A::1",
                    sourceCardId = "c1",
                    sourceNoteId = "c1",
                    sourceCardOrd = 0,
                    sourceType = ProfileSourceType.CSV.name,
                    contentHash = ContentHashUtil.cardHash("ACCOUNT_A", "Kcat", "Turnover number"),
                    frontContent = "Kcat",
                    backContent = "Turnover number",
                    dueTimestamp = now - 2000,
                    isDueNow = true,
                    createdAt = now,
                    updatedAt = now
                ),
                FlashcardEntity(
                    cardId = "ACCOUNT_A::c2",
                    accountId = "ACCOUNT_A",
                    deckId = "ACCOUNT_A::1",
                    sourceCardId = "c2",
                    sourceNoteId = "c2",
                    sourceCardOrd = 0,
                    sourceType = ProfileSourceType.CSV.name,
                    contentHash = ContentHashUtil.cardHash("ACCOUNT_A", "Km", "Substrate affinity"),
                    frontContent = "Km",
                    backContent = "Substrate affinity",
                    dueTimestamp = now - 1000,
                    isDueNow = true,
                    createdAt = now,
                    updatedAt = now
                )
            )
        )

        // Glance requires zero-arg constructors on ActionCallback classes
        assertNotNull(ToggleAnswerAction::class.java.getDeclaredConstructor().newInstance())
        assertNotNull(RateCardAction::class.java.getDeclaredConstructor().newInstance())
        assertNotNull(RefreshWidgetAction::class.java.getDeclaredConstructor().newInstance())
        assertEquals("param_card_id", WidgetStateKeys.PARAM_CARD_ID.name)
        assertEquals("param_ease", WidgetStateKeys.PARAM_EASE.name)

        // First due card fetched offline
        val first = cardRepo.getNextDueFlashcard(AccountFilter.ALL)!!
        assertEquals("ACCOUNT_A::c1", first.cardId)

        // Simulate widget rating GOOD offline
        assertTrue(cardRepo.submitReview(first.cardId, ReviewRating.GOOD, 3500L).isSuccess)
        val second = cardRepo.getNextDueFlashcard(AccountFilter.ALL)!!
        assertEquals("ACCOUNT_A::c2", second.cardId)

        assertTrue(cardRepo.submitReview(second.cardId, ReviewRating.EASY, 3500L).isSuccess)
        assertNull(cardRepo.getNextDueFlashcard(AccountFilter.ALL))
    }
}
