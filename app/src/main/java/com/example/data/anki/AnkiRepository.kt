package com.example.data.anki

import android.net.Uri
import com.example.data.local.AnkiProfileEntity
import com.example.data.local.CardDao
import com.example.data.local.DeckEntity
import com.example.data.local.FlashcardEntity
import com.example.data.repository.ContentHashUtil
import com.example.domain.model.AccountSlot
import com.example.domain.model.ImportSummary
import com.example.domain.model.ProfileSourceType
import com.example.domain.repository.AnkiSourceRepository
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AnkiRepository @Inject constructor(
    private val cardDao: CardDao,
    private val ankiDroidProvider: AnkiDroidProvider,
    private val ankiImporter: AnkiImporter
) : AnkiSourceRepository {

    override fun isAnkiDroidInstalled(): Boolean = ankiDroidProvider.isAnkiDroidInstalled()

    override fun hasAnkiDroidPermission(): Boolean = ankiDroidProvider.hasReadWritePermission()

    override fun getActiveAnkiDroidAccountBinding(): AccountSlot? = runBlocking {
        cardDao.getAllProfiles()
            .firstOrNull { it.sourceType == ProfileSourceType.ANKIDROID.name && it.isConnected }
            ?.let { AccountSlot.fromId(it.accountId) }
    }

    override suspend fun syncFromAnkiDroid(accountSlot: AccountSlot): Result<ImportSummary> {
        val fetched = ankiDroidProvider.fetchDecksAndDueCards()
        return fetched.mapCatching { (deckRows, cardRows) ->
            val now = System.currentTimeMillis()
            val existingProfile = cardDao.getProfileById(accountSlot.id)
                ?: AnkiProfileEntity(
                    accountId = accountSlot.id,
                    displayName = accountSlot.defaultLabel,
                    sourceType = ProfileSourceType.ANKIDROID.name
                )

            val existingCardsMap = cardDao.getFlashcardsForAccount(accountSlot.id)
                .associateBy { it.sourceCardId }

            val decks = deckRows.map { row ->
                DeckEntity(
                    deckId = "${accountSlot.id}::${row.sourceDeckId}",
                    accountId = accountSlot.id,
                    sourceDeckId = row.sourceDeckId,
                    name = row.name,
                    description = row.description,
                    sourceType = ProfileSourceType.ANKIDROID.name,
                    isSourceAvailable = true,
                    createdAt = now,
                    updatedAt = now
                )
            }

            val cards = cardRows.map { row ->
                val prev = existingCardsMap[row.sourceCardId]
                val contentHash = ContentHashUtil.cardHash(accountSlot.id, row.frontContent, row.backContent)
                FlashcardEntity(
                    cardId = "${accountSlot.id}::${row.sourceCardId}",
                    accountId = accountSlot.id,
                    deckId = "${accountSlot.id}::${row.sourceDeckId}",
                    sourceCardId = row.sourceCardId,
                    sourceNoteId = row.sourceNoteId,
                    sourceCardOrd = row.cardOrd,
                    sourceType = ProfileSourceType.ANKIDROID.name,
                    contentHash = contentHash,
                    frontContent = row.frontContent,
                    backContent = row.backContent,
                    tags = row.tags,
                    dueTimestamp = row.dueTimestamp,
                    originalAnkiDueRaw = prev?.originalAnkiDueRaw ?: row.dueTimestamp,
                    originalAnkiIntervalDays = prev?.originalAnkiIntervalDays ?: 0,
                    originalAnkiEaseFactor = prev?.originalAnkiEaseFactor ?: 2500,
                    originalAnkiReps = prev?.originalAnkiReps ?: 0,
                    originalAnkiLapses = prev?.originalAnkiLapses ?: 0,
                    originalAnkiQueue = prev?.originalAnkiQueue ?: 2,
                    isDueNow = true,
                    localSessionReviewedAt = null,
                    reviewSyncState = "SYNCED",
                    isSourceDeleted = false,
                    createdAt = prev?.createdAt ?: now,
                    updatedAt = now
                )
            }

            val updatedProfile = existingProfile.copy(
                sourceType = ProfileSourceType.ANKIDROID.name,
                ankiDroidProfileTag = "AnkiDroid Active Profile",
                isConnected = true,
                lastSyncedAt = now,
                updatedAt = now
            )

            cardDao.importAccountCollectionTransaction(
                profile = updatedProfile,
                decks = decks,
                cards = cards,
                markMissingAsDeleted = true,
                now = now
            )

            ImportSummary(
                accountId = accountSlot.id,
                sourceType = ProfileSourceType.ANKIDROID,
                decksImported = decks.size,
                cardsImported = cards.size,
                duplicatesSkipped = 0,
                message = "Synced ${cards.size} due cards across ${decks.size} decks from AnkiDroid."
            )
        }
    }

    override suspend fun importFromUri(
        accountSlot: AccountSlot,
        uri: Uri,
        displayFileName: String?
    ): Result<ImportSummary> {
        val existingHashes = cardDao.getContentHashesForAccount(accountSlot.id).toSet()
        val existingIds = cardDao.getFlashcardsForAccount(accountSlot.id).map { it.sourceCardId }.toSet()

        val parsedResult = ankiImporter.importFromUri(
            accountSlot = accountSlot,
            uri = uri,
            displayFileName = displayFileName,
            existingContentHashes = existingHashes,
            existingSourceCardIds = existingIds
        )

        return parsedResult.mapCatching { parsed ->
            val now = System.currentTimeMillis()
            val existingProfile = cardDao.getProfileById(accountSlot.id)
                ?: AnkiProfileEntity(
                    accountId = accountSlot.id,
                    displayName = accountSlot.defaultLabel,
                    sourceType = parsed.sourceType.name
                )

            val updatedProfile = existingProfile.copy(
                sourceType = parsed.sourceType.name,
                ankiDroidProfileTag = displayFileName ?: parsed.sourceType.name,
                isConnected = true,
                lastSyncedAt = now,
                updatedAt = now
            )

            cardDao.importAccountCollectionTransaction(
                profile = updatedProfile,
                decks = parsed.decks,
                cards = parsed.cards,
                markMissingAsDeleted = false,
                now = now
            )

            ImportSummary(
                accountId = accountSlot.id,
                sourceType = parsed.sourceType,
                decksImported = parsed.decks.size,
                cardsImported = parsed.cards.size,
                duplicatesSkipped = parsed.duplicatesSkipped,
                message = "Imported ${parsed.cards.size} cards (${parsed.duplicatesSkipped} duplicates skipped)."
            )
        }
    }

    override suspend fun disconnectProfile(accountSlot: AccountSlot): Result<Unit> = runCatching {
        val now = System.currentTimeMillis()
        val existing = cardDao.getProfileById(accountSlot.id)
            ?: AnkiProfileEntity(
                accountId = accountSlot.id,
                displayName = accountSlot.defaultLabel,
                sourceType = ProfileSourceType.UNCONFIGURED.name
            )
        cardDao.deleteDecksForAccount(accountSlot.id)
        cardDao.upsertProfile(
            existing.copy(
                sourceType = ProfileSourceType.UNCONFIGURED.name,
                ankiDroidProfileTag = null,
                isConnected = false,
                totalCardsImported = 0,
                updatedAt = now
            )
        )
    }
}
