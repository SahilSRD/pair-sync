package com.pairsync.app.service

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.util.Log
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.AppUsageEntry
import com.pairsync.app.data.model.toAppUsageEntries
import com.pairsync.app.data.model.toJsonArray
import com.pairsync.app.data.remote.DeviceStatusRow
import com.pairsync.app.data.remote.SupabaseRestApi
import com.pairsync.app.util.Constants
import com.pairsync.app.util.ContactResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Calendar

/**
 * Collects daily foreground app usage plus the current battery state and publishes it into the
 * `device_status` table via [SupabaseRestApi].
 */
object UsageStatsCollector {

    private const val TAG = "UsageStatsCollector"

    /**
     * Collects the data and upserts the device status row. Returns true when it succeeded.
     *
     * Uses [SupabaseRestApi.fetchDeviceStatusStrict] so a transient network failure aborts the
     * upsert instead of overwriting `current_wallpaper_url` or `app_usage_json` with null/empty.
     */
    suspend fun collectAndUpload(
        context: Context,
        api: SupabaseRestApi,
        preferences: AppPreferences
    ): Boolean = withContext(Dispatchers.IO) {
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return@withContext false

        val existing = try {
            api.fetchDeviceStatusStrict(preferences.userId)
        } catch (error: Exception) {
            Log.w(TAG, "Skipping device_status upsert because fetch failed", error)
            return@withContext false
        }

        val usage = if (preferences.isAppUsageSharingEnabled()) {
            collectTopApps(context)
        } else {
            existing?.app_usage_json?.toAppUsageEntries().orEmpty()
        }
        val battery = readBattery(context)

        val status = DeviceStatusRow(
            user_id = preferences.userId,
            pair_code = pairCode,
            display_name = preferences.displayName.ifBlank { existing?.display_name.orEmpty() },
            current_wallpaper_url = existing?.current_wallpaper_url,
            battery_level = battery.level,
            is_charging = battery.charging,
            app_usage_json = usage.toJsonArray(),
            last_seen = Instant.now().toString()
        )
        runCatching {
            api.upsertDeviceStatus(status)
            true
        }.onFailure { error ->
            Log.w(TAG, "device_status upsert failed", error)
        }.getOrDefault(false)
    }

    /** Queries usage events since local midnight and returns the top foreground apps. */
    fun collectTopApps(context: Context): List<AppUsageEntry> {
        val usageManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyList()

        val midnight = todayMidnightMillis()
        val now = System.currentTimeMillis()
        val events = usageManager.queryEvents(midnight, now) ?: return emptyList()

        val homePkg = resolveHomePackage(context)
        val startTimes = mutableMapOf<String, Long>()
        val totals = mutableMapOf<String, Long>()

        while (events.hasNextEvent()) {
            val event = UsageEvents.Event()
            events.getNextEvent(event)

            val pkg = event.packageName
            if (pkg.isNullOrBlank()) continue
            if (isExcludedPackage(context.packageName, homePkg, pkg)) continue

            val type = event.eventType
            val time = event.timeStamp

            when {
                isForegroundStart(type) -> {
                    startTimes[pkg] = time
                }
                isForegroundEnd(type) -> {
                    startTimes[pkg]?.let { start ->
                        val duration = time - start
                        if (duration > 0) {
                            totals[pkg] = (totals[pkg] ?: 0L) + duration
                        }
                    }
                    startTimes.remove(pkg)
                }
            }
        }

        startTimes.forEach { (pkg, start) ->
            if (now > start) {
                val duration = now - start
                if (duration > 0) {
                    totals[pkg] = (totals[pkg] ?: 0L) + duration
                }
            }
        }

        return totals
            .mapNotNull { (packageName, totalMs) ->
                val minutes = ((totalMs + 30_000L) / 60_000L).toInt()
                if (minutes <= 0) {
                    null
                } else {
                    AppUsageEntry(
                        appName = ContactResolver.resolveAppName(context, packageName),
                        packageName = packageName,
                        minutes = minutes
                    )
                }
            }
            .sortedByDescending { it.minutes }
            .take(Constants.TOP_APPS_COUNT)
    }

    private fun resolveHomePackage(context: Context): String? {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return runCatching {
            context.packageManager.resolveActivity(homeIntent, 0)?.activityInfo?.packageName
        }.getOrNull()
    }

    private fun todayMidnightMillis(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Suppress("DEPRECATION")
    private fun isForegroundStart(eventType: Int): Boolean =
        eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
            eventType == UsageEvents.Event.MOVE_TO_FOREGROUND

    @Suppress("DEPRECATION")
    private fun isForegroundEnd(eventType: Int): Boolean =
        eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
            eventType == UsageEvents.Event.ACTIVITY_STOPPED ||
            eventType == UsageEvents.Event.MOVE_TO_BACKGROUND

    private fun isExcludedPackage(selfPkg: String, homePkg: String?, packageName: String): Boolean =
        packageName == selfPkg ||
            packageName == "android" ||
            packageName == "com.android.systemui" ||
            packageName == "com.coloros.safecenter" ||
            (homePkg != null && packageName == homePkg)

    /** Reads the current battery level and charging state. */
    fun readBattery(context: Context): BatteryState {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0
        val charging = manager?.isCharging ?: false
        return BatteryState(level.coerceIn(0, 100), charging)
    }

    data class BatteryState(val level: Int, val charging: Boolean)
}
