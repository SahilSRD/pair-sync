package com.pairsync.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.util.ContactResolver
import com.pairsync.app.util.SystemPackages

/**
 * Captures notifications from other apps and publishes them into the shared activity feed.
 */
class SyncNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val status = sbn ?: return
        val notification = status.notification ?: return
        val packageName = status.packageName ?: return

        if (SystemPackages.shouldIgnore(this, packageName)) return
        if (status.isOngoing) return
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            // Group summaries duplicate their children, skip them.
            return
        }

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()

        val resolvedTitle = bigTitle.ifBlank { title }
        val resolvedText = bigText.ifBlank { text }
        if (resolvedTitle.isBlank() && resolvedText.isBlank()) return

        val appName = ContactResolver.resolveAppName(this, packageName)
        val summary = listOf(resolvedTitle, resolvedText)
            .filter { it.isNotBlank() }
            .joinToString(" · ")

        ActivityLogger.log(
            context = this,
            type = ActivityType.NOTIFICATION,
            title = appName,
            body = summary,
            dedupeKey = ActivityLogger.keyOf(packageName, resolvedTitle, resolvedText)
        )
    }
}
