package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.anki.AnkiDroidProvider
import com.example.data.anki.AnkiImporter
import com.example.data.local.AnkiProfileEntity
import com.example.data.local.CardDao
import com.example.data.local.CardDatabase
import com.example.data.local.DeckEntity
import com.example.data.local.FlashcardEntity
import com.example.data.repository.CardRepositoryImpl
import com.example.data.repository.ContentHashUtil
import com.example.domain.model.AccountFilter
import com.example.domain.model.AccountSlot
import com.example.domain.model.NoteSyncStatus
import com.example.domain.model.ProfileSourceType
import com.example.domain.model.ReviewRating
import com.example.domain.model.ReviewSyncState
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import com.example.domain.repository.PreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private class InMemoryPreferencesRepo : PreferencesRepository {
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
class AnkiFusionDatabaseAndRepoTest {

    private lateinit var context: Context
    private lateinit var db: CardDatabase
    private lateinit var dao: CardDao
    private lateinit var repo: CardRepositoryImpl
    private lateinit var importer: AnkiImporter

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CardDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.cardDao()
        repo = CardRepositoryImpl(
            cardDao = dao,
            ankiDroidProvider = AnkiDroidProvider(context),
            preferencesRepository = InMemoryPreferencesRepo()
        )
        importer = AnkiImporter(context)
    }

    @After
    fun teardown() {
        db.close()
    }

    private suspend fun seedDualAccounts() {
        val now = 1_700_000_000_000L
        repo.ensureDefaultProfiles()
        dao.upsertDecks(
            listOf(
                DeckEntity("ACCOUNT_A::10", "ACCOUNT_A", "10", "Anatomy", "", "APKG", true, now, now),
                DeckEntity("ACCOUNT_B::10", "ACCOUNT_B", "10", "Spanish", "", "CSV", true, now, now)
            )
        )
        dao.upsertFlashcards(
            listOf(
                FlashcardEntity(
                    cardId = "ACCOUNT_A::101",
                    accountId = "ACCOUNT_A",
                    deckId = "ACCOUNT_A::10",
                    sourceCardId = "101",
                    sourceNoteId = "201",
                    sourceCardOrd = 0,
                    sourceType = ProfileSourceType.APKG.name,
                    contentHash = ContentHashUtil.cardHash("ACCOUNT_A", "Femur", "Thigh bone"),
                    frontContent = "Femur",
                    backContent = "Thigh bone",
                    tags = "bones",
                    dueTimestamp = now - 5000,
                    originalAnkiDueRaw = 42L,
                    originalAnkiIntervalDays = 14,
                    originalAnkiEaseFactor = 2650,
                    originalAnkiReps = 6,
                    originalAnkiLapses = 1,
                    originalAnkiQueue = 2,
                    isDueNow = true,
                    reviewSyncState = ReviewSyncState.SYNCED.name,
                    createdAt = now,
                    updatedAt = now
                ),
                FlashcardEntity(
                    cardId = "ACCOUNT_B::101",
                    accountId = "ACCOUNT_B",
                    deckId = "ACCOUNT_B::10",
                    sourceCardId = "101",
                    sourceNoteId = "201",
                    sourceCardOrd = 0,
                    sourceType = ProfileSourceType.CSV.name,
                    contentHash = ContentHashUtil.cardHash("ACCOUNT_B", "Madrugada", "Early morning"),
                    frontContent = "Madrugada",
                    backContent = "Early morning",
                    tags = "vocab",
                    dueTimestamp = now - 1000,
                    originalAnkiDueRaw = 0L,
                    originalAnkiIntervalDays = 0,
                    originalAnkiEaseFactor = 2500,
                    originalAnkiReps = 0,
                    originalAnkiLapses = 0,
                    originalAnkiQueue = 0,
                    isDueNow = true,
                    reviewSyncState = ReviewSyncState.LOCAL_ONLY.name,
                    createdAt = now,
                    updatedAt = now
                )
            )
        )
    }

    @Test
    fun dualAccountNamespacesIsolateCardsAndMergeUnifiedQueue() = runTest {
        seedDualAccounts()

        val unified = repo.observeDueFlashcards(AccountFilter.ALL).first()
        assertEquals(2, unified.size)
        assertEquals("ACCOUNT_A::101", unified[0].cardId)
        assertEquals("ACCOUNT_B::101", unified[1].cardId)

        val onlyA = repo.observeDueFlashcards(AccountFilter.ACCOUNT_A).first()
        assertEquals(1, onlyA.size)
        assertEquals("Anatomy", onlyA[0].deckName)

        val onlyB = repo.observeDueFlashcards(AccountFilter.ACCOUNT_B).first()
        assertEquals(1, onlyB.size)
        assertEquals("Spanish", onlyB[0].deckName)

        // Deleting Account A decks leaves Account B untouched
        dao.deleteDecksForAccount("ACCOUNT_A")
        val remaining = repo.observeDueFlashcards(AccountFilter.ALL).first()
        assertEquals(1, remaining.size)
        assertEquals("ACCOUNT_B", remaining[0].accountId)
    }

    @Test
    fun submitReviewPreservesOriginalSchedulingAndPreventsDuplicateSubmissions() = runTest {
        seedDualAccounts()

        // First review: AGAIN keeps card in local session queue while preserving original Anki metadata
        val firstResult = repo.submitReview("ACCOUNT_A::101", ReviewRating.AGAIN, 2200L)
        assertTrue(firstResult.isSuccess)
        val record = firstResult.getOrThrow()
        assertEquals(14, record.preservedOriginalIntervalDays)
        assertEquals(2650, record.preservedOriginalEaseFactor)

        val afterAgain = dao.getFlashcardById("ACCOUNT_A::101")!!
        assertTrue(afterAgain.isDueNow)
        assertEquals(14, afterAgain.originalAnkiIntervalDays)
        assertEquals(2650, afterAgain.originalAnkiEaseFactor)
        assertEquals(42L, afterAgain.originalAnkiDueRaw)
        assertEquals(6, afterAgain.originalAnkiReps)
        assertEquals(1, afterAgain.originalAnkiLapses)
        assertEquals(ReviewSyncState.LOCAL_ONLY.name, afterAgain.reviewSyncState)

        // Immediate double-submit within 1500ms must fail safely
        val duplicateAttempt = repo.submitReview("ACCOUNT_A::101", ReviewRating.GOOD, 100L)
        assertTrue(duplicateAttempt.isFailure)

        // GOOD rating on Account B marks card non-due locally and queues cloud push
        val goodResult = repo.submitReview("ACCOUNT_B::101", ReviewRating.GOOD, 1800L)
        assertTrue(goodResult.isSuccess)
        val afterGood = dao.getFlashcardById("ACCOUNT_B::101")!!
        assertFalse(afterGood.isDueNow)

        val pendingOps = dao.getPendingSyncOperations()
        assertTrue(pendingOps.any { it.operationType == "PUSH_REVIEW" && it.entityId == goodResult.getOrThrow().reviewId })
    }

    @Test
    fun quickNoteAppendsWithoutOverwritingBackAndSupportsEditDelete() = runTest {
        seedDualAccounts()

        val added = repo.addQuickNote("ACCOUNT_A::101", "Mnemonic: Femur = Forever Longest")
        assertTrue(added.isSuccess)
        val note = added.getOrThrow()
        assertEquals(NoteSyncStatus.LOCAL_ONLY, note.ankiSyncStatus)

        val hydrated = repo.getFlashcardById("ACCOUNT_A::101")!!
        assertEquals("Thigh bone", hydrated.backContent)
        assertEquals(1, hydrated.quickNotes.size)
        val rendered = hydrated.renderedBackWithNotes()
        assertTrue(rendered.contains("Thigh bone"))
        assertTrue(rendered.contains("[Quick Note] Mnemonic: Femur = Forever Longest"))

        // Edit
        val updated = repo.updateQuickNote(note.noteId, "Mnemonic: Femur = Longest human bone")
        assertTrue(updated.isSuccess)
        val afterEdit = repo.getFlashcardById("ACCOUNT_A::101")!!
        assertEquals("Mnemonic: Femur = Longest human bone", afterEdit.quickNotes.single().content)

        // Soft delete
        val deleted = repo.deleteQuickNote(note.noteId)
        assertTrue(deleted.isSuccess)
        val afterDelete = repo.getFlashcardById("ACCOUNT_A::101")!!
        assertTrue(afterDelete.quickNotes.isEmpty())
        assertEquals("Thigh bone", afterDelete.backContent)
        assertTrue(dao.getPendingSyncOperations().any { it.operationType == "DELETE_QUICK_NOTE" && it.entityId == note.noteId })
    }

    @Test
    fun csvAndApkgImportersSkipSameAccountDuplicatesAndIsolateAccounts() = runTest {
        val csv = """
            Front,Back,Deck,Tags
            ATP,"Cellular energy currency",Bio,cell
            ATP,"Cellular energy currency",Bio,cell
            Mitochondria,"Powerhouse of the cell",Bio,organelle
        """.trimIndent()

        val firstImport = importer.importCsvStream(
            accountSlot = AccountSlot.ACCOUNT_A,
            inputStream = ByteArrayInputStream(csv.toByteArray()),
            defaultDeckTitle = "bio.csv",
            existingContentHashes = emptySet(),
            existingSourceCardIds = emptySet()
        ).getOrThrow()

        assertEquals(2, firstImport.cards.size)
        assertEquals(1, firstImport.duplicatesSkipped)
        dao.importAccountCollectionTransaction(
            profile = AnkiProfileEntity("ACCOUNT_A", "Account A", "CSV", isConnected = true),
            decks = firstImport.decks,
            cards = firstImport.cards,
            markMissingAsDeleted = false,
            now = System.currentTimeMillis()
        )

        // Re-importing same CSV into Account A skips all duplicates
        val existingHashesA = dao.getContentHashesForAccount("ACCOUNT_A").toSet()
        val existingIdsA = dao.getFlashcardsForAccount("ACCOUNT_A").map { it.sourceCardId }.toSet()
        val secondImportA = importer.importCsvStream(
            accountSlot = AccountSlot.ACCOUNT_A,
            inputStream = ByteArrayInputStream(csv.toByteArray()),
            defaultDeckTitle = "bio.csv",
            existingContentHashes = existingHashesA,
            existingSourceCardIds = existingIdsA
        ).getOrThrow()
        assertEquals(0, secondImportA.cards.size)
        assertEquals(3, secondImportA.duplicatesSkipped)

        // Importing identical CSV into Account B succeeds cleanly (isolated namespace)
        val importB = importer.importCsvStream(
            accountSlot = AccountSlot.ACCOUNT_B,
            inputStream = ByteArrayInputStream(csv.toByteArray()),
            defaultDeckTitle = "bio.csv",
            existingContentHashes = emptySet(),
            existingSourceCardIds = emptySet()
        ).getOrThrow()
        assertEquals(2, importB.cards.size)
        assertTrue(importB.cards.all { it.cardId.startsWith("ACCOUNT_B::") })

        // Test genuine zipped .apkg collection.anki21 SQLite parsing + scheduling preservation
        val apkgBytes = buildSampleApkgBytes()
        val apkgResult = importer.importApkgStream(
            accountSlot = AccountSlot.ACCOUNT_B,
            inputStream = ByteArrayInputStream(apkgBytes),
            existingContentHashes = emptySet(),
            existingSourceCardIds = emptySet()
        ).getOrThrow()

        assertEquals(1, apkgResult.cards.size)
        val card = apkgResult.cards.single()
        assertEquals("ACCOUNT_B::9001", card.cardId)
        assertEquals(21, card.originalAnkiIntervalDays)
        assertEquals(2700, card.originalAnkiEaseFactor)
        assertEquals(9, card.originalAnkiReps)
        assertNotNull(apkgResult.decks.firstOrNull { it.name == "Clinical Neuro" })
    }

    private fun buildSampleApkgBytes(): ByteArray {
        val dbFile = File.createTempFile("test_anki_", ".sqlite", context.cacheDir)
        try {
            val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            sqlite.use {
                it.execSQL("CREATE TABLE col (crt INTEGER, decks TEXT)")
                it.execSQL(
                    """
                    CREATE TABLE notes (
                        id INTEGER PRIMARY KEY,
                        flds TEXT,
                        tags TEXT
                    )
                    """.trimIndent()
                )
                it.execSQL(
                    """
                    CREATE TABLE cards (
                        id INTEGER PRIMARY KEY,
                        nid INTEGER,
                        did INTEGER,
                        ord INTEGER,
                        queue INTEGER,
                        type INTEGER,
                        due INTEGER,
                        ivl INTEGER,
                        factor INTEGER,
                        reps INTEGER,
                        lapses INTEGER
                    )
                    """.trimIndent()
                )
                it.execSQL(
                    "INSERT INTO col (crt, decks) VALUES (?, ?)",
                    arrayOf<Any>(1_700_000_000L, """{"55":{"name":"Clinical Neuro","desc":"Cranial nerves"}}""")
                )
                it.execSQL(
                    "INSERT INTO notes (id, flds, tags) VALUES (?, ?, ?)",
                    arrayOf<Any>(8001L, "CN VII nerve?\u001fFacial nerve", "neuro")
                )
                it.execSQL(
                    "INSERT INTO cards (id, nid, did, ord, queue, type, due, ivl, factor, reps, lapses) VALUES (9001, 8001, 55, 0, 2, 2, 1, 21, 2700, 9, 0)"
                )
            }
            val baos = ByteArrayOutputStream()
            ZipOutputStream(baos).use { zip ->
                zip.putNextEntry(ZipEntry("collection.anki21"))
                zip.write(dbFile.readBytes())
                zip.closeEntry()
            }
            return baos.toByteArray()
        } finally {
            dbFile.delete()
        }
    }
}
