package com.pairsync.app.service

import android.content.Context
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.ActivityInsert
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.data.remote.PairRepository
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.util.ImageCompressor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Collections

/**
 * Single entry point used by every activity collector (notifications, calls, SMS) to publish an
 * entry into the shared `activity_feed`.
 */
object ActivityLogger {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recentKeys = Collections.synchronizedMap(LinkedHashMap<String, Long>())

    /**
     * Publishes an activity entry.
     *
     * @param dedupeKey optional key used to avoid duplicates (for example when the same SMS is
     * received by both the broadcast receiver and the content observer).
     */
    fun log(
        context: Context,
        type: ActivityType,
        title: String,
        body: String,
        dedupeKey: String? = null
    ) {
        val appContext = context.applicationContext
        val preferences = AppPreferences(appContext)
        if (!preferences.isSharingEnabled(type)) return
        val pairCode = preferences.pairCode ?: return

        if (dedupeKey != null && !rememberKey(dedupeKey)) return

        val repository = SupabaseProvider.clientOrNull()?.let { PairRepository(it) } ?: return

        scope.launch {
            runCatching {
                repository.insertActivity(
                    ActivityInsert(
                        userId = preferences.userId,
                        pairCode = pairCode,
                        type = type.wire,
                        title = title.trim(),
                        body = body.trim(),
                        timestamp = Instant.now().toString()
                    )
                )
            }
        }
    }

    /** Returns false when the key was seen recently (within one minute). */
    private fun rememberKey(key: String): Boolean {
        val now = System.currentTimeMillis()
        synchronized(recentKeys) {
            recentKeys[key]?.let { previous ->
                if (now - previous < 60_000L) return false
            }
            recentKeys[key] = now
            while (recentKeys.size > 200) {
                val oldest = recentKeys.keys.firstOrNull() ?: break
                recentKeys.remove(oldest)
            }
        }
        return true
    }

    /** Helper for building a stable de-duplication key. */
    fun keyOf(vararg parts: String?): String = ImageCompressor.hash(parts.joinToString("|").toByteArray())
}
