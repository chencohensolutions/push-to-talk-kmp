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
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Originals of mine that wait for Wi-Fi and a charger (2026-12-06, hen: "upload to server only when connected to
 * charger and on wifi ... the upload can be stopped and resume"): WorkManager runs [OriginalUploadWorker] once both are
 * there, with the app closed too, and again while some still wait. A run that loses Wi-Fi or the charger pauses; the
 * next goes on from what the server has (MediaSharing.startUpload). Where one of the two is enough (2026-12-22, hen: "when
 * charging or on wifi"), two runs wait, one for each: WorkManager has no "or".
 */
object OriginalUploads {
    private const val WORK = "original-uploads"
    private const val WORK_WIFI = "original-uploads-wifi"
    private const val WORK_CHARGER = "original-uploads-charger"

    fun schedule(app: Context, either: Boolean) {
        if (either) {
            enqueue(app, WORK_WIFI, NetworkType.UNMETERED, charging = false, either = true)
            enqueue(app, WORK_CHARGER, NetworkType.CONNECTED, charging = true, either = true)
        } else enqueue(app, WORK, NetworkType.UNMETERED, charging = true, either = false)
    }

    private fun enqueue(app: Context, name: String, network: NetworkType, charging: Boolean, either: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(network)
            .setRequiresCharging(charging)
            .build()
        val request = OneTimeWorkRequestBuilder<OriginalUploadWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(OriginalUploadWorker.EITHER to either))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request)
    }
}

/** One background run for the originals that waited (OriginalUploads.schedule). */
class OriginalUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        uploadOriginalsFromWorker(applicationContext)
        if (originalsWaiting(applicationContext, inputData.getBoolean(EITHER, false)) && runAttemptCount < MAX_TRIES) Result.retry() else Result.success()
    } catch (e: Exception) {
        Log.w("OriginalUploads", "background run", e)
        if (runAttemptCount < MAX_TRIES) Result.retry() else Result.failure()
    }

    companion object {
        const val EITHER = "either"
        private const val MAX_TRIES = 30
    }
}
