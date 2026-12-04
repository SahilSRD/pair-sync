package com.pairsync.app.service

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Toast
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.remote.DeviceStatusRow
import com.pairsync.app.data.remote.SupabaseRestApi
import com.pairsync.app.util.Constants
import com.pairsync.app.util.ImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant

/**
 * Owns the complete wallpaper pipeline: capturing the current wallpaper, uploading it,
 * pushing a wallpaper to the partner and applying a wallpaper that was pushed by the partner.
 *
 * All remote wallpapers are decoded with an `inSampleSize` so the bitmap never exceeds
 * [MAX_WALLPAPER_WIDTH] x [MAX_WALLPAPER_HEIGHT]; this keeps the `setBitmap` Binder IPC call
 * below the `TransactionTooLargeException` threshold on every OEM skin.
 */
class WallpaperSyncManager(
    private val context: Context,
    private val api: SupabaseRestApi,
    private val preferences: AppPreferences
) {

    private val applyMutex: Mutex get() = APPLY_MUTEX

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
    suspend fun applyRemoteWallpaper(url: String): Boolean = applyRemoteUrl(url)

    /**
     * Applies a remote wallpaper from a [DeviceStatusRow] (the local device row) if it differs
     * from the last successfully applied URL. Used by the 5-second sync loop and the foreground
     * service background loop.
     */
    suspend fun applyRemoteWallpaperFromRow(row: DeviceStatusRow?): Boolean =
        applyRemoteUrl(row?.current_wallpaper_url.orEmpty())

    /** Downloads, downsamples and applies [url], persisting it only after `setBitmap` succeeds. */
    private suspend fun applyRemoteUrl(url: String): Boolean = applyMutex.withLock {
        if (url.isBlank()) return@withLock false
        if (!preferences.allowRemoteWallpaperControl) return@withLock false
        if (url == preferences.lastAppliedWallpaperUrl) return@withLock false

        return withContext(Dispatchers.IO) {
            val bytes = api.downloadBytes(url) ?: return@withContext false
            val bitmap = decodeDownsampled(bytes) ?: return@withContext false

            val applied = applyBitmapLocally(bitmap)
            if (applied) {
                // Save only after setBitmap returned without throwing so a failed apply is retried.
                preferences.setLastAppliedWallpaperUrl(url)
                preferences.setLastAppliedRemoteWallpaper(url, ImageCompressor.signature(bitmap))
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context.applicationContext,
                        "Partner updated your wallpaper",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            applied
        }
    }

    /**
     * Uploads a wallpaper for the partner and points the partner's device row to it.
     * The image is compressed to a 1280px wide JPEG at 85% quality before upload.
     * Returns the new public URL.
     */
    suspend fun pushWallpaperToPartner(partnerId: String, bitmap: Bitmap): String? =
        withContext(Dispatchers.IO) {
            if (partnerId.isBlank()) return@withContext null
            val bytes = ImageCompressor.compressToJpeg(
                bitmap,
                maxWidth = MAX_PUSH_WIDTH,
                baseQuality = PUSH_QUALITY,
                maxBytes = MAX_PUSH_BYTES
            ) ?: return@withContext null

            val fileName = "${partnerId}_${System.currentTimeMillis()}_remote.jpg"
            val baseUrl = api.uploadWallpaper(fileName, bytes)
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

    /**
     * Applies a bitmap directly to the home and lock screen of this device. Returns true only
     * when [WallpaperManager.setBitmap] completed without throwing.
     */
    fun applyBitmapLocally(bitmap: Bitmap): Boolean = runCatching {
        val wm = WallpaperManager.getInstance(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                wm.setBitmap(
                    bitmap,
                    null,
                    true,
                    WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
                )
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

    /** Decodes a JPEG/PNG byte array capped at [MAX_WALLPAPER_WIDTH] x [MAX_WALLPAPER_HEIGHT]. */
    private fun decodeDownsampled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null

        var sampleSize = 1
        while (width / sampleSize > MAX_WALLPAPER_WIDTH ||
            height / sampleSize > MAX_WALLPAPER_HEIGHT
        ) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()
    }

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

    private companion object {
        val APPLY_MUTEX = Mutex()
        const val MAX_WALLPAPER_WIDTH = 1440
        const val MAX_WALLPAPER_HEIGHT = 3200
        const val MAX_PUSH_WIDTH = 1280
        const val PUSH_QUALITY = 85
        const val MAX_PUSH_BYTES = 3 * 1024 * 1024
    }
}
