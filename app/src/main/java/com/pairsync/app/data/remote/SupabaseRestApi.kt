package com.pairsync.app.data.remote

import android.content.Context
import com.pairsync.app.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.*
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.http.content.ByteArrayContent
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlinx.serialization.KSerializer

/**
 * Direct Ktor REST client for Supabase PostgREST & Storage.
 *
 * Every call uses compile-time kotlinx.serialization serializers (`.serializer()`) instead of
 * supabase-kt's runtime reflection (`typeOf<List<...>>()`), which resolves `kotlin.collections.List`
 * to `java.util.List` on Android and crashes with `Unresolved class: interface java.util.List`.
 */
class SupabaseRestApi(private val context: Context) {

    private val httpClient = HttpClient(Android)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private val baseHost: String
        get() = BuildConfig.SUPABASE_URL.trim().removeSuffix("/rest/v1").trimEnd('/')

    private val restBase: String
        get() = "$baseHost/rest/v1"

    /** Decodes a JSON array response into a typed list without using ListSerializer (reflection). */
    private fun <T> decodeJsonArray(text: String, serializer: KSerializer<T>): List<T> {
        val element = json.decodeFromString(JsonElement.serializer(), text)
        return if (element is JsonArray) {
            element.map { json.decodeFromString(serializer, it.toString()) }
        } else {
            emptyList()
        }
    }

    /* ------------------------------------------------------------------ rooms */

    /** Creates a new room row via `POST /rooms`. */
    suspend fun createRoom(pairCode: String, userId: String): Boolean = withContext(Dispatchers.IO) {
        val body = json.encodeToString(RoomRow.serializer(),
            RoomRow(pair_code = pairCode, user_a_id = userId, user_b_id = null))
        val response = httpClient.post("$restBase/rooms") {
            contentType(ContentType.Application.Json)
            setBody(body)
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=minimal")
        }
        when {
            response.status.isSuccess() -> true
            response.status == HttpStatusCode.Conflict -> false
            else -> throw RuntimeException("createRoom failed: ${response.status}")
        }
    }

    /** Reads a room by its pair code via `GET /rooms?pair_code=eq.X`. */
    suspend fun fetchRoom(pairCode: String): RoomRow? = withContext(Dispatchers.IO) {
        val url = "$restBase/rooms?pair_code=eq.$pairCode&select=*"
        val response = httpClient.get(url) {
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=representation")
        }
        when {
            response.status.isSuccess() -> {
                val list = decodeJsonArray(response.bodyAsText(), RoomRow.serializer())
                list.firstOrNull()
            }
            else -> null
        }
    }

