package com.example.data.anki

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Integrates with AnkiDroid's documented ContentProvider API (`FlashCardsContract`).
 *
 * Verified AnkiDroid Contract Details & Constraints:
 * - Authority: `com.ichi2.anki.flashcards`
 * - URIs:
 *   - `content://com.ichi2.anki.flashcards/decks`
 *   - `content://com.ichi2.anki.flashcards/notes`
 *   - `content://com.ichi2.anki.flashcards/notes_v2`
 *   - `content://com.ichi2.anki.flashcards/review_info`
 * - Permission: `com.ichi2.anki.permission.READ_WRITE_DATABASE` (dangerous permission;
 *   manifest declaration alone does NOT grant access—must be granted at runtime AND
 *   AnkiDroid API access must be enabled by the user).
 * - Architectural Limitation: AnkiDroid exposes only the single currently active profile
 *   through `com.ichi2.anki.flashcards`. It does not permit raw SQLite file writes or
 *   simultaneous multi-profile ContentProvider queries.
 */
@Singleton
class AnkiDroidProvider @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "AnkiDroidProvider"
        const val AUTHORITY = "com.ichi2.anki.flashcards"
        const val PERMISSION_READ_WRITE_DATABASE = "com.ichi2.anki.permission.READ_WRITE_DATABASE"

        val DECKS_URI: Uri = Uri.parse("content://$AUTHORITY/decks")
        val NOTES_URI: Uri = Uri.parse("content://$AUTHORITY/notes")
        val NOTES_V2_URI: Uri = Uri.parse("content://$AUTHORITY/notes_v2")
        val REVIEW_INFO_URI: Uri = Uri.parse("content://$AUTHORITY/review_info")

        private val ANKIDROID_PACKAGES = listOf(
            "com.ichi2.anki",
            "com.ichi2.anki.A",
            "com.ichi2.anki.debug"
        )
        private const val FIELD_SEPARATOR = "\u001f"
    }

    data class AnkiDroidDeckRow(
        val sourceDeckId: String,
        val name: String,
        val description: String
    )

    data class AnkiDroidCardRow(
        val sourceCardId: String,
        val sourceNoteId: String,
        val sourceDeckId: String,
        val cardOrd: Int,
        val frontContent: String,
        val backContent: String,
        val tags: String,
        val dueTimestamp: Long
    )

    sealed interface AnkiWriteOutcome {
        data object Synced : AnkiWriteOutcome
        data object NotInstalled : AnkiWriteOutcome
        data object PermissionDenied : AnkiWriteOutcome
        data class Failed(val reason: String) : AnkiWriteOutcome
    }

    fun isAnkiDroidInstalled(): Boolean {
        val pm = context.packageManager
        val providerAvailable = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveContentProvider(AUTHORITY, PackageManager.ComponentInfoFlags.of(0L)) != null
            } else {
                @Suppress("DEPRECATION")
                pm.resolveContentProvider(AUTHORITY, 0) != null
            }
        }.getOrDefault(false)
        if (providerAvailable) return true

        return ANKIDROID_PACKAGES.any { pkg ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
        }
    }

    fun hasReadWritePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            PERMISSION_READ_WRITE_DATABASE
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun fetchDecksAndDueCards(): Result<Pair<List<AnkiDroidDeckRow>, List<AnkiDroidCardRow>>> =
        withContext(Dispatchers.IO) {
            if (!isAnkiDroidInstalled()) {
                return@withContext Result.failure(
                    IllegalStateException("AnkiDroid is not installed on this device. Use .apkg or .csv import for offline profiles.")
                )
            }
            if (!hasReadWritePermission()) {
                return@withContext Result.failure(
                    SecurityException("Permission com.ichi2.anki.permission.READ_WRITE_DATABASE not granted.")
                )
            }

            try {
                val decks = queryDecks()
                val notesMap = queryNotes()
                val reviewCards = queryDueReviewCards(notesMap, decks.firstOrNull()?.sourceDeckId ?: "1")
                Result.success(decks to reviewCards)
            } catch (e: SecurityException) {
                Log.w(TAG, "AnkiDroid permission denied", e)
                Result.failure(e)
            } catch (e: Exception) {
                Log.e(TAG, "Failed querying AnkiDroid ContentProvider", e)
                Result.failure(e)
            }
        }

    private fun queryDecks(): List<AnkiDroidDeckRow> {
        val result = mutableListOf<AnkiDroidDeckRow>()
        val projection = arrayOf("deck_id", "deck_name", "deck_desc")
        context.contentResolver.query(DECKS_URI, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex("deck_id")
            val nameIdx = cursor.getColumnIndex("deck_name")
            val descIdx = cursor.getColumnIndex("deck_desc")
            while (cursor.moveToNext()) {
                val deckId = if (idIdx >= 0) cursor.getLong(idIdx).toString() else continue
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else "Deck $deckId"
                val desc = if (descIdx >= 0) cursor.getString(descIdx).orEmpty() else ""
                result.add(AnkiDroidDeckRow(deckId, name.ifBlank { "Default" }, desc))
            }
        }
        return result
    }

    private data class NoteFields(val fields: List<String>, val tags: String)

    private fun queryNotes(): Map<String, NoteFields> {
        val notes = mutableMapOf<String, NoteFields>()
        val projection = arrayOf("_id", "flds", "tags")
        context.contentResolver.query(NOTES_V2_URI, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex("_id")
            val fldsIdx = cursor.getColumnIndex("flds")
            val tagsIdx = cursor.getColumnIndex("tags")
            while (cursor.moveToNext()) {
                val noteId = if (idIdx >= 0) cursor.getLong(idIdx).toString() else continue
                val rawFlds = if (fldsIdx >= 0) cursor.getString(fldsIdx).orEmpty() else ""
                val tags = if (tagsIdx >= 0) cursor.getString(tagsIdx).orEmpty() else ""
                val split = rawFlds.split(FIELD_SEPARATOR)
                notes[noteId] = NoteFields(split, tags.trim())
            }
        }
        return notes
    }

    private fun queryDueReviewCards(
        notesMap: Map<String, NoteFields>,
        fallbackDeckId: String
    ): List<AnkiDroidCardRow> {
        val cards = mutableListOf<AnkiDroidCardRow>()
        val now = System.currentTimeMillis()
        val projection = arrayOf("note_id", "card_ord")
        context.contentResolver.query(REVIEW_INFO_URI, projection, null, null, null)?.use { cursor ->
            val noteIdx = cursor.getColumnIndex("note_id")
            val ordIdx = cursor.getColumnIndex("card_ord")
            val deckIdx = cursor.getColumnIndex("deck_id")
            while (cursor.moveToNext()) {
                val noteId = if (noteIdx >= 0) cursor.getLong(noteIdx).toString() else continue
                val cardOrd = if (ordIdx >= 0) cursor.getInt(ordIdx) else 0
                val deckId = if (deckIdx >= 0) cursor.getLong(deckIdx).toString() else fallbackDeckId
                val note = notesMap[noteId] ?: continue
                val front = AnkiCardHtmlSanitizer.clean(note.fields.getOrNull(0).orEmpty())
                val back = AnkiCardHtmlSanitizer.clean(
                    note.fields.drop(1).joinToString("\n\n").ifBlank { note.fields.getOrNull(0).orEmpty() }
                )
                if (front.isBlank()) continue
                cards.add(
                    AnkiDroidCardRow(
                        sourceCardId = "${noteId}_ord_$cardOrd",
                        sourceNoteId = noteId,
                        sourceDeckId = deckId,
                        cardOrd = cardOrd,
                        frontContent = front,
                        backContent = back,
                        tags = note.tags,
                        dueTimestamp = now
                    )
                )
            }
        }
        return cards
    }

    suspend fun submitReview(
        sourceNoteId: String,
        cardOrd: Int,
        ease: Int,
        timeTakenMs: Long
    ): AnkiWriteOutcome = withContext(Dispatchers.IO) {
        if (!isAnkiDroidInstalled()) return@withContext AnkiWriteOutcome.NotInstalled
        if (!hasReadWritePermission()) return@withContext AnkiWriteOutcome.PermissionDenied
        val noteIdLong = sourceNoteId.toLongOrNull()
            ?: return@withContext AnkiWriteOutcome.Failed("Invalid AnkiDroid note ID: $sourceNoteId")

        return@withContext try {
            val values = ContentValues().apply {
                put("note_id", noteIdLong)
                put("card_ord", cardOrd)
                put("ease", ease)
                put("time_taken", timeTakenMs.coerceAtLeast(100L))
            }
            val updated = context.contentResolver.update(REVIEW_INFO_URI, values, null, null)
            if (updated > 0) AnkiWriteOutcome.Synced
            else AnkiWriteOutcome.Failed("AnkiDroid review_info returned 0 rows updated")
        } catch (e: SecurityException) {
            AnkiWriteOutcome.PermissionDenied
        } catch (e: Exception) {
            Log.w(TAG, "submitReview failed", e)
            AnkiWriteOutcome.Failed(e.localizedMessage ?: "AnkiDroid review sync failed")
        }
    }

    suspend fun appendQuickNoteToAnkiNote(
        sourceNoteId: String,
        noteText: String
    ): AnkiWriteOutcome = withContext(Dispatchers.IO) {
        if (!isAnkiDroidInstalled()) return@withContext AnkiWriteOutcome.NotInstalled
        if (!hasReadWritePermission()) return@withContext AnkiWriteOutcome.PermissionDenied
        val noteIdLong = sourceNoteId.toLongOrNull()
            ?: return@withContext AnkiWriteOutcome.Failed("Non-AnkiDroid note ID")

        return@withContext try {
            val noteUri = Uri.withAppendedPath(NOTES_URI, noteIdLong.toString())
            var currentFlds: String? = null
            context.contentResolver.query(noteUri, arrayOf("flds"), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex("flds")
                    if (idx >= 0) currentFlds = cursor.getString(idx)
                }
            }
            val existingFields = currentFlds?.split(FIELD_SEPARATOR)?.toMutableList()
                ?: return@withContext AnkiWriteOutcome.Failed("Source note not found in AnkiDroid")

            val targetIndex = if (existingFields.size > 1) 1 else 0
            val existingValue = existingFields[targetIndex]
            val formattedAddition = "<br><br><i>[AnkiFusion Note]</i> ${noteText.trim()}"
            if (!existingValue.contains(noteText.trim())) {
                existingFields[targetIndex] = existingValue + formattedAddition
            }

            val values = ContentValues().apply {
                put("flds", existingFields.joinToString(FIELD_SEPARATOR))
            }
            val updated = context.contentResolver.update(noteUri, values, null, null)
            if (updated > 0) AnkiWriteOutcome.Synced
            else AnkiWriteOutcome.Failed("AnkiDroid note update returned 0 rows")
        } catch (e: SecurityException) {
            AnkiWriteOutcome.PermissionDenied
        } catch (e: Exception) {
            Log.w(TAG, "appendQuickNoteToAnkiNote failed", e)
            AnkiWriteOutcome.Failed(e.localizedMessage ?: "AnkiDroid note update failed")
        }
    }
}
