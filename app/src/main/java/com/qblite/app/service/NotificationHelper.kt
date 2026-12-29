package com.qblite.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.qblite.app.R
import com.qblite.app.model.Constants
import com.qblite.app.model.FormatUtils
import com.qblite.app.model.SessionStats
import com.qblite.app.ui.detail.TorrentDetailActivity
import com.qblite.app.ui.main.MainActivity

class NotificationHelper(private val context: Context) {
    private val manager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private data class ServiceNotifState(
        val title: String,
        val subtitle: String,
        val showPause: Boolean
    )

    @Volatile
    private var lastServiceNotifState: ServiceNotifState? = null

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                Constants.NOTIFICATION_CHANNEL_SERVICE,
                "Active Torrents",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ongoing torrent transfer speed and controls"
                setShowBadge(false)
            }
            val completeChannel = NotificationChannel(
                Constants.NOTIFICATION_CHANNEL_COMPLETE,
                "Completed Downloads",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifications when a torrent finishes downloading"
            }
            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(completeChannel)
        }
    }

    fun buildServiceNotification(stats: SessionStats): Notification {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pausePending = serviceActionPendingIntent(Constants.ACTION_PAUSE_ALL, 1)
        val resumePending = serviceActionPendingIntent(Constants.ACTION_RESUME_ALL, 2)
        val exitPending = serviceActionPendingIntent(Constants.ACTION_EXIT_APP, 3)

        val title = when {
            stats.wifiOnlyPaused -> "Paused — waiting for Wi-Fi"
            stats.activeTorrents > 0 -> {
                "↓ ${FormatUtils.formatSpeed(stats.downloadSpeedBps)}  •  ↑ ${FormatUtils.formatSpeed(stats.uploadSpeedBps)}"
            }
            stats.totalTorrents > 0 -> "Idle (${stats.totalTorrents} torrents)"
            else -> context.getString(R.string.app_name)
        }

        val subtitle = buildString {
            append("${stats.downloadingTorrents} DL · ${stats.seedingTorrents} Seed · ${stats.totalTorrents} Total")
            if (stats.batterySaverActive) append(" · Saver")
            if (stats.dhtNodes > 0L) append(" · DHT ${stats.dhtNodes}")
        }

        val builder = NotificationCompat.Builder(context, Constants.NOTIFICATION_CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_torrent)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        val showPause = stats.activeTorrents > 0 && !stats.wifiOnlyPaused
        lastServiceNotifState = ServiceNotifState(title, subtitle, showPause)

        if (showPause) {
            builder.addAction(R.drawable.ic_pause, "Pause All", pausePending)
        } else {
            builder.addAction(R.drawable.ic_play, "Resume All", resumePending)
        }
        builder.addAction(R.drawable.ic_close, "Exit", exitPending)

        return builder.build()
    }

    fun updateServiceNotification(stats: SessionStats) {
        val nextTitle = when {
            stats.wifiOnlyPaused -> "Paused — waiting for Wi-Fi"
            stats.activeTorrents > 0 -> {
                "↓ ${FormatUtils.formatSpeed(stats.downloadSpeedBps)}  •  ↑ ${FormatUtils.formatSpeed(stats.uploadSpeedBps)}"
            }
            stats.totalTorrents > 0 -> "Idle (${stats.totalTorrents} torrents)"
            else -> context.getString(R.string.app_name)
        }
        val nextSubtitle = buildString {
            append("${stats.downloadingTorrents} DL · ${stats.seedingTorrents} Seed · ${stats.totalTorrents} Total")
            if (stats.batterySaverActive) append(" · Saver")
            if (stats.dhtNodes > 0L) append(" · DHT ${stats.dhtNodes}")
        }
        val showPause = stats.activeTorrents > 0 && !stats.wifiOnlyPaused
        val nextState = ServiceNotifState(nextTitle, nextSubtitle, showPause)
        if (nextState == lastServiceNotifState) return

        runCatching {
            manager.notify(Constants.NOTIFICATION_ID_SERVICE, buildServiceNotification(stats))
        }
    }

    fun notifyTorrentCompleted(infoHash: String, name: String) {
        val intent = Intent(context, TorrentDetailActivity::class.java).apply {
            putExtra(Constants.EXTRA_INFO_HASH, infoHash)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            infoHash.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, Constants.NOTIFICATION_CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_stat_torrent)
            .setContentTitle("Download completed")
            .setContentText(name)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val id = Constants.NOTIFICATION_ID_COMPLETE_BASE + (infoHash.hashCode() and 0x7FFF)
        runCatching { manager.notify(id, notification) }
    }

    private fun serviceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, TorrentService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
