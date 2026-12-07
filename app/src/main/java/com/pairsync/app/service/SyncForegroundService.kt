package com.pairsync.app.service

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pairsync.app.R
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.util.Constants
import com.pairsync.app.util.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Persistent foreground service that keeps the PairSync pipeline alive: presence heartbeats,
 * usage/battery collection, wallpaper synchronisation, the realtime subscription and the
 * activity observers.
 *
 * All Supabase access goes through [SupabaseProvider.rest], which uses direct Ktor REST calls
 * with compile-time kotlinx.serialization serializers — zero runtime reflection.
 */
class SyncForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var preferences: AppPreferences
    private var api: com.pairsync.app.data.remote.SupabaseRestApi? = null
    private var wallpaperSync: WallpaperSyncManager? = null
    private var realtimeSync: RealtimeSyncManager? = null
    private var callLogObserver: CallLogObserver? = null
    private var smsObserver: SmsContentObserver? = null
    private var wallpaperReceiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        NotificationHelper.ensureChannels(this)
        promoteToForeground()

        // Registered before the Supabase check so a wallpaper change is still observed when the
        // remote client is created lazily later on.
        registerWallpaperReceiver()

        val rest = SupabaseProvider.restOrNull() ?: return
        api = rest
        wallpaperSync = WallpaperSyncManager(this, rest, preferences)

        registerObservers()
        realtimeSync = RealtimeSyncManager(preferences) { url -> applyRemoteWallpaper(url) }
            .also { it.start() }
        startLoops()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REFRESH_NOTIFICATION -> promoteToForeground()
            ACTION_SYNC_NOW -> scope.launch { runImmediateSync() }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        callLogObserver?.stop()
        smsObserver?.stop()
        unregisterWallpaperReceiver()
        realtimeSync?.stop()
        scope.cancel()
        super.onDestroy()
    }

    /* ------------------------------------------------------------------ internals */

    private fun promoteToForeground() {
        val notification = buildNotification()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        runCatching { ServiceCompat.startForeground(this, Constants.FOREGROUND_NOTIFICATION_ID, notification, type) }
    }

    private fun buildNotification(): Notification {
        val muted = preferences.mutedNotifications
        return NotificationCompat.Builder(this, NotificationHelper.channelId(muted))
            .setSmallIcon(R.drawable.ic_stat_pairsync)
            .setContentTitle(getString(R.string.foreground_notification_title))
            .setContentText(getString(R.string.foreground_notification_text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun registerObservers() {
        // Both providers are reconciled through ActivityHistorySyncer, which tracks row ids.
        // The observers only wake the reconciliation up, so live inserts and the 15 second
        // sweep can never publish the same row twice.
        callLogObserver = CallLogObserver(this) { _, _, _, _ ->
            scope.launch { runCatching { ActivityHistorySyncer.sync(this@SyncForegroundService) } }
        }.also { it.start() }

        smsObserver = SmsContentObserver(this) { _, _, _ ->
            scope.launch { runCatching { ActivityHistorySyncer.sync(this@SyncForegroundService) } }
        }.also { it.start() }
    }

    /**
     * `ACTION_WALLPAPER_CHANGED` is an implicit broadcast, so it cannot be declared in the
     * manifest on Android 8+; it is registered dynamically instead. Whenever the user changes the
     * wallpaper the new image is published to the pair straight away.
     */
    private fun registerWallpaperReceiver() {
        if (wallpaperReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                scope.launch { runCatching { syncOwnWallpaper() } }
            }
        }
        wallpaperReceiver = receiver
        runCatching {
            ContextCompat.registerReceiver(
                this,
                receiver,
                IntentFilter(Intent.ACTION_WALLPAPER_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
        }
    }

    private fun unregisterWallpaperReceiver() {
        val receiver = wallpaperReceiver ?: return
        wallpaperReceiver = null
        runCatching { unregisterReceiver(receiver) }
    }

    /** Uploads the live wallpaper of this device when it changed. */
    private suspend fun syncOwnWallpaper() {
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return
        val manager = wallpaperSync ?: run {
            val rest = api ?: SupabaseProvider.restOrNull() ?: return
            WallpaperSyncManager(this, rest, preferences).also { wallpaperSync = it }
        }
        runCatching {
            manager.syncOwnCurrentWallpaperIfChanged(this, preferences.userId, pairCode)
        }
    }

    private fun startLoops() {
        scope.launch {
            while (isActive) {
                runCatching { heartbeat() }
                delay(PRESENCE_INTERVAL_MS)
            }
        }
        scope.launch {
            while (isActive) {
                runCatching { collectUsage() }
                delay(Constants.USAGE_SYNC_INTERVAL_MS)
            }
        }
        scope.launch {
            while (isActive) {
                runCatching { wallpaperSync?.captureAndUploadOwnWallpaper() }
                delay(Constants.WALLPAPER_SYNC_INTERVAL_MS)
            }
        }
        // Row-id reconciliation: never miss a call or SMS, even if a broadcast was dropped.
        scope.launch {
            while (isActive) {
                runCatching { ActivityHistorySyncer.sync(this@SyncForegroundService) }
                delay(ACTIVITY_SYNC_INTERVAL_MS)
            }
        }
        scope.launch {
            while (isActive) {
                runCatching { pollRemoteWallpaper() }
                delay(REMOTE_WALLPAPER_POLL_MS)
            }
        }
    }

    private suspend fun runImmediateSync() {
        heartbeat()
        collectUsage()
        wallpaperSync?.captureAndUploadOwnWallpaper()
        ActivityHistorySyncer.sync(this)
    }

    private suspend fun heartbeat() {
        val rest = api ?: return
        val pairCode = preferences.pairCode ?: return
        runCatching { rest.updateLastSeen(preferences.userId, Instant.now().toString()) }
    }

    private suspend fun collectUsage() {
        val rest = api ?: return
        if (preferences.pairCode == null) return
        UsageStatsCollector.collectAndUpload(this, rest, preferences)
    }

    /** Polls the local device row for a wallpaper pushed by the partner. */
    private suspend fun pollRemoteWallpaper() {
        val rest = api ?: return
        val manager = wallpaperSync ?: return
        if (!preferences.allowRemoteWallpaperControl) return

        val myStatus = runCatching { rest.fetchDeviceStatus(preferences.userId) }.getOrNull() ?: return
        val url = myStatus.current_wallpaper_url
        if (url.isNullOrBlank()) return
        if (url == preferences.lastAppliedWallpaperUrl) return

        runCatching { manager.applyRemoteWallpaperFromRow(myStatus) }
    }

    private suspend fun applyRemoteWallpaper(url: String) {
        wallpaperSync?.applyRemoteWallpaper(url)
    }

    companion object {
        const val ACTION_REFRESH_NOTIFICATION = "com.pairsync.app.action.REFRESH_NOTIFICATION"
        const val ACTION_SYNC_NOW = "com.pairsync.app.action.SYNC_NOW"
        private const val PRESENCE_INTERVAL_MS = 2L * 60L * 1000L
        private const val REMOTE_WALLPAPER_POLL_MS = 60L * 1000L
        private const val ACTIVITY_SYNC_INTERVAL_MS = 10L * 1000L

        /** Starts (or refreshes) the foreground service. */
        fun start(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java)
            runCatching { context.startForegroundService(intent) }
        }

        /** Re-posts the foreground notification, e.g. after the mute switch changed. */
        fun refreshNotification(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java).setAction(ACTION_REFRESH_NOTIFICATION)
            runCatching { context.startService(intent) }
        }

        /** Triggers an immediate synchronisation round. */
        fun syncNow(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java).setAction(ACTION_SYNC_NOW)
            runCatching { context.startService(intent) }
        }
    }
}
