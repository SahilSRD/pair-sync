package com.pairsync.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Bitmap helpers used by the wallpaper pipeline: downscaling, JPEG compression with a hard
 * byte budget, URI decoding with EXIF rotation and a cheap perceptual signature used to avoid
 * re-uploading a wallpaper that was just applied from a partner.
 */
object ImageCompressor {

    /**
     * Converts a [Drawable] into a [Bitmap]. Drawables that already wrap a bitmap are copied so
     * the original bitmap is never recycled by the wallpaper manager.
     */
    fun drawableToBitmap(drawable: Drawable?, maxDimension: Int = 2048): Bitmap? {
        if (drawable == null) return null
        if (drawable is BitmapDrawable) {
            val source = drawable.bitmap ?: return null
            return scaleDown(source, maxDimension)
        }
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxDimension
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxDimension
        val scale = maxDimension.toFloat() / max(width, height).toFloat()
        val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
        return runCatching {
            val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, targetWidth, targetHeight)
            drawable.draw(canvas)
            bitmap
        }.getOrNull()
    }

    /**
     * Decodes an image URI, honouring the device EXIF orientation.
     */
    fun decodeUri(context: Context, uri: Uri, maxDimension: Int = 2048): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull() ?: return null

        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)

        val oriented = if (rotation != 0f) rotate(decoded, rotation) else decoded
        return scaleDown(oriented, maxDimension)
    }

    /**
     * Compresses a bitmap into a JPEG that is at most [maxBytes] large and no wider than
     * [maxWidth]. The quality is reduced progressively before the image is scaled down further.
     */
    fun compressToJpeg(
        bitmap: Bitmap,
        maxWidth: Int = Constants.MAX_WALLPAPER_WIDTH,
        baseQuality: Int = Constants.WALLPAPER_JPEG_QUALITY,
        maxBytes: Int = Constants.MAX_WALLPAPER_BYTES
    ): ByteArray? {
        var working = scaleDown(bitmap, maxWidth)
        var quality = baseQuality
        var scaleFactor = 1f

        repeat(6) {
            val bytes = encode(working, quality) ?: return null
            if (bytes.size <= maxBytes) return bytes

            if (quality > 45) {
                quality -= 15
            } else {
                scaleFactor *= 0.85f
                quality = maxOf(35, quality - 5)
                val newWidth = (working.width * scaleFactor).roundToInt().coerceAtLeast(160)
                val newHeight = (working.height * scaleFactor).roundToInt().coerceAtLeast(160)
                working = scaleDown(working, newWidth)
            }
        }

        return encode(working, quality)?.takeIf { it.size <= maxBytes }
    }

    /**
     * A cheap perceptual signature (16x16 luminance grid). Two wallpapers with the same
     * signature are considered visually identical.
     */
    fun signature(bitmap: Bitmap): String {
        val size = 16
        val scaled = Bitmap.createScaledBitmap(bitmap, size, size, true)
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        val digest = MessageDigest.getInstance("SHA-256")
        pixels.forEach { pixel ->
            val luminance = (pixel shr 16 and 0xFF) * 77 +
                (pixel shr 8 and 0xFF) * 150 +
                (pixel and 0xFF) * 29
            digest.update(((luminance shr 8) and 0xFF).toByte())
        }
        return digest.digest().take(8).joinToString("") { "%02x".format(it) }
    }

    /** SHA-256 of raw bytes, used for de-duplicating activity entries. */
    fun hash(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArray? = runCatching {
        ByteArrayOutputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            stream.toByteArray()
        }
    }.getOrNull()

    private fun calculateSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sample = 1
        var currentWidth = width
        var currentHeight = height
        while (currentWidth / 2 >= maxDimension && currentHeight / 2 >= maxDimension) {
            currentWidth /= 2
            currentHeight /= 2
            sample *= 2
        }
        return sample
    }

    private fun scaleDown(source: Bitmap, maxWidth: Int): Bitmap {
        if (source.width <= maxWidth) return source
        val ratio = maxWidth.toFloat() / source.width.toFloat()
        val height = (source.height * ratio).roundToInt().coerceAtLeast(1)
        return runCatching { Bitmap.createScaledBitmap(source, maxWidth, height, true) }
            .getOrDefault(source)
    }

    private fun rotate(source: Bitmap, degrees: Float): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees) }
        return runCatching { Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true) }
            .getOrDefault(source)
    }
}
