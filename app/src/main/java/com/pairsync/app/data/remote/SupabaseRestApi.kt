package com.pairsync.app.data.remote

import android.content.Context
import com.pairsync.app.BuildConfig
import com.pairsync.app.data.model.SecretLetterInsertRow
import com.pairsync.app.util.Constants
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.contentType
import io.ktor.http.encodeURLQueryComponent
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonElement

/** Thrown for 4xx client errors (except 408/429) that will not succeed on blind retry. */
class NonRetryableHttpException(val statusCode: Int, message: String) : RuntimeException(message)

/**
 * Direct Ktor REST client for Supabase PostgREST & Storage.
 *
 * Every call uses compile-time kotlinx.serialization serializers (`.serializer()`) instead of
 * reflection. All query parameters are URL-encoded and requests enforce explicit timeouts so a
 * hung connection cannot stall background sync mutexes.
 */
class SupabaseRestApi(@Suppress("unused") private val context: Context) {

    private val httpClient = HttpClient(Android) {
        engine {
            connectTimeout = CONNECT_TIMEOUT_MS
            socketTimeout = SOCKET_TIMEOUT_MS
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private val baseHost: String
        get() = BuildConfig.SUPABASE_URL.trim().removeSuffix("/rest/v1").trimEnd('/')

    private val restBase: String
        get() = "$baseHost/rest/v1"

    private fun enc(value: String): String = value.encodeURLQueryComponent()

    /** Decodes a JSON array response into a typed list without using reflection. */
    private fun <T> decodeJsonArray(text: String, serializer: KSerializer<T>): List<T> {
        val element = json.decodeFromString(JsonElement.serializer(), text)
        return if (element is JsonArray) {
            element.map { json.decodeFromString(serializer, it.toString()) }
        } else {
            emptyList()
        }
    }

    private fun throwForStatus(label: String, status: HttpStatusCode, detail: String): Nothing {
        val suffix = if (detail.isBlank()) "" else " - ${detail.take(300)}"
        val message = "$label failed: $status$suffix"
        val retryable = status == HttpStatusCode.RequestTimeout ||
            status == HttpStatusCode.TooManyRequests ||
            status.value >= 500
        if (!retryable && status.value in 400..499) {
            throw NonRetryableHttpException(status.value, message)
        }
        throw RuntimeException(message)
    }

    /* ------------------------------------------------------------------ rooms */

    /** Creates a new room row via `POST /rooms`. */
    suspend fun createRoom(pairCode: String, userId: String): Boolean = withContext(Dispatchers.IO) {
        val body = json.encodeToString(
            RoomRow.serializer(),
            RoomRow(pair_code = pairCode, user_a_id = userId, user_b_id = null)
        )
        val response = httpClient.post("$restBase/${Constants.TABLE_ROOMS}") {
            contentType(ContentType.Application.Json)
            setBody(body)
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=minimal")
        }
        when {
            response.status.isSuccess() -> true
            response.status == HttpStatusCode.Conflict -> false
            else -> throwForStatus("createRoom", response.status, runCatching { response.bodyAsText() }.getOrDefault(""))
        }
    }

    /** Reads a room by its pair code via `GET /rooms?pair_code=eq.X`. */
    suspend fun fetchRoom(pairCode: String): RoomRow? = withContext(Dispatchers.IO) {
        val url = "$restBase/${Constants.TABLE_ROOMS}?pair_code=eq.${enc(pairCode)}&select=*"
        val response = httpClient.get(url) {
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=representation")
        }
        if (response.status.isSuccess()) {
            decodeJsonArray(response.bodyAsText(), RoomRow.serializer()).firstOrNull()
        } else {
            null
        }
    }

    /** Links the joining device to an existing room via `PATCH /rooms?pair_code=eq.X`. */
    suspend fun assignPartner(pairCode: String, userId: String): Boolean = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("user_b_id", JsonPrimitive(userId))
        }
        val response = httpClient.patch("$restBase/${Constants.TABLE_ROOMS}?pair_code=eq.${enc(pairCode)}") {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=representation")
        }
        if (!response.status.isSuccess()) {
            throwForStatus("assignPartner", response.status, runCatching { response.bodyAsText() }.getOrDefault(""))
        }
        decodeJsonArray(response.bodyAsText(), RoomRow.serializer()).isNotEmpty()
    }

