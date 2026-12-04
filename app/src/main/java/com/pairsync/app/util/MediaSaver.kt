package com.pairsync.app.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Saves wallpapers into the device gallery. */
object MediaSaver {

    /** Writes the JPEG bytes into `Pictures/PairSync` and returns the resulting uri. */
    suspend fun saveToGallery(context: Context, bytes: ByteArray, displayName: String): Uri? =
        withContext(Dispatchers.IO) {
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "$safeName.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/PairSync")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = runCatching {
                    resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                }.getOrNull() ?: return@withContext null

                runCatching {
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }.onFailure {
                    runCatching { resolver.delete(uri, null, null) }
                    return@withContext null
                }
                uri
            } else {
                // Android 9 and below need a runtime storage permission for the public gallery,
                // therefore the file is written into the app specific picture directory and
                // registered with the media scanner.
                val directory = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                    ?: File(context.filesDir, "PairSync")
                if (!directory.exists()) directory.mkdirs()
                val file = File(directory, "$safeName.jpg")
                runCatching {
                    file.outputStream().use { it.write(bytes) }
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
                }.getOrNull()
                Uri.fromFile(file)
            }
        }
}
