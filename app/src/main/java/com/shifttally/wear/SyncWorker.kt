package com.shifttally.wear

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shifttally.wear.data.Store
import com.shifttally.wear.net.DriveSync
import java.util.concurrent.TimeUnit

/**
 * Checks twice a day (when the watch has internet) and uploads any finished week
 * that isn't on Drive yet. Unsynced weeks wait on the watch until it can upload.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Store.init(applicationContext)
        if (Store.state.value.auth == null) return Result.success()
        val outcome = DriveSync.sync(includeCurrentWeek = false)
        return if (outcome.error == null) Result.success() else Result.retry()
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("drive-sync", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
