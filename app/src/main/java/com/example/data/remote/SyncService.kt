package com.example.data.remote

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.domain.repository.SyncRepository
import com.example.widget.AnkiGlanceWidget
import com.google.firebase.auth.FirebaseAuth
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val syncRepository: SyncRepository,
    private val firebaseAuth: FirebaseAuth
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val uid = firebaseAuth.currentUser?.uid
        val result = if (!uid.isNullOrBlank()) {
            syncRepository.triggerFullSync(uid)
        } else {
            syncRepository.processPendingQueue(null)
        }

        // Refresh home screen widget after background sync
        runCatching { AnkiGlanceWidget.refreshAll(applicationContext) }

        return if (result.isSuccess) {
            Result.success()
        } else {
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }
}
