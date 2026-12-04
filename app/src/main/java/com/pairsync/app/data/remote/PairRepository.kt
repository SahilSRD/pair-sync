package com.pairsync.app.data.remote

import com.pairsync.app.data.model.ActivityFeedEntity
import com.pairsync.app.data.model.ActivityInsert
import com.pairsync.app.data.model.DeviceStatusEntity
import com.pairsync.app.data.model.RoomEntity
import com.pairsync.app.util.Constants
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.Instant

/**
 * All Supabase access used by PairSync. The repository is intentionally thin: it maps the
 * database schema onto the app models and contains no Android dependencies.
 */
class PairRepository(private val client: SupabaseClient) {

    /* ------------------------------------------------------------------ rooms */

    /** Reads a room by its pair code. */
    suspend fun fetchRoom(pairCode: String): RoomEntity? =
        client.from(Constants.TABLE_ROOMS)
            .select {
                filter { eq("pair_code", pairCode) }
                limit(1L)
            }
            .decodeList<RoomEntity>()
            .firstOrNull()

    /** Finds the room a user already belongs to (creator or joiner). */
    suspend fun findRoomByUser(userId: String): RoomEntity? =
        client.from(Constants.TABLE_ROOMS)
            .select {
                filter { eq("user_a_id", userId) }
                limit(1L)
            }
            .decodeList<RoomEntity>()
            .firstOrNull()
            ?: client.from(Constants.TABLE_ROOMS)
                .select {
                    filter { eq("user_b_id", userId) }
                    limit(1L)
                }
                .decodeList<RoomEntity>()
                .firstOrNull()

    /** Creates a new room. Returns false when the code is already taken. */
    suspend fun createRoom(pairCode: String, userId: String): Boolean = try {
        client.from(Constants.TABLE_ROOMS).insert(
            buildJsonObject {
                put("pair_code", JsonPrimitive(pairCode))
                put("user_a_id", JsonPrimitive(userId))
            }
        )
        true
    } catch (error: Exception) {
        if (isDuplicateKey(error)) false else throw error
    }

    /** Links the joining device to an existing room. */
    suspend fun assignPartner(pairCode: String, userId: String) {
        client.from(Constants.TABLE_ROOMS)
            .update(update = { set<String>("user_b_id", userId) }) {
                filter { eq("pair_code", pairCode) }
            }
    }

    /** Removes this device from the room (used by "unpair device"). */
    suspend fun detachFromRoom(pairCode: String, userId: String) {
        runCatching {
            client.from(Constants.TABLE_ROOMS)
                .update(update = { set<String?>("user_b_id", null) }) {
                    filter {
                        eq("pair_code", pairCode)
                        eq("user_b_id", userId)
                    }
                }
        }
        runCatching {
            client.from(Constants.TABLE_ROOMS)
                .update(update = { set<String?>("user_a_id", null) }) {
                    filter {
                        eq("pair_code", pairCode)
                        eq("user_a_id", userId)
                    }
                }
        }
    }

    /* ----------------------------------------------------------- device status */

    /** Inserts or updates the status row of a device. */
    suspend fun upsertDeviceStatus(status: DeviceStatusEntity) {
        client.from(Constants.TABLE_DEVICE_STATUS)
            .upsert(status) { onConflict = "user_id" }
    }

    /** Reads the status row of a device. */
    suspend fun fetchDeviceStatus(userId: String): DeviceStatusEntity? =
        client.from(Constants.TABLE_DEVICE_STATUS)
            .select {
                filter { eq("user_id", userId) }
                limit(1L)
            }
            .decodeList<DeviceStatusEntity>()
            .firstOrNull()

    /** Updates only the presence timestamp of a device. */
    suspend fun updateLastSeen(userId: String, timestamp: String) {
        client.from(Constants.TABLE_DEVICE_STATUS)
            .update(update = { set<String>("last_seen", timestamp) }) {
                filter { eq("user_id", userId) }
            }
    }

    /** Updates only the wallpaper URL of a device. Returns true when a row was updated. */
    suspend fun updateWallpaperUrl(userId: String, url: String): Boolean {
        val result = client.from(Constants.TABLE_DEVICE_STATUS)
            .update(update = { set<String>("current_wallpaper_url", url) }) {
                filter { eq("user_id", userId) }
                select()
            }
        return runCatching { result.decodeList<DeviceStatusEntity>().isNotEmpty() }.getOrDefault(false)
    }

    /* ----------------------------------------------------------- activity feed */

    /** Appends a new entry to the shared activity feed. */
    suspend fun insertActivity(entry: ActivityInsert) {
        try {
            client.from(Constants.TABLE_ACTIVITY_FEED).insert(entry)
        } catch (error: Exception) {
            // Older schemas may not have a default sequence for the bigint primary key.
            if (!isMissingDefault(error)) throw error
            client.from(Constants.TABLE_ACTIVITY_FEED).insert(
                entry.copy(id = System.currentTimeMillis())
            )
        }
    }

    /** Reads the shared activity feed, newest first. */
    suspend fun fetchActivity(pairCode: String, limit: Int = 100): List<ActivityFeedEntity> =
        client.from(Constants.TABLE_ACTIVITY_FEED)
            .select {
                filter { eq("pair_code", pairCode) }
                order("timestamp", Order.DESCENDING)
                limit(limit.toLong())
            }
            .decodeList<ActivityFeedEntity>()

    /* ----------------------------------------------------------------- storage */

    /**
     * Uploads a wallpaper into the public `wallpapers` bucket and returns the public URL.
     * Existing objects are overwritten because the path is stable per device.
     */
    suspend fun uploadWallpaper(path: String, bytes: ByteArray): String {
        client.storage.from(Constants.WALLPAPER_BUCKET).upload(path, bytes) {
            upsert = true
            contentType = ContentType.Image.JPEG
        }
        return client.storage.from(Constants.WALLPAPER_BUCKET).publicUrl(path)
    }

    /** Current timestamp in ISO-8601, used for `timestamptz` columns. */
    fun nowIso(): String = Instant.now().toString()

    private fun isDuplicateKey(error: Throwable): Boolean {
        val message = generateSequence(error) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
            .lowercase()
        return "duplicate" in message || "23505" in message || "already exists" in message
    }

    private fun isMissingDefault(error: Throwable): Boolean {
        val message = generateSequence(error) { it.cause }
            .mapNotNull { it.message }
            .joinToString(" ")
            .lowercase()
        return "null value" in message || "not-null" in message || "violates not-null" in message
    }
}
