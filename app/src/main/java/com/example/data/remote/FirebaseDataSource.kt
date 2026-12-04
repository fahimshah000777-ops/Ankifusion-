package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Keep
@IgnoreExtraProperties
data class RemoteProfileDoc(
    @DocumentId val docId: String = "",
    val accountId: String = "",
    val displayName: String = "",
    val sourceType: String = "UNCONFIGURED",
    val ankiDroidProfileTag: String = "",
    val connected: Boolean = false,
    val collectionUploadConsent: Boolean = false,
    val totalCardsImported: Long = 0L,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteDeckDoc(
    @DocumentId val docId: String = "",
    val deckId: String = "",
    val accountId: String = "",
    val sourceDeckId: String = "",
    val name: String = "",
    val description: String = "",
    val sourceType: String = "CSV",
    val sourceAvailable: Boolean = true,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteFlashcardDoc(
    @DocumentId val docId: String = "",
    val cardId: String = "",
    val accountId: String = "",
    val deckId: String = "",
    val sourceCardId: String = "",
    val sourceNoteId: String = "",
    val sourceCardOrd: Long = 0L,
    val sourceType: String = "CSV",
    val contentHash: String = "",
    val frontContent: String = "",
    val backContent: String = "",
    val tags: String = "",
    val dueTimestamp: Long = 0L,
    val originalAnkiDueRaw: Long = 0L,
    val originalAnkiIntervalDays: Long = 0L,
    val originalAnkiEaseFactor: Long = 2500L,
    val originalAnkiReps: Long = 0L,
    val originalAnkiLapses: Long = 0L,
    val originalAnkiQueue: Long = 0L,
    val dueNow: Boolean = true,
    val reviewSyncState: String = "LOCAL_ONLY",
    val sourceDeleted: Boolean = false,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteReviewDoc(
    @DocumentId val docId: String = "",
    val reviewId: String = "",
    val cardId: String = "",
    val accountId: String = "",
    val deckId: String = "",
    val sourceCardId: String = "",
    val sourceNoteId: String = "",
    val rating: Long = 3L,
    val timeTakenMs: Long = 0L,
    val reviewedAt: Long = 0L,
    val dayKey: String = "",
    val syncedToAnkiDroid: Boolean = false,
    val preservedOriginalIntervalDays: Long = 0L,
    val preservedOriginalEaseFactor: Long = 2500L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemoteQuickNoteDoc(
    @DocumentId val docId: String = "",
    val noteId: String = "",
    val cardId: String = "",
    val accountId: String = "",
    val sourceNoteId: String = "",
    val content: String = "",
    val ankiSyncStatus: String = "LOCAL_ONLY",
    val deleted: Boolean = false,
    val clientCreatedAt: Long = 0L,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RemotePreferencesDoc(
    @DocumentId val docId: String = "",
    val activeAccountFilter: String = "ALL",
    val autoSyncEnabled: Boolean = true,
    val wifiOnlySync: Boolean = false,
    val showDueBadgesInWidget: Boolean = true,
    val syncFullCollectionAllowed: Boolean = false,
    val themeMode: String = "SYSTEM",
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Singleton
class FirebaseDataSource @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    companion object {
        fun toSafeDocId(rawId: String): String {
            val cleaned = rawId
                .replace("::", "__")
                .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                .take(120)
            return cleaned.ifBlank { "doc_default" }
        }
    }

    private fun requireUid(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before syncing.")
        check(uid == expectedUserId) { "Signed-in user mismatch" }
        return uid
    }

    suspend fun upsertProfile(userId: String, payload: Map<String, Any>): Result<Unit> {
        val accountId = payload["accountId"] as? String ?: return Result.failure(IllegalArgumentException("Missing accountId"))
        val safeId = toSafeDocId(accountId)
        val path = "users/$userId/profiles/$safeId"
        return createOrUpdateDoc(userId, path, payload)
    }

    suspend fun fetchProfiles(userId: String): Result<List<RemoteProfileDoc>> = safeListQuery(
        userId = userId,
        path = "users/$userId/profiles"
    ) {
        firestore.collection("users").document(userId).collection("profiles")
            .get().await()
            .toObjects(RemoteProfileDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    }

    suspend fun upsertDeck(userId: String, deckId: String, payload: Map<String, Any>): Result<Unit> {
        val safeId = toSafeDocId(deckId)
        return createOrUpdateDoc(userId, "users/$userId/decks/$safeId", payload)
    }

    suspend fun fetchDecks(userId: String): Result<List<RemoteDeckDoc>> = safeListQuery(
        userId = userId,
        path = "users/$userId/decks"
    ) {
        firestore.collection("users").document(userId).collection("decks")
            .get().await()
            .toObjects(RemoteDeckDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    }

    suspend fun upsertCard(userId: String, cardId: String, payload: Map<String, Any>): Result<Unit> {
        val safeId = toSafeDocId(cardId)
        return createOrUpdateDoc(userId, "users/$userId/cards/$safeId", payload)
    }

    suspend fun fetchCards(userId: String): Result<List<RemoteFlashcardDoc>> = safeListQuery(
        userId = userId,
        path = "users/$userId/cards"
    ) {
        firestore.collection("users").document(userId).collection("cards")
            .get().await()
            .toObjects(RemoteFlashcardDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    }

    suspend fun upsertReview(userId: String, reviewId: String, payload: Map<String, Any>): Result<Unit> {
        val safeId = toSafeDocId(reviewId)
        return createOrUpdateDoc(userId, "users/$userId/reviews/$safeId", payload)
    }

    suspend fun fetchReviews(userId: String): Result<List<RemoteReviewDoc>> = safeListQuery(
        userId = userId,
        path = "users/$userId/reviews"
    ) {
        firestore.collection("users").document(userId).collection("reviews")
            .get().await()
            .toObjects(RemoteReviewDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    }

    suspend fun upsertQuickNote(userId: String, noteId: String, payload: Map<String, Any>): Result<Unit> {
        val safeId = toSafeDocId(noteId)
        return createOrUpdateDoc(userId, "users/$userId/notes/$safeId", payload)
    }

    suspend fun fetchQuickNotes(userId: String): Result<List<RemoteQuickNoteDoc>> = safeListQuery(
        userId = userId,
        path = "users/$userId/notes"
    ) {
        firestore.collection("users").document(userId).collection("notes")
            .get().await()
            .toObjects(RemoteQuickNoteDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    }

    suspend fun upsertPreferences(userId: String, payload: Map<String, Any>): Result<Unit> {
        return createOrUpdateDoc(userId, "users/$userId/preferences/current", payload)
    }

    suspend fun fetchPreferences(userId: String): Result<RemotePreferencesDoc?> = safeListQuery(
        userId = userId,
        path = "users/$userId/preferences/current"
    ) {
        firestore.collection("users").document(userId).collection("preferences").document("current")
            .get().await()
            .toObject(RemotePreferencesDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    }

    private suspend fun createOrUpdateDoc(
        userId: String,
        path: String,
        fields: Map<String, Any>
    ): Result<Unit> {
        return try {
            requireUid(userId)
            val docRef = firestore.document(path)
            val exists = docRef.get().await().exists()
            if (!exists) {
                val createPayload = fields.toMutableMap().apply {
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(createPayload).await()
            } else {
                val updatePayload = fields.toMutableMap().apply {
                    remove("createdAt")
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val op = OperationType.WRITE
            handleFirestoreError(e, op, path)
            Result.failure(e)
        }
    }

    private suspend fun <T> safeListQuery(
        userId: String,
        path: String,
        block: suspend () -> T
    ): Result<T> {
        return try {
            requireUid(userId)
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }
}
