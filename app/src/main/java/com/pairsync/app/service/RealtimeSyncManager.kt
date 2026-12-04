package com.pairsync.app.service

import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.DeviceStatusEntity
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.util.Constants
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.decodeRecordOrNull
import io.github.jan.supabase.realtime.postgresChangeFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Subscribes to realtime changes of the local `device_status` row so wallpapers pushed by the
 * partner are applied without delay.
 */
class RealtimeSyncManager(
    private val preferences: AppPreferences,
    private val onRemoteWallpaper: suspend (String) -> Unit
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var channel: RealtimeChannel? = null

    /** Starts listening for remote wallpaper changes. */
    fun start() {
        if (channel != null) return
        val client = SupabaseProvider.clientOrNull() ?: return
        val userId = preferences.userId
        val newChannel = client.channel("pairsync-device-status-$userId")
        channel = newChannel

        scope.launch {
            runCatching { newChannel.subscribe() }
            runCatching {
                newChannel.postgresChangeFlow<PostgresAction.Update>(schema = "public") {
                    table = Constants.TABLE_DEVICE_STATUS
                    filter("user_id", FilterOperator.EQ, userId)
                }.collect { action ->
                    val record = action.decodeRecordOrNull<DeviceStatusEntity>() ?: return@collect
                    val url = record.currentWallpaperUrl ?: return@collect
                    if (!url.contains(Constants.REMOTE_WALLPAPER_SUFFIX)) return@collect
                    if (url == preferences.settings.value.lastAppliedRemoteWallpaperUrl) return@collect
                    onRemoteWallpaper(url)
                }
            }
        }
    }

    /** Stops listening and releases the realtime channel. */
    fun stop() {
        channel = null
        scope.cancel()
    }
}
