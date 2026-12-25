package com.pairsync.app.service

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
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
    private val uploadMutex: Mutex get() = UPLOAD_MUTEX

    /**
     * Reads the current system wallpaper, compresses it and publishes it to Supabase Storage.
     * Returns true when a new wallpaper was uploaded.
     *
     * The live wallpaper sync is hash based: the same image is never uploaded twice.
     */
    suspend fun captureAndUploadOwnWallpaper(): Boolean = withContext(Dispatchers.IO) {
        val pairCode = preferences.pairCode ?: return@withContext false
        syncOwnCurrentWallpaperIfChanged(context, preferences.userId, pairCode)
    }

    /**
     * Uploads the wallpaper currently shown on this device whenever it actually changed.
     *
     * The wallpaper is read through [WallpaperManager.getWallpaperFile] first and only falls back
     * to [WallpaperManager.getDrawable]; both reads are guarded because protected wallpapers throw
     * a [SecurityException]. The bitmap is scaled down to 1080x2400 and hashed. When the hash
     * differs from `last_uploaded_own_wallpaper_hash` the JPEG is uploaded to
     * `wallpapers/<userId>_<timestamp>.jpg` and the own `device_status.current_wallpaper_url` is
     * patched, so the partner sees the live wallpaper straight away.
     */
    suspend fun syncOwnCurrentWallpaperIfChanged(
        context: Context,
        userId: String,
        pairCode: String
    ): Boolean = uploadMutex.withLock {
        if (userId.isBlank() || pairCode.isBlank()) return@withLock false

        val source = readCurrentWallpaper(context) ?: return@withLock false
        val bitmap = scaleToFit(source, MAX_OWN_WALLPAPER_WIDTH, MAX_OWN_WALLPAPER_HEIGHT)

        val bytes = ImageCompressor.compressToJpeg(
            bitmap,
            maxWidth = MAX_OWN_WALLPAPER_WIDTH,
            baseQuality = OWN_WALLPAPER_QUALITY,
            maxBytes = MAX_OWN_WALLPAPER_BYTES
        ) ?: return@withLock false

        val hash = ImageCompressor.hash(bytes)
        if (hash == preferences.lastUploadedOwnWallpaperHash) return@withLock false

        val fileName = "${userId}_${System.currentTimeMillis()}.jpg"
        val baseUrl = api.uploadWallpaper(fileName, bytes)
        val url = "$baseUrl?t=${System.currentTimeMillis()}"

        val published = publishOwnWallpaperUrl(url, pairCode)
        if (!published) return@withLock false

        preferences.setLastUploadedOwnWallpaperHash(hash)
        preferences.setLastAppliedWallpaperUrl(url)
        preferences.setLastAppliedRemoteWallpaper(url, ImageCompressor.signature(bitmap))
        true
    }

    /** Outcome of [setOwnWallpaperAndPublish]. */
    data class OwnWallpaperResult(val appliedLocally: Boolean, val url: String?)

    /**
     * Applies [bitmap] to this device's home/lock screen and immediately publishes the exact same
     * JPEG to Supabase, so "Set My Wallpaper" shows the identical image on the partner's app on
     * every Android version.
     */
    suspend fun setOwnWallpaperAndPublish(bitmap: Bitmap): OwnWallpaperResult = uploadMutex.withLock {
        val scaled = scaleToFit(bitmap, MAX_OWN_WALLPAPER_WIDTH, MAX_OWN_WALLPAPER_HEIGHT)
        val applied = applyBitmapLocally(scaled)

        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() }
            ?: return@withLock OwnWallpaperResult(applied, null)

        val bytes = ImageCompressor.compressToJpeg(
            scaled,
            maxWidth = MAX_OWN_WALLPAPER_WIDTH,
            baseQuality = OWN_WALLPAPER_QUALITY,
            maxBytes = MAX_OWN_WALLPAPER_BYTES
        ) ?: return@withLock OwnWallpaperResult(applied, null)

        val fileName = "${preferences.userId}_${System.currentTimeMillis()}.jpg"
        val baseUrl = runCatching { api.uploadWallpaper(fileName, bytes) }.getOrNull()
            ?: return@withLock OwnWallpaperResult(applied, null)
        val url = "$baseUrl?t=${System.currentTimeMillis()}"

        val published = publishOwnWallpaperUrl(url, pairCode)
        if (!published) return@withLock OwnWallpaperResult(applied, null)

        preferences.setLastUploadedOwnWallpaperHash(ImageCompressor.hash(bytes))
        preferences.setLastAppliedWallpaperUrl(url)
        preferences.setLastAppliedRemoteWallpaper(url, ImageCompressor.signature(scaled))
        OwnWallpaperResult(applied, url)
    }

    /**
     * Applies a remote wallpaper URL pushed by the partner (`_remote.jpg` only).
     */
    suspend fun applyRemoteWallpaper(url: String): Boolean = applyRemoteUrl(url)

    /**
     * Applies a remote wallpaper from a [DeviceStatusRow] (the local device row) if it was pushed
     * by the partner and differs from the last applied URL.
     */
    suspend fun applyRemoteWallpaperFromRow(row: DeviceStatusRow?): Boolean =
        applyRemoteUrl(row?.current_wallpaper_url.orEmpty())

    /** Downloads, downsamples and applies [url], persisting it only after `setBitmap` succeeds. */
    private suspend fun applyRemoteUrl(url: String): Boolean = applyMutex.withLock {
        if (url.isBlank()) return@withLock false
        if (!url.contains(Constants.REMOTE_WALLPAPER_SUFFIX)) return@withLock false
        if (!preferences.allowRemoteWallpaperControl) return@withLock false
        if (url == preferences.lastAppliedWallpaperUrl) return@withLock false

        return withContext(Dispatchers.IO) {
            val bytes = api.downloadBytes(url) ?: return@withContext false
            val bitmap = decodeDownsampled(bytes) ?: return@withContext false

            val applied = applyBitmapLocally(bitmap)
            if (applied) {
                preferences.setLastAppliedWallpaperUrl(url)
                preferences.setLastAppliedRemoteWallpaper(url, ImageCompressor.signature(bitmap))
                if (!preferences.mutedNotifications) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context.applicationContext,
                            "Partner updated your wallpaper",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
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

    /**
     * Reads the wallpaper actually shown on the home screen.
     *
     * [WallpaperManager.getWallpaperFile] is preferred because it returns the raw system
     * wallpaper and works on OEM skins where [WallpaperManager.getDrawable] is restricted. Live
     * wallpapers have no file, so the drawable is decoded as a fallback. A denied read is logged
     * and surfaced as a short diagnostic instead of failing silently.
     */
    @SuppressLint("MissingPermission")
    private fun readCurrentWallpaper(context: Context): Bitmap? {
        val manager = WallpaperManager.getInstance(context)

        val fromFile = try {
            decodeWallpaperFile(manager)
        } catch (error: SecurityException) {
            reportWallpaperReadFailure("getWallpaperFile denied", error)
            null
        } catch (error: Exception) {
            Log.w(TAG, "getWallpaperFile failed", error)
            null
        }
        if (fromFile != null) return fromFile

        return try {
            val drawable = manager.drawable
                ?: return null
            ImageCompressor.drawableToBitmap(drawable, MAX_OWN_WALLPAPER_DIMENSION)
                ?: return null
        } catch (error: SecurityException) {
            reportWallpaperReadFailure("getDrawable denied", error)
            null
        } catch (error: Exception) {
            Log.w(TAG, "getDrawable failed", error)
            null
        }
    }

    /** Decodes the raw system wallpaper file with a bounds pass so it is never fully inflated. */
    private fun decodeWallpaperFile(manager: WallpaperManager): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        manager.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use { descriptor ->
            BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, MAX_OWN_WALLPAPER_DIMENSION)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return manager.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use { descriptor ->
            BitmapFactory.decodeFileDescriptor(descriptor.fileDescriptor, null, options)
        }
    }

    /** Logs and briefly surfaces a denied wallpaper read so the user can grant the permission. */
    private fun reportWallpaperReadFailure(message: String, error: Throwable) {
        Log.w(TAG, message, error)
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(
                context.applicationContext,
                "Wallpaper access blocked - allow Photos or All Files Access",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** Scales down a bitmap so it fits into [maxWidth] x [maxHeight] without upscaling. */
    private fun sampleSizeFor(width: Int, height: Int, maxDimension: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= maxDimension || height / (sample * 2) >= maxDimension) {
            sample *= 2
        }
        return sample
    }

    private fun scaleToFit(source: Bitmap, maxWidth: Int, maxHeight: Int): Bitmap {
        if (source.width <= maxWidth && source.height <= maxHeight) return source
        val ratio = minOf(
            maxWidth.toFloat() / source.width.toFloat(),
            maxHeight.toFloat() / source.height.toFloat()
        )
        val width = (source.width * ratio).toInt().coerceAtLeast(1)
        val height = (source.height * ratio).toInt().coerceAtLeast(1)
        return runCatching { Bitmap.createScaledBitmap(source, width, height, true) }
            .getOrDefault(source)
    }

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
    private suspend fun publishOwnWallpaperUrl(url: String, pairCode: String): Boolean {
        val updated = runCatching { api.updateWallpaperUrl(preferences.userId, url) }.getOrDefault(false)
        if (updated) return true

        val existing = runCatching { api.fetchDeviceStatusStrict(preferences.userId) }
        if (existing.isFailure) return false

        val battery = UsageStatsCollector.readBattery(context)
        val row = existing.getOrNull()?.copy(
            pair_code = pairCode,
            current_wallpaper_url = url,
            battery_level = battery.level,
            is_charging = battery.charging,
            last_seen = Instant.now().toString()
        ) ?: DeviceStatusRow(
            user_id = preferences.userId,
            pair_code = pairCode,
            display_name = preferences.displayName,
            current_wallpaper_url = url,
            battery_level = battery.level,
            is_charging = battery.charging,
            app_usage_json = kotlinx.serialization.json.JsonArray(emptyList()),
            last_seen = Instant.now().toString()
        )
        return runCatching {
            api.upsertDeviceStatus(row)
            true
        }.getOrDefault(false)
    }

    private companion object {
        const val TAG = "WallpaperSync"
        val APPLY_MUTEX = Mutex()
        val UPLOAD_MUTEX = Mutex()
        const val MAX_WALLPAPER_WIDTH = 1440
        const val MAX_WALLPAPER_HEIGHT = 3200
        const val MAX_PUSH_WIDTH = 1280
        const val PUSH_QUALITY = 85
        const val MAX_PUSH_BYTES = 3 * 1024 * 1024
        const val MAX_OWN_WALLPAPER_WIDTH = 1080
        const val MAX_OWN_WALLPAPER_HEIGHT = 2400
        const val MAX_OWN_WALLPAPER_DIMENSION = 2400
        const val OWN_WALLPAPER_QUALITY = 80
        const val MAX_OWN_WALLPAPER_BYTES = 4 * 1024 * 1024
    }
}
