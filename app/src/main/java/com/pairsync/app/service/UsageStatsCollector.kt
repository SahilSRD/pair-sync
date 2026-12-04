package com.pairsync.app.service

import android.app.usage.UsageStatsManager
import android.content.Context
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
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Collects daily foreground app usage plus the current battery state and publishes it into the
 * `device_status` table via [SupabaseRestApi].
 */
object UsageStatsCollector {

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
            last_seen = Instant.now().toString()
        )
        return@withContext runCatching {
            api.upsertDeviceStatus(status)
            true
        }.getOrDefault(false)
    }

    /** Queries the usage stats manager and returns the top foreground apps of today. */
    fun collectTopApps(context: Context): List<AppUsageEntry> {
        val usageManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyList()

        val now = ZonedDateTime.now()
        val startOfDay = now.withHour(0).withMinute(0).withSecond(0).withNano(0)
        val interval = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            UsageStatsManager.INTERVAL_DAILY
        } else {
            @Suppress("DEPRECATION")
            UsageStatsManager.INTERVAL_BEST
        }

        val stats = runCatching {
            usageManager.queryUsageStats(interval, startOfDay.toInstant().toEpochMilli(), now.toInstant().toEpochMilli())
        }.getOrNull() ?: return emptyList()

        val aggregated = stats
            .filter { it.packageName != context.packageName && it.totalTimeInForeground > 0L }
            .groupBy { it.packageName }
            .mapValues { (_, entries) -> entries.sumOf { it.totalTimeInForeground } }

        return aggregated
            .map { (packageName, foregroundMillis) ->
                AppUsageEntry(
                    appName = com.pairsync.app.util.ContactResolver.resolveAppName(context, packageName),
                    packageName = packageName,
                    minutes = (foregroundMillis / 60_000L).toInt().coerceAtLeast(0)
                )
            }
            .filter { it.minutes > 0 }
            .sortedByDescending { it.minutes }
            .take(Constants.TOP_APPS_COUNT)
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
