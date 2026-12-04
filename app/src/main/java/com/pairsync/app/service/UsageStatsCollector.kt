package com.pairsync.app.service

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.AppUsageEntry
import com.pairsync.app.data.remote.DeviceStatusRow
import com.pairsync.app.data.remote.SupabaseRestApi
import com.pairsync.app.util.Constants
import com.pairsync.app.util.TimeUtils
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.util.Calendar
import java.util.TimeZone

/**
 * Collects daily foreground app usage plus the current battery state and publishes it into the
 * `device_status` table via [SupabaseRestApi].
 *
 * Usage is computed from [UsageStatsManager.queryEvents] starting at today's midnight, which works
 * reliably on Android 9 (ColorOS 6.1.2) through Android 15+, unlike
 * [UsageStatsManager.queryUsageStats] which is inconsistent across OEM skins.
 */
object UsageStatsCollector {

    private const val LAUNCHER_CATEGORY = "android.intent.category.HOME"

    /** Collects the data and upserts the device status row. Returns true when it succeeded. */
    suspend fun collectAndUpload(
        context: Context,
        api: SupabaseRestApi,
        preferences: AppPreferences
    ): Boolean = withContext(Dispatchers.IO) {
        val pairCode = preferences.pairCode ?: return@withContext false

        // Keep the values that are managed by other writers (wallpaper URL, usage when disabled).
        val existing = runCatching { api.fetchDeviceStatus(preferences.userId) }.getOrNull()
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
            last_seen = java.time.Instant.now().toString()
        )
        return@withContext runCatching {
            api.upsertDeviceStatus(status)
            true
        }.getOrDefault(false)
    }

    /** Queries the usage stats events since today's midnight and returns the top foreground apps. */
    fun collectTopApps(context: Context): List<AppUsageEntry> {
        val usageManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyList()

        val midnight = todayMidnightMillis()
        val now = System.currentTimeMillis()

        val events = usageManager.queryEvents(midnight, now)
        if (events == null) return emptyList()

        // Track per-package start times from foreground events.
        val startTimes = mutableMapOf<String, Long>()
        val totals = mutableMapOf<String, Long>()

        events.run {
            while (hasNextEvent()) {
                val event = UsageEvents.Event()
                getNextEvent(event)

                val pkg = event.packageName
                if (pkg.isNullOrBlank()) continue
                if (isExcludedPackage(context, pkg)) continue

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
        }

        // If an app is still in the foreground at "now", count the remaining time.
        startTimes.forEach { (pkg, start) ->
            if (now > start) {
                val duration = now - start
                if (duration > 0) {
                    totals[pkg] = (totals[pkg] ?: 0L) + duration
                }
            }
        }

        return totals
            .filter { it.value > 0 }
            .map { (packageName, totalMs) ->
                AppUsageEntry(
                    appName = com.pairsync.app.util.ContactResolver.resolveAppName(context, packageName),
                    packageName = packageName,
                    minutes = (totalMs / 60_000L).toInt().coerceAtLeast(1)
                )
            }
            .filter { it.minutes > 0 }
            .sortedByDescending { it.minutes }
            .take(Constants.TOP_APPS_COUNT)
    }

    /** Midnight (00:00:00.000) of today in the device's local time zone. */
    private fun todayMidnightMillis(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun isForegroundStart(eventType: Int): Boolean =
        eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
            eventType == UsageEvents.Event.MOVE_TO_FOREGROUND

    private fun isForegroundEnd(eventType: Int): Boolean =
        eventType == UsageEvents.Event.ACTIVITY_PAUSED ||
            eventType == UsageEvents.Event.ACTIVITY_STOPPED ||
            eventType == UsageEvents.Event.MOVE_TO_BACKGROUND

    private fun isExcludedPackage(context: Context, packageName: String): Boolean {
        if (packageName == context.packageName) return true
        if (packageName == "android") return true
        if (packageName == "com.android.systemui") return true
        if (packageName == "com.coloros.safecenter") return true
        // Exclude the default launcher home package.
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = context.packageManager.resolveActivity(homeIntent, 0)
        val homePkg = resolved?.activityInfo?.packageName
        if (homePkg != null && homePkg == packageName) return true
        return false
    }

    /** Reads the current battery level and charging state. */
    fun readBattery(context: Context): BatteryState {
        val manager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0
        val charging = manager?.isCharging ?: false
        return BatteryState(level.coerceIn(0, 100), charging)
    }

    data class BatteryState(val level: Int, val charging: Boolean)

    /** Converts a list of app usage entries into a JsonArray for storage. */
    fun List<AppUsageEntry>.toJsonArray(): JsonArray = JsonArray(
        map { entry ->
            JsonObject(
                mapOf(
                    "appName" to JsonPrimitive(entry.appName),
                    "packageName" to JsonPrimitive(entry.packageName),
                    "minutes" to JsonPrimitive(entry.minutes)
                )
            )
        }
    )
}

/** Converts a JsonArray of usage entries into typed AppUsageEntry objects. */
fun JsonArray.toAppUsageEntries(): List<com.pairsync.app.data.model.AppUsageEntry> = mapNotNull { element ->
    val obj = element as? JsonObject ?: return@mapNotNull null
    val appName = (obj["appName"] as? JsonPrimitive)?.content.orEmpty()
    val packageName = (obj["packageName"] as? JsonPrimitive)?.content.orEmpty()
    val minutes = (obj["minutes"] as? JsonPrimitive)?.intOrNull ?: 0
    if (appName.isBlank() && packageName.isBlank()) {
        null
    } else {
        com.pairsync.app.data.model.AppUsageEntry(
            appName = appName.ifBlank { packageName },
            packageName = packageName,
            minutes = minutes
        )
    }
}
