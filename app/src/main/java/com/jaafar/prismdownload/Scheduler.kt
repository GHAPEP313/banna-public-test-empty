package com.jaafar.prismdownload

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OutOfQuotaPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

object Scheduler {
    fun schedule(context: Context, downloadId: String, atMillis: Long) {
        val delay = (atMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ScheduledDownloadWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ScheduledDownloadWorker.KEY_ID to downloadId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag("scheduled-download")
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("download-$downloadId", ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context, downloadId: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork("download-$downloadId")
    }
}

/**
 * Starts a download only at the time the user explicitly scheduled it.
 * There is deliberately no boot receiver that resumes queued/paused
 * downloads: after a reboot, WorkManager re-runs only work the user
 * scheduled, and only while the item is still SCHEDULED (pausing,
 * cancelling, removing or manually starting it cancels the work).
 * A schedule missed by more than a day (device off) does not start
 * unattended; the item is parked as PAUSED for the user to resume.
 */
class ScheduledDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {
    override fun doWork(): Result {
        Engine.init(applicationContext)
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        val item = Engine.find(id) ?: return Result.failure()
        if (item.status != DownloadStatus.SCHEDULED) return Result.success()
        val scheduledAt = item.scheduledAt
        if (scheduledAt > 0L &&
            System.currentTimeMillis() - scheduledAt > MAX_LATE_MS
        ) {
            Engine.parkMissedSchedule(id)
            return Result.success()
        }
        Engine.start(id)
        return Result.success()
    }

    companion object {
        const val KEY_ID = "download_id"
        const val MAX_LATE_MS = 24L * 60L * 60L * 1000L
    }
}
