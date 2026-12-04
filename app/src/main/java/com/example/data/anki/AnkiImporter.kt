package com.example.data.anki

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.text.Html
import com.example.data.local.DeckEntity
import com.example.data.local.FlashcardEntity
import com.example.data.repository.ContentHashUtil
import com.example.domain.model.AccountSlot
import com.example.domain.model.ProfileSourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

object AnkiCardHtmlSanitizer {
    fun clean(raw: String): String {
        if (raw.isBlank()) return ""
        val withoutMediaTokens = raw
            .replace(Regex("\\[sound:[^\\]]+\\]"), "")
            .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
        val plain = Html.fromHtml(withoutMediaTokens, Html.FROM_HTML_MODE_LEGACY).toString()
        return plain
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}

@Singleton
class AnkiImporter @Inject constructor(
    @ApplicationContext private val context: Context
) {
    data class ParsedCollection(
        val sourceType: ProfileSourceType,
        val decks: List<DeckEntity>,
        val cards: List<FlashcardEntity>,
        val duplicatesSkipped: Int
    )

    suspend fun importFromUri(
        accountSlot: AccountSlot,
        uri: Uri,
        displayFileName: String?,
        existingContentHashes: Set<String>,
        existingSourceCardIds: Set<String>
    ): Result<ParsedCollection> = withContext(Dispatchers.IO) {
        try {
            val lowerName = (displayFileName ?: uri.lastPathSegment.orEmpty()).lowercase()
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(IllegalStateException("Unable to open selected file"))

            stream.use { input ->
                when {
                    lowerName.endsWith(".apkg") || lowerName.endsWith(".colpkg") -> {
                        importApkgStream(accountSlot, input, existingContentHashes, existingSourceCardIds)
                    }
                    lowerName.endsWith(".csv") || lowerName.endsWith(".tsv") || lowerName.endsWith(".txt") -> {
                        importCsvStream(accountSlot, input, displayFileName ?: "Imported CSV", existingContentHashes, existingSourceCardIds)
                    }
                    else -> {
                        // Sniff ZIP magic header ("PK") to support extensionless URIs
                        val buffered = input.buffered()
                        buffered.mark(4)
                        val header = ByteArray(2)
                        val read = buffered.read(header)
                        buffered.reset()
                        if (read == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()) {
                            importApkgStream(accountSlot, buffered, existingContentHashes, existingSourceCardIds)
                        } else {
                            importCsvStream(accountSlot, buffered, displayFileName ?: "Imported CSV", existingContentHashes, existingSourceCardIds)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun importApkgStream(
        accountSlot: AccountSlot,
        inputStream: InputStream,
        existingContentHashes: Set<String>,
        existingSourceCardIds: Set<String>
    ): Result<ParsedCollection> {
        val tempDbFile = File.createTempFile("ankifusion_import_", ".sqlite", context.cacheDir)
        var foundSqliteDb = false
        var hasModernZstdOnly = false

        try {
            ZipInputStream(inputStream).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name.lowercase()
                    if (name == "collection.anki21" || name == "collection.anki2") {
                        FileOutputStream(tempDbFile).use { out ->
                            zip.copyTo(out)
                        }
                        foundSqliteDb = true
                        if (name == "collection.anki21") break
                    } else if (name == "collection.anki21b") {
                        hasModernZstdOnly = true
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            if (!foundSqliteDb) {
                val msg = if (hasModernZstdOnly) {
                    "This .apkg uses Zstandard-compressed Anki 2.1b format. Re-export from Anki Desktop with 'Support older Anki versions' enabled."
                } else {
                    "No valid collection.anki21 or collection.anki2 database found inside .apkg archive."
                }
                return Result.failure(IllegalArgumentException(msg))
            }

            return parseAnkiSqlite(
                dbFile = tempDbFile,
                accountSlot = accountSlot,
                existingContentHashes = existingContentHashes,
                existingSourceCardIds = existingSourceCardIds
            )
        } finally {
            runCatching { tempDbFile.delete() }
        }
    }

    private fun parseAnkiSqlite(
        dbFile: File,
        accountSlot: AccountSlot,
        existingContentHashes: Set<String>,
        existingSourceCardIds: Set<String>
    ): Result<ParsedCollection> {
        val now = System.currentTimeMillis()
        val seenHashes = existingContentHashes.toMutableSet()
        val seenSourceIds = existingSourceCardIds.toMutableSet()
        var duplicatesSkipped = 0

        val db = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        return db.use { sqlite ->
            val deckMap = mutableMapOf<String, DeckEntity>()
            var collectionCreatedSec = now / 1000L

            sqlite.rawQuery("SELECT crt, decks FROM col LIMIT 1", null).use { cursor ->
                if (cursor.moveToFirst()) {
                    collectionCreatedSec = cursor.getLong(0)
                    val decksJsonStr = cursor.getString(1) ?: "{}"
                    val decksJson = JSONObject(decksJsonStr)
                    val keys = decksJson.keys()
                    while (keys.hasNext()) {
                        val sourceDeckId = keys.next()
                        val deckObj = decksJson.optJSONObject(sourceDeckId) ?: continue
                        val deckName = deckObj.optString("name", "Deck $sourceDeckId")
                        val desc = deckObj.optString("desc", "")
                        deckMap[sourceDeckId] = DeckEntity(
                            deckId = "${accountSlot.id}::$sourceDeckId",
                            accountId = accountSlot.id,
                            sourceDeckId = sourceDeckId,
                            name = deckName,
                            description = AnkiCardHtmlSanitizer.clean(desc),
                            sourceType = ProfileSourceType.APKG.name,
                            isSourceAvailable = true,
                            createdAt = now,
                            updatedAt = now
                        )
                    }
                }
            }

            val cards = mutableListOf<FlashcardEntity>()
            val query = """
                SELECT c.id, c.nid, c.did, c.ord, c.queue, c.type, c.due, c.ivl, c.factor, c.reps, c.lapses, n.flds, n.tags
                FROM cards c
                INNER JOIN notes n ON c.nid = n.id
            """.trimIndent()

            sqlite.rawQuery(query, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val sourceCardId = cursor.getLong(0).toString()
                    val sourceNoteId = cursor.getLong(1).toString()
                    val sourceDeckId = cursor.getLong(2).toString()
                    val cardOrd = cursor.getInt(3)
                    val queue = cursor.getInt(4)
                    val cardType = cursor.getInt(5)
                    val dueRaw = cursor.getLong(6)
                    val ivlDays = cursor.getInt(7)
                    val factor = cursor.getInt(8).takeIf { it > 0 } ?: 2500
                    val reps = cursor.getInt(9)
                    val lapses = cursor.getInt(10)
                    val rawFields = cursor.getString(11).orEmpty().split("\u001f")
                    val tags = cursor.getString(12).orEmpty().trim()

                    val front = AnkiCardHtmlSanitizer.clean(rawFields.getOrNull(0).orEmpty())
                    val back = AnkiCardHtmlSanitizer.clean(
                        rawFields.drop(1).joinToString("\n\n").ifBlank { front }
                    )
                    if (front.isBlank()) continue

                    val contentHash = ContentHashUtil.cardHash(accountSlot.id, front, back)
                    if (sourceCardId in seenSourceIds || contentHash in seenHashes) {
                        duplicatesSkipped++
                        continue
                    }
                    seenSourceIds.add(sourceCardId)
                    seenHashes.add(contentHash)

                    if (!deckMap.containsKey(sourceDeckId)) {
                        deckMap[sourceDeckId] = DeckEntity(
                            deckId = "${accountSlot.id}::$sourceDeckId",
                            accountId = accountSlot.id,
                            sourceDeckId = sourceDeckId,
                            name = "Imported Deck $sourceDeckId",
                            description = "",
                            sourceType = ProfileSourceType.APKG.name,
                            isSourceAvailable = true,
                            createdAt = now,
                            updatedAt = now
                        )
                    }

                    val dueMillis = computeApkgDueMillis(
                        queue = queue,
                        type = cardType,
                        dueRaw = dueRaw,
                        collectionCreatedSec = collectionCreatedSec,
                        nowMillis = now
                    )
                    val isSuspendedOrBuried = queue < 0
                    val isDueNow = !isSuspendedOrBuried && dueMillis <= now

                    cards.add(
                        FlashcardEntity(
                            cardId = "${accountSlot.id}::$sourceCardId",
                            accountId = accountSlot.id,
                            deckId = "${accountSlot.id}::$sourceDeckId",
                            sourceCardId = sourceCardId,
                            sourceNoteId = sourceNoteId,
                            sourceCardOrd = cardOrd,
                            sourceType = ProfileSourceType.APKG.name,
                            contentHash = contentHash,
                            frontContent = front,
                            backContent = back,
                            tags = tags,
                            dueTimestamp = dueMillis,
                            originalAnkiDueRaw = dueRaw,
                            originalAnkiIntervalDays = ivlDays,
                            originalAnkiEaseFactor = factor,
                            originalAnkiReps = reps,
                            originalAnkiLapses = lapses,
                            originalAnkiQueue = queue,
                            isDueNow = isDueNow,
                            reviewSyncState = "SYNCED",
                            isSourceDeleted = false,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                }
            }

            Result.success(
                ParsedCollection(
                    sourceType = ProfileSourceType.APKG,
                    decks = deckMap.values.toList(),
                    cards = cards,
                    duplicatesSkipped = duplicatesSkipped
                )
            )
        }
    }

    internal fun importCsvStream(
        accountSlot: AccountSlot,
        inputStream: InputStream,
        defaultDeckTitle: String,
        existingContentHashes: Set<String>,
        existingSourceCardIds: Set<String>
    ): Result<ParsedCollection> {
        val now = System.currentTimeMillis()
        val rawText = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).readText()
        if (rawText.isBlank()) {
            return Result.failure(IllegalArgumentException("The selected CSV file is empty."))
        }

        val delimiter = detectDelimiter(rawText)
        val rows = parseCsvRows(rawText, delimiter)
        if (rows.isEmpty()) {
            return Result.failure(IllegalArgumentException("No valid flashcard rows found in CSV."))
        }

        val startIndex = if (isHeaderRow(rows.first())) 1 else 0
        val seenHashes = existingContentHashes.toMutableSet()
        val seenSourceIds = existingSourceCardIds.toMutableSet()
        var duplicatesSkipped = 0

        val deckMap = mutableMapOf<String, DeckEntity>()
        val cards = mutableListOf<FlashcardEntity>()
        val fallbackDeckName = defaultDeckTitle.substringBeforeLast('.').ifBlank { "CSV Deck" }

        for (i in startIndex until rows.size) {
            val row = rows[i]
            val front = row.getOrNull(0)?.trim().orEmpty()
            val back = row.getOrNull(1)?.trim().orEmpty()
            if (front.isBlank() || back.isBlank()) continue

            val deckName = row.getOrNull(2)?.trim().takeUnless { it.isNullOrBlank() } ?: fallbackDeckName
            val tags = row.getOrNull(3)?.trim().orEmpty()

            val sourceDeckId = "csv_${ContentHashUtil.sha256(deckName).take(12)}"
            val sourceCardId = "csv_${ContentHashUtil.sha256("$deckName::$front::$back").take(16)}"
            val contentHash = ContentHashUtil.cardHash(accountSlot.id, front, back)

            if (sourceCardId in seenSourceIds || contentHash in seenHashes) {
                duplicatesSkipped++
                continue
            }
            seenSourceIds.add(sourceCardId)
            seenHashes.add(contentHash)

            if (!deckMap.containsKey(sourceDeckId)) {
                deckMap[sourceDeckId] = DeckEntity(
                    deckId = "${accountSlot.id}::$sourceDeckId",
                    accountId = accountSlot.id,
                    sourceDeckId = sourceDeckId,
                    name = deckName,
                    description = "Imported from CSV",
                    sourceType = ProfileSourceType.CSV.name,
                    isSourceAvailable = true,
                    createdAt = now,
                    updatedAt = now
                )
            }

            cards.add(
                FlashcardEntity(
                    cardId = "${accountSlot.id}::$sourceCardId",
                    accountId = accountSlot.id,
                    deckId = "${accountSlot.id}::$sourceDeckId",
                    sourceCardId = sourceCardId,
                    sourceNoteId = sourceCardId,
                    sourceCardOrd = 0,
                    sourceType = ProfileSourceType.CSV.name,
                    contentHash = contentHash,
                    frontContent = front,
                    backContent = back,
                    tags = tags,
                    dueTimestamp = now + (i * 1000L),
                    originalAnkiDueRaw = 0L,
                    originalAnkiIntervalDays = 0,
                    originalAnkiEaseFactor = 2500,
                    originalAnkiReps = 0,
                    originalAnkiLapses = 0,
                    originalAnkiQueue = 0,
                    isDueNow = true,
                    reviewSyncState = "LOCAL_ONLY",
                    isSourceDeleted = false,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }

        return Result.success(
            ParsedCollection(
                sourceType = ProfileSourceType.CSV,
                decks = deckMap.values.toList(),
                cards = cards,
                duplicatesSkipped = duplicatesSkipped
            )
        )
    }

    private fun computeApkgDueMillis(
        queue: Int,
        type: Int,
        dueRaw: Long,
        collectionCreatedSec: Long,
        nowMillis: Long
    ): Long {
        return when {
            queue == 0 || type == 0 -> nowMillis
            queue == 1 || queue == 3 -> dueRaw * 1000L
            queue == 2 -> (collectionCreatedSec + dueRaw * 86400L) * 1000L
            else -> nowMillis + 365L * 86400L * 1000L
        }
    }

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val tabCount = firstLine.count { it == '\t' }
        val semiCount = firstLine.count { it == ';' }
        val commaCount = firstLine.count { it == ',' }
        return when {
            tabCount >= commaCount && tabCount >= semiCount && tabCount > 0 -> '\t'
            semiCount > commaCount -> ';'
            else -> ','
        }
    }

    private fun isHeaderRow(row: List<String>): Boolean {
        val c0 = row.getOrNull(0)?.trim()?.lowercase().orEmpty()
        val c1 = row.getOrNull(1)?.trim()?.lowercase().orEmpty()
        return (c0 == "front" || c0 == "question" || c0 == "term") &&
            (c1 == "back" || c1 == "answer" || c1 == "definition")
    }

    private fun parseCsvRows(input: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < input.length) {
            val ch = input[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < input.length && input[i + 1] == '"') {
                        currentField.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    currentRow.add(currentField.toString())
                    currentField.clear()
                }
                (ch == '\n' || ch == '\r') && !inQuotes -> {
                    if (ch == '\r' && i + 1 < input.length && input[i + 1] == '\n') i++
                    currentRow.add(currentField.toString())
                    currentField.clear()
                    if (currentRow.any { it.isNotBlank() }) {
                        rows.add(currentRow.toList())
                    }
                    currentRow.clear()
                }
                else -> currentField.append(ch)
            }
            i++
        }

        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            if (currentRow.any { it.isNotBlank() }) {
                rows.add(currentRow.toList())
            }
        }
        return rows
    }
}