    /** Links the joining device to an existing room via `PATCH /rooms?pair_code=eq.X`. */
    suspend fun assignPartner(pairCode: String, userId: String) = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("user_b_id", JsonPrimitive(userId))
        }
        val response = httpClient.patch("$restBase/rooms?pair_code=eq.$pairCode") {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
        }
        if (!response.status.isSuccess()) {
            throw RuntimeException("assignPartner failed: ${response.status}")
        }
    }

    /** Removes this device from the room (used by "unpair device"). */
    suspend fun detachFromRoom(pairCode: String, userId: String) = withContext(Dispatchers.IO) {
        try {
            httpClient.patch("$restBase/rooms?pair_code=eq.$pairCode&user_b_id=eq.$userId") {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("user_b_id", JsonNull) }.toString())
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
        } catch (e: Exception) { /* ignore - best effort */ }
        try {
            httpClient.patch("$restBase/rooms?pair_code=eq.$pairCode&user_a_id=eq.$userId") {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("user_a_id", JsonNull) }.toString())
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
        } catch (e: Exception) { /* ignore - best effort */ }
    }

    /* ----------------------------------------------------------- device status */

    /** Upserts device status via `POST /device_status?on_conflict=user_id`. */
    suspend fun upsertDeviceStatus(status: DeviceStatusRow) = withContext(Dispatchers.IO) {
        val body = json.encodeToString(DeviceStatusRow.serializer(), status)
        val response = httpClient.post("$restBase/device_status?on_conflict=user_id") {
            contentType(ContentType.Application.Json)
            setBody(body)
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            // header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
        }
        if (!response.status.isSuccess()) {
            throw RuntimeException("upsertDeviceStatus failed: ${response.status}")
        }
    }

    /** Fetches device status for a user via `GET /device_status?user_id=eq.X`. */
    suspend fun fetchDeviceStatus(userId: String): DeviceStatusRow? = withContext(Dispatchers.IO) {
        val url = "$restBase/device_status?user_id=eq.$userId&select=*"
        val response = httpClient.get(url) {
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
        }
        when {
            response.status.isSuccess() -> {
                val list = decodeJsonArray(response.bodyAsText(), DeviceStatusRow.serializer())
                list.firstOrNull()
            }
            else -> null
        }
    }

    /** Fetches the partner's device status via `GET /device_status?pair_code=eq.X&user_id=neq.$myUserId`. */
    suspend fun fetchPartnerStatus(pairCode: String, myUserId: String): DeviceStatusRow? = withContext(Dispatchers.IO) {
        val url = "$restBase/device_status?pair_code=eq.$pairCode&user_id=neq.$myUserId&select=*"
        val response = httpClient.get(url) {
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
        }
        when {
            response.status.isSuccess() -> {
                val list = decodeJsonArray(response.bodyAsText(), DeviceStatusRow.serializer())
                list.firstOrNull()
            }
            else -> null
        }
    }

    /** Updates only the wallpaper URL via `PATCH /device_status?user_id=eq.X`. */
    suspend fun updateWallpaperUrl(userId: String, url: String): Boolean = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("current_wallpaper_url", JsonPrimitive(url))
        }
        val response = httpClient.patch("$restBase/device_status?user_id=eq.$userId") {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=representation")
        }
        response.status.isSuccess()
    }

    /** Updates only the presence timestamp via `PATCH /device_status?user_id=eq.X`. */
    suspend fun updateLastSeen(userId: String, timestamp: String): Boolean = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("last_seen", JsonPrimitive(timestamp))
        }
        val response = httpClient.patch("$restBase/device_status?user_id=eq.$userId") {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
        }
        response.status.isSuccess()
    }

    /* ----------------------------------------------------------- activity feed */

    /** Inserts an activity feed entry via `POST /activity_feed`. */
    suspend fun insertActivity(entry: ActivityInsertRow) = withContext(Dispatchers.IO) {
        val body = json.encodeToString(ActivityInsertRow.serializer(), entry)
        val response = httpClient.post("$restBase/activity_feed") {
            contentType(ContentType.Application.Json)
            setBody(body)
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=minimal")
        }
        if (!response.status.isSuccess()) {
            val detail = runCatching { response.bodyAsText() }.getOrDefault("")
            throw RuntimeException(
                "insertActivity failed: ${response.status}" +
                    if (detail.isBlank()) "" else " - ${detail.take(300)}"
            )
        }
    }

    /**
     * Fetches the activity feed. The newest [limit] rows are loaded, plus a dedicated recent
     * window of calls and SMS, so a flood of notifications can never push call/text history out
     * of the Calls/SMS filter pills.
     */
    suspend fun fetchActivity(pairCode: String, limit: Int = 150): List<ActivityRow> =
        withContext(Dispatchers.IO) {
            coroutineScope {
                val latest = async { fetchActivityRows(pairCode, type = null, limit = limit) }
                val calls = async { fetchActivityRows(pairCode, type = "call", limit = 80) }
                val messages = async { fetchActivityRows(pairCode, type = "sms", limit = 80) }

                val combined = latest.await() + calls.await() + messages.await()
                combined.distinctBy { it.id }
                    .sortedByDescending { it.timestamp.orEmpty() }
            }
        }

    /** Fetches one activity page, optionally restricted to a single `type`. */
    private suspend fun fetchActivityRows(
        pairCode: String,
        type: String?,
        limit: Int
    ): List<ActivityRow> {
        val typeFilter = if (type.isNullOrBlank()) "" else "&type=eq.$type"
        val url = "$restBase/activity_feed?pair_code=eq.$pairCode$typeFilter" +
            "&order=timestamp.desc.nullslast&limit=$limit" +
            "&select=id,user_id,pair_code,type,title,body,timestamp"
        val response = httpClient.get(url) {
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
        }
        if (response.status.isSuccess()) {
            return decodeJsonArray(response.bodyAsText(), ActivityRow.serializer())
        }
        val detail = runCatching { response.bodyAsText() }.getOrDefault("")
        throw RuntimeException(
            "fetchActivity failed: ${response.status}" +
                if (detail.isBlank()) "" else " - ${detail.take(300)}"
        )
    }

    /* ----------------------------------------------------------- storage */

    /** Uploads a wallpaper via `POST /storage/v1/object/wallpapers/$fileName`. */
    suspend fun uploadWallpaper(fileName: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val url = "$baseHost/storage/v1/object/wallpapers/$fileName"
        val response = httpClient.post(url) {
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("x-upsert", "true")
            contentType(ContentType.Image.JPEG)
            setBody(ByteArrayContent(bytes, ContentType.Image.JPEG))
        }
        if (!response.status.isSuccess()) {
            throw RuntimeException("uploadWallpaper failed: ${response.status}")
        }
        "$baseHost/storage/v1/object/public/wallpapers/$fileName"
    }

    /** Downloads raw bytes from a public URL. */
    suspend fun downloadBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val response = httpClient.get(url)
            if (response.status.isSuccess()) response.bodyAsBytes() else null
        } catch (e: Exception) {
            null
        }
    }

    /* ----------------------------------------------------------- chat messages */

    /** Sends a chat message via `POST /rest/v1/chat_messages`. */
    suspend fun sendChatMessage(
        pairCode: String,
        senderId: String,
        message: String
    ): Unit = withContext(Dispatchers.IO) {
        val body = json.encodeToString(
            ChatInsertRow.serializer(),
            ChatInsertRow(
                pair_code = pairCode,
                sender_id = senderId,
                message = message
            )
        )
        val response = httpClient.post("$restBase/chat_messages") {
            contentType(ContentType.Application.Json)
            setBody(body)
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=minimal")
        }
        if (!response.status.isSuccess()) {
            throw RuntimeException(
                "chat insert failed (${response.status.value}): " +
                    response.bodyAsText().take(300).ifBlank { response.status.description }
            )
        }
    }

    /** Fetches chat messages via `GET /rest/v1/chat_messages?pair_code=eq.X&order=created_at.asc&limit=100`. */
    suspend fun fetchChatMessages(pairCode: String, limit: Int = 1000): List<ChatMessageRow> =
        withContext(Dispatchers.IO) {
            // Newest first so the database's 1,000-message rolling window is respected, then
            // reversed for chronological rendering in the chat.
            val url =
                "$restBase/chat_messages?pair_code=eq.$pairCode&order=id.desc&limit=$limit&select=*"
            val response = httpClient.get(url) {
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
            if (response.status.isSuccess()) {
                decodeJsonArray(response.bodyAsText(), ChatMessageRow.serializer()).reversed()
            } else {
                throw RuntimeException(
                    "chat fetch failed (${response.status.value}): " +
                        response.bodyAsText().take(300).ifBlank { response.status.description }
                )
            }
        }

    /* ----------------------------------------------------------- shutdown */

    fun close() = httpClient.close()
}

