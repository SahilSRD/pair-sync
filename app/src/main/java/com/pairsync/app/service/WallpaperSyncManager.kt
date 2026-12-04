package com.pairsync.app.service

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.remote.DeviceStatusRow
import com.pairsync.app.data.remote.SupabaseRestApi
import com.pairsync.app.util.Constants
import com.pairsync.app.util.ImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * Owns the complete wallpaper pipeline: capturing the current wallpaper, uploading it,
 * pushing a wallpaper to the partner and applying a wallpaper that was pushed by the partner.
 */
class WallpaperSyncManager(
    private val context: Context,
    private val api: SupabaseRestApi,
    private val preferences: AppPreferences
) {

    /**
     * Reads the current system wallpaper, compresses it and publishes it to Supabase Storage.
     * Returns true when a new wallpaper was uploaded.
     */
    suspend fun captureAndUploadOwnWallpaper(): Boolean = withContext(Dispatchers.IO) {
        val pairCode = preferences.pairCode ?: return@withContext false
        val wallpaperManager = WallpaperManager.getInstance(context)
        // Reading the current wallpaper is guarded: protected wallpapers (privacy mode of some
        // launchers) throw a SecurityException, in that case the sync is simply skipped.
        @SuppressLint("MissingPermission")
        val drawable = runCatching { wallpaperManager.drawable }.getOrNull() ?: return@withContext false
        val bitmap = ImageCompressor.drawableToBitmap(drawable) ?: return@withContext false

        // Do not re-upload a wallpaper that was just applied from the partner, otherwise both
        // devices would keep pushing the same image back and forth.
        val signature = ImageCompressor.signature(bitmap)
        if (signature == preferences.settings.value.lastAppliedRemoteSignature) {
            return@withContext false
        }

        val bytes = ImageCompressor.compressToJpeg(bitmap) ?: return@withContext false
        val path = "${preferences.userId}${Constants.OWN_WALLPAPER_SUFFIX}"
        val baseUrl = api.uploadWallpaper(path, bytes)
        val url = "$baseUrl?t=${System.currentTimeMillis()}"
        publishOwnWallpaperUrl(url, pairCode)
        true
    }

    /**
     * Applies a remote wallpaper URL to this device's home and lock screen.
     */
    suspend fun applyRemoteWallpaper(url: String): Boolean = withContext(Dispatchers.IO) {
        if (!preferences.allowRemoteWallpaperControl) return@withContext false
        if (url.isBlank()) return@withContext false
        if (url == preferences.settings.value.lastAppliedRemoteWallpaperUrl) return@withContext false

        val bytes = api.downloadBytes(url) ?: return@withContext false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext false
        val applied = applyBitmapLocally(bitmap)

        if (applied) {
            preferences.setLastAppliedRemoteWallpaper(url, ImageCompressor.signature(bitmap))
        }
        applied
    }

    /**
     * Applies a remote wallpaper from a [DeviceStatusRow] if it differs from the last applied URL.
     * Used by the 5-second sync loop and the foreground service background loop.
     */
    suspend fun applyRemoteWallpaperFromRow(row: DeviceStatusRow?): Boolean = withContext(Dispatchers.IO) {
        val url = row?.current_wallpaper_url ?: return@withContext false
        if (url.isBlank()) return@withContext false
        if (!preferences.allowRemoteWallpaperControl) return@withContext false
        if (url == preferences.settings.value.lastAppliedRemoteWallpaperUrl) return@withContext false

        val bytes = api.downloadBytes(url) ?: return@withContext false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext false
        val applied = applyBitmapLocally(bitmap)

        if (applied) {
            preferences.setLastAppliedRemoteWallpaper(url, ImageCompressor.signature(bitmap))
        }
        applied
    }

    /**
     * Uploads a wallpaper for the partner and points the partner's device row to it.
     * Returns the new public URL.
     */
    suspend fun pushWallpaperToPartner(partnerId: String, bitmap: Bitmap): String? =
        withContext(Dispatchers.IO) {
            if (partnerId.isBlank()) return@withContext null
            val bytes = ImageCompressor.compressToJpeg(bitmap) ?: return@withContext null
            val path = "$partnerId${Constants.REMOTE_WALLPAPER_SUFFIX}"
            val baseUrl = api.uploadWallpaper(path, bytes)
            val url = "$baseUrl?t=${System.currentTimeMillis()}"

            val updated = api.updateWallpaperUrl(partnerId, url)
            if (!updated) {
                // The partner has not published a status row yet, create a minimal one so the
                // wallpaper is not lost.
                runCatching {
                    api.upsertDeviceStatus(
                        DeviceStatusRow(
                            user_id = partnerId,
                            pair_code = preferences.pairCode,
                            display_name = null,
                            current_wallpaper_url = url,
                            battery_level = 0,
                            is_charging = false,
                            app_usage_json = kotlinx.serialization.json.JsonArray(emptyList()),
                            last_seen = null
                        )
                    )
                }
            }
            url
        }

    /** Uploads a wallpaper for this device and points the own device row to it. */
    suspend fun pushOwnWallpaper(bitmap: Bitmap): String? = withContext(Dispatchers.IO) {
        val pairCode = preferences.pairCode ?: return@withContext null
        val bytes = ImageCompressor.compressToJpeg(bitmap) ?: return@withContext null
        val path = "${preferences.userId}${Constants.OWN_WALLPAPER_SUFFIX}"
        val baseUrl = api.uploadWallpaper(path, bytes)
        val url = "$baseUrl?t=${System.currentTimeMillis()}"
        publishOwnWallpaperUrl(url, pairCode)
        url
    }

    /** Applies a bitmap directly to the home and lock screen of this device. */
    fun applyBitmapLocally(bitmap: Bitmap): Boolean = runCatching {
        val wm = WallpaperManager.getInstance(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                wm.setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
            } catch (_: Exception) {
                // Fallback for OEM skins (like ColorOS) that restrict FLAG_LOCK.
                wm.setBitmap(bitmap)
            }
        } else {
            wm.setBitmap(bitmap)
        }
        true
    }.isSuccess

    /** Downloads the raw bytes of an image URL via the REST API client. */
    suspend fun downloadBytes(url: String): ByteArray? =
        api.downloadBytes(url)

    /**
     * Writes the wallpaper URL into the own status row. The row is created when it does not
     * exist yet so the very first upload is not lost.
     */
    private suspend fun publishOwnWallpaperUrl(url: String, pairCode: String) {
        val updated = api.updateWallpaperUrl(preferences.userId, url)
        if (updated) return

        val battery = UsageStatsCollector.readBattery(context)
        runCatching {
            api.upsertDeviceStatus(
                DeviceStatusRow(
                    user_id = preferences.userId,
                    pair_code = pairCode,
                    display_name = preferences.displayName,
                    current_wallpaper_url = url,
                    battery_level = battery.level,
                    is_charging = battery.charging,
                    app_usage_json = kotlinx.serialization.json.JsonArray(emptyList()),
                    last_seen = Instant.now().toString()
                )
            )
        }
    }
}
