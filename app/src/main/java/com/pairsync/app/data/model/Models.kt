package com.pairsync.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/* -------------------------------------------------------------------------------------------- */
/* Database entities (mirror the Supabase schema)                                               */
/* -------------------------------------------------------------------------------------------- */

@Serializable
data class RoomEntity(
    @SerialName("pair_code") val pairCode: String = "",
    @SerialName("user_a_id") val userAId: String? = null,
    @SerialName("user_b_id") val userBId: String? = null
)

@Serializable
data class DeviceStatusEntity(
    @SerialName("user_id") val userId: String,
    @SerialName("pair_code") val pairCode: String?,
    @SerialName("display_name") val displayName: String?,
    @SerialName("current_wallpaper_url") val currentWallpaperUrl: String?,
    @SerialName("battery_level") val batteryLevel: Int,
    @SerialName("is_charging") val isCharging: Boolean,
    @SerialName("app_usage_json") val appUsageJson: JsonArray,
    @SerialName("last_seen") val lastSeen: String?
)

/** Payload used when appending to `activity_feed`; the bigint primary key is assigned by Postgres. */
@Serializable
data class ActivityInsert(
    @SerialName("id") val id: Long? = null,
    @SerialName("user_id") val userId: String,
    @SerialName("pair_code") val pairCode: String,
    @SerialName("type") val type: String,
    @SerialName("title") val title: String,
    @SerialName("body") val body: String,
    @SerialName("timestamp") val timestamp: String
)

@Serializable
data class ActivityFeedEntity(
    @SerialName("id") val id: Long = 0L,
    @SerialName("user_id") val userId: String = "",
    @SerialName("pair_code") val pairCode: String? = null,
    @SerialName("type") val type: String = "",
    @SerialName("title") val title: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("timestamp") val timestamp: String? = null
)

/* -------------------------------------------------------------------------------------------- */
/* UI friendly models                                                                           */
/* -------------------------------------------------------------------------------------------- */

/** The three activity kinds stored in `activity_feed.type`. */
enum class ActivityType(val wire: String, val label: String) {
    NOTIFICATION("notification", "Notifs"),
    CALL("call", "Calls"),
    SMS("sms", "SMS");

    companion object {
        fun fromWire(value: String?): ActivityType = when (value?.lowercase()) {
            "notification" -> NOTIFICATION
            "call" -> CALL
            "sms" -> SMS
            else -> NOTIFICATION
        }
    }
}

/** Filter chips shown above the activity feed. */
enum class ActivityFilter(val label: String) {
    ALL("All"),
    NOTIFICATIONS("Notifs"),
    CALLS("Calls"),
    SMS("SMS");

    fun matches(type: ActivityType): Boolean = when (this) {
        ALL -> true
        NOTIFICATIONS -> type == ActivityType.NOTIFICATION
        CALLS -> type == ActivityType.CALL
        SMS -> type == ActivityType.SMS
    }
}

/** Which device the dashboard is currently showing. */
enum class ViewMode(val label: String) {
    PARTNER("Partner's Phone"),
    SELF("My Phone")
}

/** A single entry of the `app_usage_json` array. */
@Serializable
data class AppUsageEntry(
    @SerialName("appName") val appName: String,
    @SerialName("packageName") val packageName: String,
    @SerialName("minutes") val minutes: Int
)

/** A rendered activity feed row. */
@Serializable
data class ActivityItem(
    @SerialName("id") val id: Long,
    @SerialName("type") val type: ActivityType,
    @SerialName("title") val title: String,
    @SerialName("body") val body: String,
    @SerialName("timestamp") val timestamp: String?,
    @SerialName("owner_name") val ownerName: String,
    @SerialName("is_mine") val isMine: Boolean
)

/** A snapshot of a phone (mine or the partner's). */
data class DeviceSnapshot(
    val userId: String = "",
    val displayName: String = "",
    val batteryLevel: Int = 0,
    val isCharging: Boolean = false,
    val wallpaperUrl: String? = null,
    val topApps: List<AppUsageEntry> = emptyList(),
    val lastSeen: String? = null
) {
    val isOnline: Boolean
        get() = com.pairsync.app.util.TimeUtils.isOnline(lastSeen)
}

/** Parses the `app_usage_json` jsonb array into typed entries. */
fun JsonArray.toAppUsageEntries(): List<AppUsageEntry> = mapNotNull { element ->
    val obj = element as? JsonObject ?: return@mapNotNull null
    val appName = (obj["appName"] as? JsonPrimitive)?.content.orEmpty()
    val packageName = (obj["packageName"] as? JsonPrimitive)?.content.orEmpty()
    val minutes = (obj["minutes"] as? JsonPrimitive)?.intOrNull ?: 0
    if (appName.isBlank() && packageName.isBlank()) {
        null
    } else {
        AppUsageEntry(
            appName = appName.ifBlank { packageName },
            packageName = packageName,
            minutes = minutes
        )
    }
}

/** Converts a jsonb usage array back into the payload stored in Supabase. */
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
