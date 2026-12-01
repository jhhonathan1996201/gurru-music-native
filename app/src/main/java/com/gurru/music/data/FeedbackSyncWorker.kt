package com.gurru.music.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/* Worker de sincronización automática: reintenta enviar los reportes de
   Feedback pendientes en cuanto el dispositivo recupera conexión a internet. */
class FeedbackSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        FeedbackRepository.init(applicationContext)
        val pending = FeedbackRepository.pendingEntries()
        if (pending.isEmpty()) return Result.success()

        var allDelivered = true
        for (entry in pending) {
            val outcome = FeedbackRepository.sendToDeveloper(entry)
            if (outcome !is FeedbackSendResult.Sent) {
                allDelivered = false
            }
        }
        return if (allDelivered) Result.success() else Result.retry()
    }
}

object FeedbackSyncScheduler {

    private const val WORK_NAME = "gurru_feedback_sync"

    fun enqueue(context: Context) {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<FeedbackSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        } catch (_: Exception) {
        }
    }

    fun enqueueIfPending(context: Context) {
        if (FeedbackRepository.pendingEntries().isNotEmpty()) {
            enqueue(context)
        }
    }
}
