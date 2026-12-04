package com.pairsync.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.data.remote.ActivityInsertRow
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.util.ContactResolver
import com.pairsync.app.util.SystemPackages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Captures notifications from other apps and publishes them into the shared activity feed.
 *
 * Pairing data is read straight from [AppPreferences] instead of relying on ViewModel state so
 * the service keeps working when the UI process is not alive.
 */
open class PairNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()

        val resolvedTitle = bigTitle.ifBlank { title }
        val resolvedText = bigText.ifBlank { text }
        if (resolvedTitle.isBlank() && resolvedText.isBlank()) return

        val preferences = AppPreferences(this)
        if (!preferences.isSharingEnabled(ActivityType.NOTIFICATION)) return
        val pairCode = preferences.pairCode ?: return
        if (pairCode.isBlank()) return

        val api = SupabaseProvider.restOrNull() ?: return
        val myUserId = preferences.userId
        val appName = ContactResolver.resolveAppName(this, packageName)
        val headline = if (resolvedTitle.isBlank()) appName else "$appName · $resolvedTitle"
        val body = resolvedText

        scope.launch {
            runCatching {
                api.insertActivity(
                    ActivityInsertRow(
                        id = null,
                        user_id = myUserId,
                        pair_code = pairCode,
                        type = ActivityType.NOTIFICATION.wire,
                        title = headline.trim(),
                        body = body.trim(),
                        timestamp = Instant.now().toString()
                    )
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
