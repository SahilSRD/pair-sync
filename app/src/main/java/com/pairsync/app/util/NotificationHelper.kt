package com.pairsync.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import com.pairsync.app.R

/** Creates and owns the PairSync notification channels. */
object NotificationHelper {

    /**
     * Creates the channels: a low-importance status channel, a completely silent channel used
     * when the user disables PairSync notifications, and a default-importance chat channel.
     */
    fun ensureChannels(context: Context) {
        val manager = context.getSystemService<NotificationManager>() ?: return

        val visible = NotificationChannel(
            Constants.CHANNEL_STATUS_VISIBLE,
            context.getString(R.string.foreground_channel_visible),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows that PairSync is actively syncing in the background"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val silent = NotificationChannel(
            Constants.CHANNEL_STATUS_SILENT,
            context.getString(R.string.foreground_channel_silent),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Silent status notification used when PairSync notifications are disabled"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val messages = NotificationChannel(
            Constants.CHANNEL_MESSAGES,
            "PairSync messages",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies you when your partner sends a new chat message"
            setShowBadge(true)
        }

        manager.createNotificationChannel(visible)
        manager.createNotificationChannel(silent)
        manager.createNotificationChannel(messages)
    }

    /** Returns the channel id that should be used for the foreground notification. */
    fun channelId(muted: Boolean): String =
        if (muted) Constants.CHANNEL_STATUS_SILENT else Constants.CHANNEL_STATUS_VISIBLE

    /**
     * Posts a local notification for a new partner chat message. Returns silently when the user
     * has disabled notifications for the app.
     */
    fun showChatMessage(context: Context, title: String, body: String) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        ensureChannels(context)

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notification = NotificationCompat.Builder(context, Constants.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_pairsync)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify(Constants.CHAT_NOTIFICATION_ID, notification)
        }
    }
}