    /** Removes this device from the room (used by "unpair device"). */
    suspend fun detachFromRoom(pairCode: String, userId: String) = withContext(Dispatchers.IO) {
        val ep = enc(pairCode)
        val eu = enc(userId)
        try {
            httpClient.patch("$restBase/${Constants.TABLE_ROOMS}?pair_code=eq.$ep&user_b_id=eq.$eu") {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("user_b_id", JsonNull) }.toString())
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
        } catch (_: Exception) { /* best effort */ }
        try {
            httpClient.patch("$restBase/${Constants.TABLE_ROOMS}?pair_code=eq.$ep&user_a_id=eq.$eu") {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("user_a_id", JsonNull) }.toString())
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
        } catch (_: Exception) { /* best effort */ }
    }

    /* ----------------------------------------------------------- device status */

    /** Upserts device status via `POST /device_status?on_conflict=user_id`. */
    suspend fun upsertDeviceStatus(status: DeviceStatusRow) = withContext(Dispatchers.IO) {
        val body = json.encodeToString(DeviceStatusRow.serializer(), status)
        val response = httpClient.post("$restBase/${Constants.TABLE_DEVICE_STATUS}?on_conflict=user_id") {
            contentType(ContentType.Application.Json)
            setBody(body)
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "resolution=merge-duplicates,return=minimal")
        }
        if (!response.status.isSuccess()) {
            throwForStatus("upsertDeviceStatus", response.status, runCatching { response.bodyAsText() }.getOrDefault(""))
        }
    }

    /** Fetches device status for a user via `GET /device_status?user_id=eq.X`. */
    suspend fun fetchDeviceStatus(userId: String): DeviceStatusRow? =
        runCatching { fetchDeviceStatusStrict(userId) }.getOrNull()

    /**
     * Fetches device status for a user, throwing on network or non-2xx responses so writers do not
     * mistake a transient outage for a missing row and overwrite server columns with null/empty.
     */
    suspend fun fetchDeviceStatusStrict(userId: String): DeviceStatusRow? =
        withContext(Dispatchers.IO) {
            val url = "$restBase/${Constants.TABLE_DEVICE_STATUS}?user_id=eq.${enc(userId)}&select=*"
            val response = httpClient.get(url) {
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
            if (!response.status.isSuccess()) {
                val detail = runCatching { response.bodyAsText() }.getOrDefault("")
                throwForStatus("fetchDeviceStatus", response.status, detail)
            }
            decodeJsonArray(response.bodyAsText(), DeviceStatusRow.serializer()).firstOrNull()
        }

    /** Fetches the partner's device status via `GET /device_status?pair_code=eq.X&user_id=neq.Y`. */
    suspend fun fetchPartnerStatus(pairCode: String, myUserId: String): DeviceStatusRow? =
        withContext(Dispatchers.IO) {
            val url = "$restBase/${Constants.TABLE_DEVICE_STATUS}?pair_code=eq.${enc(pairCode)}" +
                "&user_id=neq.${enc(myUserId)}&select=*"
            val response = httpClient.get(url) {
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
            if (response.status.isSuccess()) {
                decodeJsonArray(response.bodyAsText(), DeviceStatusRow.serializer()).firstOrNull()
            } else {
                null
            }
        }

    /** Updates only the wallpaper URL. Returns `true` only when at least one row matched. */
    suspend fun updateWallpaperUrl(userId: String, url: String): Boolean = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("current_wallpaper_url", JsonPrimitive(url))
        }
        val response = httpClient.patch("$restBase/${Constants.TABLE_DEVICE_STATUS}?user_id=eq.${enc(userId)}") {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=representation")
        }
        if (!response.status.isSuccess()) return@withContext false
        val text = runCatching { response.bodyAsText() }.getOrDefault("[]")
        decodeJsonArray(text, JsonObject.serializer()).isNotEmpty()
    }

    /** Updates only the presence timestamp via `PATCH /device_status?user_id=eq.X`. */
    suspend fun updateLastSeen(userId: String, timestamp: String): Boolean = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("last_seen", JsonPrimitive(timestamp))
        }
        val response = httpClient.patch("$restBase/${Constants.TABLE_DEVICE_STATUS}?user_id=eq.${enc(userId)}") {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=representation")
        }
        if (!response.status.isSuccess()) return@withContext false
        val text = runCatching { response.bodyAsText() }.getOrDefault("[]")
        decodeJsonArray(text, JsonObject.serializer()).isNotEmpty()
    }

    /* ----------------------------------------------------------- activity feed */

    /** Inserts an activity feed entry via `POST /activity_feed`. */
    suspend fun insertActivity(entry: ActivityInsertRow) = withContext(Dispatchers.IO) {
        val body = json.encodeToString(ActivityInsertRow.serializer(), entry)
        val response = httpClient.post("$restBase/${Constants.TABLE_ACTIVITY_FEED}") {
            contentType(ContentType.Application.Json)
            setBody(body)
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=minimal")
        }
        if (!response.status.isSuccess()) {
            val detail = runCatching { response.bodyAsText() }.getOrDefault("")
            throwForStatus("insertActivity", response.status, detail)
        }
    }

    /**
     * Fetches the activity feed. The newest [limit] rows are loaded, plus dedicated recent windows
     * of calls and SMS, so a flood of notifications never pushes call/text history out of view.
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

    private suspend fun fetchActivityRows(
        pairCode: String,
        type: String?,
        limit: Int
    ): List<ActivityRow> {
        val typeFilter = if (type.isNullOrBlank()) "" else "&type=eq.${enc(type)}"
        val url = "$restBase/${Constants.TABLE_ACTIVITY_FEED}?pair_code=eq.${enc(pairCode)}$typeFilter" +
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
        throwForStatus("fetchActivity", response.status, detail)
    }

    /* ----------------------------------------------------------- secret letters */

    /** Inserts a new one-time letter row and returns the saved server record. */
    suspend fun insertSecretLetter(entry: SecretLetterInsertRow): SecretLetterRow =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(SecretLetterInsertRow.serializer(), entry)
            val response = httpClient.post("$restBase/${Constants.TABLE_SECRET_LETTERS}") {
                contentType(ContentType.Application.Json)
                setBody(body)
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
                header("Prefer", "return=representation")
            }
            val text = runCatching { response.bodyAsText() }.getOrDefault("")
            if (!response.status.isSuccess()) {
                throwForStatus("insertSecretLetter", response.status, text)
            }
            decodeJsonArray(text, SecretLetterRow.serializer()).firstOrNull()
                ?: throw RuntimeException("insertSecretLetter returned empty body")
        }

    /** Fetches all pending letters for [pairCode], oldest first. */
    suspend fun fetchSecretLetters(pairCode: String): List<SecretLetterRow> =
        withContext(Dispatchers.IO) {
            val url = "$restBase/${Constants.TABLE_SECRET_LETTERS}?pair_code=eq.${enc(pairCode)}" +
                "&order=created_at.asc.nullslast,id.asc" +
                "&select=id,pair_code,sender_id,title,body,signature,created_at,updated_at"
            val response = httpClient.get(url) {
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
            val text = runCatching { response.bodyAsText() }.getOrDefault("")
            if (!response.status.isSuccess()) {
                throwForStatus("fetchSecretLetters", response.status, text)
            }
            decodeJsonArray(text, SecretLetterRow.serializer())
        }

    /** Edits an unread letter authored by [senderId]. Returns `true` when updated. */
    suspend fun updateSecretLetter(
        id: Long,
        senderId: String,
        title: String?,
        body: String,
        signature: String?
    ): Boolean = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            if (title.isNullOrBlank()) put("title", JsonNull) else put("title", JsonPrimitive(title.trim()))
            put("body", JsonPrimitive(body.trim()))
            if (signature.isNullOrBlank()) put("signature", JsonNull) else put("signature", JsonPrimitive(signature.trim()))
            put("updated_at", JsonPrimitive(java.time.Instant.now().toString()))
        }
        val url = "$restBase/${Constants.TABLE_SECRET_LETTERS}?id=eq.$id&sender_id=eq.${enc(senderId)}"
        val response = httpClient.patch(url) {
            contentType(ContentType.Application.Json)
            setBody(payload.toString())
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("Prefer", "return=representation")
        }
        val text = runCatching { response.bodyAsText() }.getOrDefault("[]")
        if (!response.status.isSuccess()) {
            throwForStatus("updateSecretLetter", response.status, text)
        }
        decodeJsonArray(text, JsonObject.serializer()).isNotEmpty()
    }

    /** Permanently deletes a letter after the recipient confirms closing it. Idempotent on 2xx. */
    suspend fun deleteSecretLetter(id: Long, pairCode: String): Boolean =
        withContext(Dispatchers.IO) {
            val url = "$restBase/${Constants.TABLE_SECRET_LETTERS}?id=eq.$id&pair_code=eq.${enc(pairCode)}"
            val response = httpClient.delete(url) {
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
            if (!response.status.isSuccess()) {
                val text = runCatching { response.bodyAsText() }.getOrDefault("")
                throwForStatus("deleteSecretLetter", response.status, text)
            }
            true
        }

    /** Cancels a pending unread letter authored by [senderId]. */
    suspend fun deleteOwnSecretLetter(id: Long, senderId: String): Boolean =
        withContext(Dispatchers.IO) {
            val url = "$restBase/${Constants.TABLE_SECRET_LETTERS}?id=eq.$id&sender_id=eq.${enc(senderId)}"
            val response = httpClient.delete(url) {
                header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            }
            if (!response.status.isSuccess()) {
                val text = runCatching { response.bodyAsText() }.getOrDefault("")
                throwForStatus("deleteOwnSecretLetter", response.status, text)
            }
            true
        }

    /* ----------------------------------------------------------- storage */

    /** Uploads a wallpaper via `POST /storage/v1/object/wallpapers/$fileName`. */
    suspend fun uploadWallpaper(fileName: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val url = "$baseHost/storage/v1/object/${Constants.WALLPAPER_BUCKET}/$fileName"
        val response = httpClient.post(url) {
            header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            header("Authorization", "Bearer ${BuildConfig.SUPABASE_ANON_KEY}")
            header("x-upsert", "true")
            contentType(ContentType.Image.JPEG)
            setBody(ByteArrayContent(bytes, ContentType.Image.JPEG))
        }
        if (!response.status.isSuccess()) {
            throwForStatus("uploadWallpaper", response.status, runCatching { response.bodyAsText() }.getOrDefault(""))
        }
        "$baseHost/storage/v1/object/public/${Constants.WALLPAPER_BUCKET}/$fileName"
    }

    /** Downloads raw bytes from a public URL. */
    suspend fun downloadBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val response = httpClient.get(url)
            if (response.status.isSuccess()) response.bodyAsBytes() else null
        } catch (_: Exception) {
            null
        }
    }

    /* ----------------------------------------------------------- shutdown */

    fun close() = httpClient.close()

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val SOCKET_TIMEOUT_MS = 15_000
    }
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
data class SecretLetterRow(
    @SerialName("id") val id: Long = 0L,
    @SerialName("pair_code") val pair_code: String? = null,
    @SerialName("sender_id") val sender_id: String = "",
    @SerialName("title") val title: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("signature") val signature: String? = null,
    @SerialName("created_at") val created_at: String? = null,
    @SerialName("updated_at") val updated_at: String? = null
)
