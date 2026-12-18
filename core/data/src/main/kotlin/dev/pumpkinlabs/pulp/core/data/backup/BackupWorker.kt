package dev.pumpkinlabs.pulp.core.data.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.pumpkinlabs.pulp.core.data.PulpGraph
import java.util.concurrent.TimeUnit

class BackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            PulpGraph.get(applicationContext).backup.runScheduledBackup()
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

/** Schedules local-only periodic recovery snapshots (and external copies when configured). */
object BackupScheduler {
    const val WORK_NAME = "pulp_scheduled_local_backup"

    fun apply(context: Context, frequency: String) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (frequency != "daily" && frequency != "weekly") {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val days = if (frequency == "weekly") 7L else 1L
        val constraints = Constraints.Builder()
            .setRequiresStorageNotLow(true)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<BackupWorker>(days, TimeUnit.DAYS)
            .setConstraints(constraints)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .addTag("pulp-local-backup")
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
