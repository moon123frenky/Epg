package com.example.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.EpgCloudApplication
import java.util.Calendar
import java.util.concurrent.TimeUnit

class DailyEpgWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? EpgCloudApplication ?: return Result.failure()
        val repository = app.container.repository
        return try {
            val syncResult = repository.syncAllEnabledSources(pushToCloudIfConfigured = true)
            if (syncResult.succeededCount > 0) Result.success() else Result.retry()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class EpgSyncScheduler(private val context: Context) {

    fun updateSchedule(
        enabled: Boolean,
        targetHourLocal: Int,
        wifiOnly: Boolean,
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!enabled) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val initialDelayMillis = computeInitialDelayMillis(targetHourLocal.coerceIn(0, 23))

        val request = PeriodicWorkRequestBuilder<DailyEpgWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInitialDelay(initialDelayMillis, TimeUnit.MILLISECONDS)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    private fun computeInitialDelayMillis(targetHour: Int): Long {
        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, targetHour)
            set(Calendar.MINUTE, 5)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!next.after(now)) {
            next.add(Calendar.DAY_OF_YEAR, 1)
        }
        return (next.timeInMillis - now.timeInMillis).coerceAtLeast(TimeUnit.MINUTES.toMillis(5))
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "daily_exyu_epg_sync"
    }
}
