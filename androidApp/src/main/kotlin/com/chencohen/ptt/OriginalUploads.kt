package com.chencohen.ptt

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Originals of mine that wait for Wi-Fi and a charger (2026-12-06, hen: "upload to server only when connected to
 * charger and on wifi ... the upload can be stopped and resume"): WorkManager runs [OriginalUploadWorker] once both are
 * there, with the app closed too, and again while some still wait. A run that loses Wi-Fi or the charger pauses; the
 * next goes on from what the server has (MediaSharing.startUpload).
 */
object OriginalUploads {
    private const val WORK = "original-uploads"

    fun schedule(app: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresCharging(true)
            .build()
        val request = OneTimeWorkRequestBuilder<OriginalUploadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
    }
}

/** One background run for the originals that waited (OriginalUploads.schedule). */
class OriginalUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        uploadOriginalsFromWorker(applicationContext)
        if (originalsWaiting(applicationContext) && runAttemptCount < MAX_TRIES) Result.retry() else Result.success()
    } catch (e: Exception) {
        Log.w("OriginalUploads", "background run", e)
        if (runAttemptCount < MAX_TRIES) Result.retry() else Result.failure()
    }

    companion object {
        private const val MAX_TRIES = 30
    }
}
