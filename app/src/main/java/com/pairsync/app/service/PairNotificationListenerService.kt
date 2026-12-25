package com.pairsync.app.service

import android.app.Notification
import android.app.Person
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.util.ContactResolver
import com.pairsync.app.util.NotificationDeduper
import com.pairsync.app.util.SystemPackages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Captures notifications from other apps, extracts rich MessagingStyle / InboxStyle text,
 * deduplicates repeated updates, persists them to the durable SQLite queue, and triggers upload.
 */
open class PairNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentNotifications = NotificationDeduper.RecentKeyCache(windowMs = 90_000L)

    override fun onListenerConnected() {
        super.onListenerConnected()
        scope.launch {
            ActivityQueueFlusher.flushActivities(applicationContext)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.w(TAG, "Notification listener disconnected; requesting rebind")
        runCatching {
            requestRebind(ComponentName(this, SyncNotificationListenerService::class.java))
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val status = sbn ?: return
        val notification = status.notification ?: return
        val packageName = status.packageName ?: return

        if (status.isOngoing) return
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (packageName == "android" ||
            packageName == "com.android.systemui" ||
            packageName == "com.pairsync.app" ||
            packageName == this.packageName
        ) {
            return
        }
        if (SystemPackages.shouldIgnore(this, packageName)) return

        val extras = notification.extras ?: return
        val (resolvedTitle, resolvedText) = extractTitleAndBody(notification, extras)
        if (resolvedTitle.isBlank() && resolvedText.isBlank()) return

        val preferences = AppPreferences(this)
        if (!preferences.isSharingEnabled(ActivityType.NOTIFICATION)) return
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return

        val appName = ContactResolver.resolveAppName(this, packageName)
        val headline = if (resolvedTitle.isBlank()) appName else "$appName · $resolvedTitle"
        val body = resolvedText.trim()

        val fingerprint = NotificationDeduper.notificationFingerprint(packageName, headline, body)
        if (!recentNotifications.markIfNew(fingerprint)) return

        val queued = ActivityLogger.log(
            context = this,
            type = ActivityType.NOTIFICATION,
            title = headline.trim(),
            body = body,
            dedupeKey = fingerprint
        )
        if (!queued) {
            recentNotifications.forget(fingerprint)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractTitleAndBody(notification: Notification, extras: Bundle): Pair<String, String> {
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?.toString()?.trim().orEmpty()
        val bigTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
            ?.toString()?.trim().orEmpty()
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.trim().orEmpty()
        val resolvedTitle = convTitle.ifBlank { bigTitle.ifBlank { title } }

        // 1. Prefer MessagingStyle messages (WhatsApp, Telegram, Messages, Signal, etc.)
        val messagesText = extractMessagingStyleText(extras)
        if (messagesText.isNotBlank()) {
            return resolvedTitle to messagesText
        }

        // 2. Standard expanded/collapsed text.
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)
            ?.toString()?.trim().orEmpty()
        if (bigText.isNotBlank() || text.isNotBlank()) {
            return resolvedTitle to bigText.ifBlank { text }
        }

        // 3. InboxStyle lines (multi-message summaries).
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { line -> line.isNotBlank() } }
            .orEmpty()
        if (lines.isNotEmpty()) {
            val summary = lines.takeLast(3).joinToString("\n")
            return resolvedTitle to summary
        }

        // 4. Legacy ticker fallback.
        val ticker = notification.tickerText?.toString()?.trim().orEmpty()
        return resolvedTitle to ticker
    }

    @Suppress("DEPRECATION")
    private fun extractMessagingStyleText(extras: Bundle): String {
        val parcelables = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
        } else {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.mapNotNull { it as? Bundle }
                ?.toTypedArray()
        } ?: return ""

        if (parcelables.isEmpty()) return ""
        val formatted = parcelables.mapNotNull { bundle ->
            val messageText = bundle.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (messageText.isBlank()) return@mapNotNull null

            val sender = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    bundle.getParcelable("sender_person", Person::class.java)
                } else {
                    bundle.getParcelable("sender_person") as? Person
                }
                person?.name?.toString()?.trim()
                    ?: bundle.getCharSequence("sender")?.toString()?.trim()
            } else {
                bundle.getCharSequence("sender")?.toString()?.trim()
            }.orEmpty()

            if (sender.isNotBlank()) "$sender: $messageText" else messageText
        }
        return formatted.takeLast(3).joinToString("\n")
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PairNotifListener"
    }
}
