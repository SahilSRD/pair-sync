package com.pairsync.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.pairsync.app.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * In-app updater backed by the latest GitHub Release.
 *
 * The release JSON is fetched with Ktor, the version tags are compared semantically and the APK
 * asset is streamed into `cacheDir/updates/update.apk` with download progress. Installation is
 * handed to the system package installer through a [FileProvider] URI.
 */
class InAppUpdateManager(private val context: Context) {

    data class UpdateInfo(
        val version: String,
        val tagName: String,
        val notes: String,
        val apkUrl: String,
        val apkSize: Long,
        val pageUrl: String
    )

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Returns the newest release when it is newer than [currentVersion], otherwise null.
     *
     * Network failures are propagated so the UI can distinguish "already up to date" from
     * "couldn't reach GitHub". The public API is rate limited per IP, so a lightweight Atom
     * feed fallback keeps update discovery working after the hourly API quota is exhausted.
     */
    suspend fun checkForUpdate(currentVersion: String = BuildConfig.VERSION_NAME): UpdateInfo? =
        withContext(Dispatchers.IO) {
            val release = runCatching { fetchLatestRelease() }.getOrNull()
            val info = if (release != null) infoFromApi(release) else infoFromAtomFeed()

            val latest = info.version.removePrefix("v").trim()
            if (latest.isBlank() || !isNewer(latest, currentVersion)) return@withContext null
            info
        }

    private fun infoFromApi(release: GitHubRelease): UpdateInfo {
        val latest = release.tag_name.removePrefix("v").trim()
        val assets = release.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        val apk = assets.firstOrNull { it.name.contains(latest, ignoreCase = true) }
            ?: assets.firstOrNull()
        return UpdateInfo(
            version = latest.ifBlank { release.tag_name },
            tagName = release.tag_name,
            notes = release.body.orEmpty().trim(),
            apkUrl = apk?.browser_download_url ?: apkUrlForTag(release.tag_name),
            apkSize = apk?.size ?: 0L,
            pageUrl = release.html_url.orEmpty()
        )
    }

    /**
     * Reads the newest tag from the repository's releases Atom feed. The feed is plain XML, is
     * not subject to the REST rate limit, and the release workflow always uploads an asset named
     * `PairSync-<tag>.apk`, so the APK URL is deterministic.
     */
    private suspend fun infoFromAtomFeed(): UpdateInfo {
        val response = client.get(ATOM_FEED_URL) {
            header("User-Agent", "PairSync-Android/${BuildConfig.VERSION_NAME}")
        }
        if (!response.status.isSuccess()) {
            error("release feed request failed: ${response.status}")
        }
        val body = response.bodyAsText()
        val tag = Regex("""releases/tag/([A-Za-z0-9._-]+)""")
            .find(body)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?: error("release feed contains no tag")
        return UpdateInfo(
            version = tag.removePrefix("v").ifBlank { tag },
            tagName = tag,
            notes = "",
            apkUrl = apkUrlForTag(tag),
            apkSize = 0L,
            pageUrl = "https://github.com/$REPO/releases/tag/$tag"
        )
    }

    private fun apkUrlForTag(tag: String): String {
        val version = tag.removePrefix("v").ifBlank { tag }
        return "https://github.com/$REPO/releases/download/$tag/PairSync-v$version.apk"
    }

    private suspend fun fetchLatestRelease(): GitHubRelease {
        val response = client.get(LATEST_RELEASE_URL) {
            header("Accept", "application/vnd.github+json")
            header("User-Agent", "PairSync-Android/${BuildConfig.VERSION_NAME}")
        }
        if (!response.status.isSuccess()) {
            error("GitHub release request failed: ${response.status}")
        }
        return json.decodeFromString(GitHubRelease.serializer(), response.bodyAsText())
    }

    /**
     * Downloads the APK into `cacheDir/updates/update.apk`.
     * [onProgress] receives 0..100, or -1 when the server sends no content length.
     */
    suspend fun downloadUpdate(
        info: UpdateInfo,
        onProgress: (Int) -> Unit = {}
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "update.apk")
        val temp = File(dir, "update.apk.part")
        temp.delete()

        runCatching {
            client.prepareGet(info.apkUrl) {
                header("User-Agent", "PairSync-Android/${BuildConfig.VERSION_NAME}")
            }.execute { response ->
                if (!response.status.isSuccess()) error("APK download failed: ${response.status}")
                val total = response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: info.apkSize
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(64 * 1024)
                var downloaded = 0L

                FileOutputStream(temp).use { output ->
                    while (true) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val percent = if (total > 0) {
                            ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                        onProgress(percent)
                    }
                    output.flush()
                }
            }
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            onProgress(100)
            target
        }.onFailure { error ->
            Log.w(TAG, "downloadUpdate failed", error)
            temp.delete()
        }.getOrNull()
    }

    /** True when the app may launch the package installer on this device. */
    fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    /** Opens the system "install unknown apps" screen for PairSync. */
    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Launches the system installer for the downloaded APK. */
    fun install(file: File): Boolean {
        if (!canInstallPackages()) {
            openInstallPermissionSettings()
            return false
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /** Semantic version comparison, ignoring suffixes such as `-debug`. */
    private fun isNewer(latest: String, current: String): Boolean {
        val left = numbers(latest)
        val right = numbers(current)
        if (left.isEmpty() || right.isEmpty()) return latest != current
        for (index in 0 until maxOf(left.size, right.size)) {
            val a = left.getOrElse(index) { 0 }
            val b = right.getOrElse(index) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun numbers(version: String): List<Int> =
        Regex("(\\d+)").findAll(version).mapNotNull { it.value.toIntOrNull() }.toList()

    @Serializable
    private data class GitHubRelease(
        val tag_name: String = "",
        val name: String? = null,
        val body: String? = null,
        val html_url: String? = null,
        val assets: List<GitHubAsset> = emptyList()
    )

    @Serializable
    private data class GitHubAsset(
        val name: String = "",
        @SerialName("browser_download_url") val browser_download_url: String = "",
        val size: Long = 0L
    )

    private companion object {
        const val TAG = "InAppUpdate"
        const val REPO = "SahilSRD/pair-sync"
        const val LATEST_RELEASE_URL =
            "https://api.github.com/repos/$REPO/releases/latest"
        const val ATOM_FEED_URL = "https://github.com/$REPO/releases.atom"
        val client = HttpClient(Android) {
            engine {
                connectTimeout = 10_000
                socketTimeout = 20_000
            }
        }
    }
}
