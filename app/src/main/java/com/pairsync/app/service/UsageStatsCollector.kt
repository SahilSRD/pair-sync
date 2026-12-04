package com.pairsync.app.service

import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.DeviceStatusEntity
import com.pairsync.app.data.model.toAppUsageEntries
import com.pairsync.app.data.model.toJsonArray
import com.pairsync.app.data.remote.PairRepository
import com.pairsync.app.util.Constants
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Collects daily foreground app usage plus the current battery state and publishes it into the
 * `device_status` table.
 */
object UsageStatsCollector {

    /** Collects the data and upserts the device status row. Returns true when it succeeded. */
    suspend fun collectAndUpload(
        context: Context,
        repository: PairRepository,
        preferences: AppPreferences
    ): Boolean {
        val pairCode = preferences.pairCode ?: return false

        // Keep the values that are managed by other writers (wallpaper URL, usage when disabled).
        val existing = runCatching { repository.fetchDeviceStatus(preferences.userId) }.getOrNull()
        val usage = if (preferences.isAppUsageSharingEnabled()) {
            collectTopApps(context)
        } else {
            existing?.appUsageJson?.toAppUsageEntries().orEmpty()
        }
        val battery = readBattery(context)

        val status = DeviceStatusEntity(
            userId = preferences.userId,
            pairCode = pairCode,
            displayName = preferences.displayName.ifBlank { existing?.displayName.orEmpty() },
            currentWallpaperUrl = existing?.currentWallpaperUrl,
            batteryLevel = battery.level,
            isCharging = battery.charging,
            appUsageJson = usage.toJsonArray(),
            lastSeen = Instant.now().toString()
        )
        return runCatching {
            repository.upsertDeviceStatus(status)
            true
        }.getOrDefault(false)
    }

    /** Queries the usage stats manager and returns the top foreground apps of today. */
    fun collectTopApps(context: Context): List<com.pairsync.app.data.model.AppUsageEntry> {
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
                com.pairsync.app.data.model.AppUsageEntry(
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
}
