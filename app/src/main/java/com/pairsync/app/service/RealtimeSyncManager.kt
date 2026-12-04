package com.pairsync.app.service

import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.util.Constants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Subscribes to realtime changes of the local `device_status` row so wallpapers pushed by the
 * partner are applied without delay.
 *
 * This implementation relies on the 60-second polling fallback in [SyncForegroundService] rather
 * than supabase-kt's Realtime WebSocket client, which uses runtime reflection and can trigger
 * `Unresolved class: interface java.util.List` on Android.
 */
class RealtimeSyncManager(
    private val preferences: AppPreferences,
    private val onRemoteWallpaper: suspend (String) -> Unit
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var active = false

    /** Starts listening for remote wallpaper changes (polling-based fallback). */
    fun start() {
        if (active) return
        active = true
        val api = SupabaseProvider.restOrNull() ?: return
        val userId = preferences.userId

        scope.launch {
            while (isActive && active) {
                delay(Constants.REMOTE_WALLPAPER_POLL_MS)
                runCatching {
                    val status = api.fetchDeviceStatus(userId)
                    val url = status?.current_wallpaper_url ?: return@runCatching
                    if (!url.contains(Constants.REMOTE_WALLPAPER_SUFFIX)) return@runCatching
                    if (url == preferences.settings.value.lastAppliedRemoteWallpaperUrl) return@runCatching
                    onRemoteWallpaper(url)
                }
            }
        }
    }

    /** Stops listening and releases resources. */
    fun stop() {
        active = false
        scope.cancel()
    }
}