/* ========================================================================
   Serializable row models mirroring Supabase columns exactly.
   ======================================================================== */

@Serializable
data class RoomRow(
    @SerialName("pair_code") val pair_code: String,
    @SerialName("user_a_id") val user_a_id: String?,
    @SerialName("user_b_id") val user_b_id: String?
)

@Serializable
data class DeviceStatusRow(
    @SerialName("user_id") val user_id: String,
    @SerialName("pair_code") val pair_code: String? = null,
    @SerialName("display_name") val display_name: String? = null,
    @SerialName("current_wallpaper_url") val current_wallpaper_url: String? = null,
    @SerialName("battery_level") val battery_level: Int = 0,
    @SerialName("is_charging") val is_charging: Boolean = false,
    @SerialName("app_usage_json") val app_usage_json: JsonArray = JsonArray(emptyList()),
    @SerialName("last_seen") val last_seen: String? = null
)

@Serializable
data class ActivityInsertRow(
    @SerialName("user_id") val user_id: String,
    @SerialName("pair_code") val pair_code: String,
    @SerialName("type") val type: String,
    @SerialName("title") val title: String,
    @SerialName("body") val body: String
)

@Serializable
data class ActivityRow(
    @SerialName("id") val id: Long,
    @SerialName("user_id") val user_id: String,
    @SerialName("pair_code") val pair_code: String?,
    @SerialName("type") val type: String,
    @SerialName("title") val title: String?,
    @SerialName("body") val body: String?,
    @SerialName("timestamp") val timestamp: String?
)

@Serializable
data class ChatMessageRow(
    @SerialName("id") val id: Long? = null,
    @SerialName("pair_code") val pair_code: String,
    @SerialName("sender_id") val sender_id: String,
    @SerialName("message") val message: String,
    @SerialName("created_at") val created_at: String? = null
)

/** Insert payload for chat messages; `id` and `created_at` are generated by Postgres. */
@Serializable
data class ChatInsertRow(
    @SerialName("pair_code") val pair_code: String,
    @SerialName("sender_id") val sender_id: String,
    @SerialName("message") val message: String
)
