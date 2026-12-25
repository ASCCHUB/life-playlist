package com.lifemobilecenter.lifeplaylist.download

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lifemobilecenter.lifeplaylist.LifePlaylistApp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Keeps the download queue running while the app is in the background. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val container = (context.applicationContext as LifePlaylistApp).container

    override suspend fun doWork(): Result {
        // Android can refuse this when the app is in the background. The work still runs, only with less time.
        runCatching { setForeground(getForegroundInfo()) }
        coroutineScope {
            val updates = launch {
                container.database.downloads().observeActive().conflate().collect {
                    container.notifications.showProgress(it)
                    delay(1_000)
                }
            }
            container.engine.runQueue()
            updates.cancel()
        }
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification: Notification = container.notifications.progress(emptyList())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ForegroundInfo(Notifications.PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(Notifications.PROGRESS_ID, notification)
    }

    companion object {
        private const val NAME = "downloads"

        fun schedule(context: Context, wifiOnly: Boolean) {
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** Refreshes or clears saved YouTube information, which may be kept for 30 days at most. */
class RetentionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as LifePlaylistApp).container.playlists.applyYouTubeRetention()
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            // No network condition, because clearing old information must also work offline.
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "youtube-retention", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RetentionWorker>(1, TimeUnit.DAYS).build(),
            )
        }
    }
}

/** Handles the Pause button on the progress notification. */
class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PAUSE_ALL) return
        val container = (context.applicationContext as LifePlaylistApp).container
        val pending = goAsync()
        container.scope.launch {
            try { container.engine.pauseAll() } finally { pending.finish() }
        }
    }

    companion object { const val ACTION_PAUSE_ALL = "com.lifemobilecenter.lifeplaylist.PAUSE_ALL" }
}
