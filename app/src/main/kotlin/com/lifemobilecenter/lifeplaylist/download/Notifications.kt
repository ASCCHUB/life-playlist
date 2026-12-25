package com.lifemobilecenter.lifeplaylist.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.lifemobilecenter.lifeplaylist.MainActivity
import com.lifemobilecenter.lifeplaylist.R
import com.lifemobilecenter.lifeplaylist.core.Formats
import com.lifemobilecenter.lifeplaylist.data.DownloadEntity
import com.lifemobilecenter.lifeplaylist.data.DownloadStatus

class Notifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Download progress", NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun showProgress(active: List<DownloadEntity>) {
        if (active.any { it.status == DownloadStatus.RUNNING }) manager.notify(PROGRESS_ID, progress(active))
    }

    fun progress(active: List<DownloadEntity>): Notification {
        val running = active.filter { it.status == DownloadStatus.RUNNING }
        val waiting = active.count { it.status == DownloadStatus.QUEUED }
        val known = running.filter { (it.totalBytes ?: 0) > 0 }
        val total = known.sumOf { it.totalBytes ?: 0 }
        val percent = if (total > 0) (known.sumOf { it.downloadedBytes } * 100 / total).toInt().coerceIn(0, 100) else 0
        val pause = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, DownloadActionReceiver::class.java).setAction(DownloadActionReceiver.ACTION_PAUSE_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(RED)
            .setContentTitle(
                when (running.size) {
                    0 -> "Preparing downloads"
                    1 -> running.first().title
                    else -> "Downloading ${running.size} files"
                }
            )
            .setContentText(
                listOfNotNull(
                    running.sumOf { it.bytesPerSec }.takeIf { it > 0 }?.let { "${Formats.bytes(it)}/s" },
                    waiting.takeIf { it > 0 }?.let { "$it waiting" },
                ).joinToString(" · ")
            )
            .setProgress(100, percent, total == 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open(MainActivity.TAB_DOWNLOADS))
            .addAction(0, "Pause all", pause)
            .build()
    }

    fun showDone(d: DownloadEntity) {
        manager.notify(
            "done", d.id.toInt(),
            NotificationCompat.Builder(context, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(RED)
                .setContentTitle("Download finished")
                .setContentText(d.title)
                .setAutoCancel(true)
                .setGroup("done")
                .setContentIntent(open(MainActivity.TAB_LIBRARY))
                .build(),
        )
    }

    private fun open(tab: String): PendingIntent = PendingIntent.getActivity(
        context, tab.hashCode(),
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, tab)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val PROGRESS_ID = 100
        private const val CHANNEL_PROGRESS = "progress"
        private const val CHANNEL_DONE = "done"
        private const val RED = 0xFFE11D2E.toInt()
    }
}
