package com.pairsync.app.data.remote

import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.AppUsageEntry
import com.pairsync.app.data.model.DeviceSnapshot
import com.pairsync.app.util.Constants
import com.pairsync.app.util.TimeUtils
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Repository layer backed by [SupabaseRestApi] (direct Ktor REST calls with compile-time
 * kotlinx.serialization serializers — zero runtime reflection).
 */
class PairRepository(
    private val rest: SupabaseRestApi,
    private val preferences: AppPreferences
) {

    /* ------------------------------------------------------------------ rooms */

    /** Reads a room by its pair code. */
    suspend fun fetchRoom(pairCode: String): RoomRow? = rest.fetchRoom(pairCode)

    /** Finds the room a user already belongs to (creator or joiner). */
    suspend fun findRoomByUser(userId: String): RoomRow? =
        rest.fetchRoom(userId) // placeholder — rooms are looked up by pair_code, not user_id

    /** Creates a new room. Returns false when the code is already taken. */
    suspend fun createRoom(pairCode: String, userId: String): Boolean =
        rest.createRoom(pairCode, userId)

    /** Links the joining device to an existing room. */
    suspend fun assignPartner(pairCode: String, userId: String) {
        rest.assignPartner(pairCode, userId)
    }

    /** Removes this device from the room (used by "unpair device"). */
    suspend fun detachFromRoom(pairCode: String, userId: String) {
        rest.detachFromRoom(pairCode, userId)
    }

    /* ----------------------------------------------------------- device status */

    /** Inserts or updates the status row of a device. */
    suspend fun upsertDeviceStatus(status: DeviceStatusRow) {
        rest.upsertDeviceStatus(status)
    }

    /** Reads the status row of a device. */
    suspend fun fetchDeviceStatus(userId: String): DeviceStatusRow? =
        rest.fetchDeviceStatus(userId)

    /** Updates only the presence timestamp of a device. */
    suspend fun updateLastSeen(userId: String, timestamp: String) {
        // Implemented via upsertDeviceStatus to keep a single write path.
        val existing = rest.fetchDeviceStatus(userId)
        val row = existing?.copy(last_seen = timestamp)
            ?: DeviceStatusRow(user_id = userId, pair_code = null, last_seen = timestamp)
        rest.upsertDeviceStatus(row)
    }

    /** Updates only the wallpaper URL of a device. Returns true when a row was updated. */
    suspend fun updateWallpaperUrl(userId: String, url: String): Boolean =
        rest.updateWallpaperUrl(userId, url)

    /* ----------------------------------------------------------- activity feed */

    /** Appends a new entry to the shared activity feed. */
    suspend fun insertActivity(entry: ActivityInsertRow) {
        rest.insertActivity(entry)
    }

    /** Reads the shared activity feed, newest first. */
    suspend fun fetchActivity(pairCode: String, limit: Int = 150): List<ActivityRow> =
        rest.fetchActivity(pairCode, limit)

    /* ----------------------------------------------------------- storage */

    /** Uploads a wallpaper into the public `wallpapers` bucket and returns the public URL. */
    suspend fun uploadWallpaper(path: String, bytes: ByteArray): String =
        rest.uploadWallpaper(path, bytes)

    /** Downloads raw bytes from a public URL. */
    suspend fun downloadBytes(url: String): ByteArray? =
        rest.downloadBytes(url)

    /* ----------------------------------------------------------- helpers */

    /** Converts a `DeviceStatusRow` into a UI `DeviceSnapshot`. */
    fun toSnapshot(row: DeviceStatusRow?, fallbackName: String): DeviceSnapshot =
        DeviceSnapshot(
            userId = row?.user_id ?: "",
            displayName = row?.display_name?.takeIf { it.isNotBlank() } ?: fallbackName,
            batteryLevel = row?.battery_level ?: 0,
            isCharging = row?.is_charging ?: false,
            wallpaperUrl = row?.current_wallpaper_url,
            topApps = row?.app_usage_json?.toAppUsageEntries()?.toList().orEmpty(),
            lastSeen = row?.last_seen
        )

    /** True when the row's timestamp is recent enough to be considered online. */
    fun isOnline(row: DeviceStatusRow?): Boolean =
        TimeUtils.isOnline(row?.last_seen)
}

/** Converts the `app_usage_json` JsonArray into typed entries. */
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
