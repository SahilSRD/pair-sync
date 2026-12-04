package com.pairsync.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.getSystemService

/** Creates and owns the PairSync notification channels. */
object NotificationHelper {

    /**
     * Creates both channels: a low-importance status channel and a completely silent channel used
     * when the user disables PairSync notifications.
     */
    fun ensureChannels(context: Context) {
        val manager = context.getSystemService<NotificationManager>() ?: return

        val visible = NotificationChannel(
            Constants.CHANNEL_STATUS_VISIBLE,
            context.getString(com.pairsync.app.R.string.foreground_channel_visible),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows that PairSync is actively syncing in the background"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val silent = NotificationChannel(
            Constants.CHANNEL_STATUS_SILENT,
            context.getString(com.pairsync.app.R.string.foreground_channel_silent),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Silent status notification used when PairSync notifications are disabled"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        manager.createNotificationChannel(visible)
        manager.createNotificationChannel(silent)
    }

    /** Returns the channel id that should be used for the foreground notification. */
    fun channelId(muted: Boolean): String =
        if (muted) Constants.CHANNEL_STATUS_SILENT else Constants.CHANNEL_STATUS_VISIBLE
}
