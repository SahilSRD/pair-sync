package com.pairsync.app.service

import android.content.Context
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.local.OfflineActivityQueue
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.util.NotificationDeduper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Single entry point used by activity collectors to durably enqueue entries into
 * [OfflineActivityQueue] and kick an immediate flush to Supabase.
 */
object ActivityLogger {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentSmsCache = NotificationDeduper.RecentKeyCache(windowMs = 2L * 60L * 1000L)

    /**
     * Durably queues an activity entry and triggers an async flush.
     *
     * @return `true` when the entry was safely persisted into SQLite (or already queued with
     * the same [dedupeKey]).
     */
    fun log(
        context: Context,
        type: ActivityType,
        title: String,
        body: String,
        dedupeKey: String? = null,
        flushImmediately: Boolean = true
    ): Boolean {
        val appContext = context.applicationContext
        val preferences = AppPreferences(appContext)
        if (!preferences.isSharingEnabled(type)) return false
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return false

        val queued = OfflineActivityQueue.get(appContext).enqueueActivity(
            userId = preferences.userId,
            pairCode = pairCode,
            type = type.wire,
            title = title,
            body = body,
            dedupeKey = dedupeKey
        )
        if (queued && flushImmediately) {
            scope.launch {
                ActivityQueueFlusher.flushActivities(appContext)
            }
        }
        return queued
    }

    /** Records an SMS fingerprint only after it has been durably queued by the live receiver. */
    fun markSmsSeen(address: String?, body: String?) {
        recentSmsCache.markIfNew(NotificationDeduper.smsFingerprint(address, body))
    }

    /** True when the live receiver already durably queued this SMS within the last 2 minutes. */
    fun wasSmsSeenRecently(address: String?, body: String?): Boolean =
        recentSmsCache.wasSeenRecently(NotificationDeduper.smsFingerprint(address, body))

    /** Clears in-memory SMS dedupe cache (used on unpair/reset). */
    fun clearCaches() {
        recentSmsCache.clear()
    }
}
