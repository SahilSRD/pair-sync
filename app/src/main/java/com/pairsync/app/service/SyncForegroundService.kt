package com.pairsync.app.service

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.util.Log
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
 * Persistent foreground service that keeps PairSync's background sync pipeline alive:
 * presence heartbeats, usage/battery collection, wallpaper sync, call/SMS reconciliation,
 * durable offline-queue draining, and connectivity-recovery flushing.
 */
class SyncForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var preferences: AppPreferences
    private var api: com.pairsync.app.data.remote.SupabaseRestApi? = null
    private var wallpaperSync: WallpaperSyncManager? = null
    private var callLogObserver: CallLogObserver? = null
    private var smsObserver: SmsContentObserver? = null
    private var wallpaperReceiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        preferences = AppPreferences(this)
        NotificationHelper.ensureChannels(this)
        promoteToForeground()

        registerWallpaperReceiver()
        registerNetworkCallback()

        val rest = SupabaseProvider.restOrNull() ?: return
        api = rest
        wallpaperSync = WallpaperSyncManager(this, rest, preferences)

        registerObservers()
        startLoops()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REFRESH_NOTIFICATION -> promoteToForeground()
            ACTION_SYNC_NOW -> scope.launch { runImmediateSync() }
        }
        return START_STICKY
    }

    /** Android 15 enforces a 6h/24h quota on `dataSync` foreground services. Stop cleanly. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached (type=$fgsType); stopping cleanly")
        stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        callLogObserver?.stop()
        smsObserver?.stop()
        unregisterWallpaperReceiver()
        unregisterNetworkCallback()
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
        runCatching {
            ServiceCompat.startForeground(this, Constants.FOREGROUND_NOTIFICATION_ID, notification, type)
        }.onFailure { error ->
            Log.w(TAG, "startForeground failed", error)
        }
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
        callLogObserver = CallLogObserver(this) { _, _, _, _ ->
            scope.launch { runCatching { ActivityHistorySyncer.sync(this@SyncForegroundService) } }
        }.also { it.start() }

        smsObserver = SmsContentObserver(this) { _, _, _ ->
            scope.launch { runCatching { ActivityHistorySyncer.sync(this@SyncForegroundService) } }
        }.also { it.start() }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch {
                    ActivityQueueFlusher.flushActivities(this@SyncForegroundService)
                    ActivityQueueFlusher.flushLetterDeletes(this@SyncForegroundService)
                }
            }
        }
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        }.onFailure { error ->
            Log.w(TAG, "Could not register network callback", error)
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching { cm.unregisterNetworkCallback(callback) }
    }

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
        // Reconcile calls/SMS locally and flush queued notifications, calls, SMS, and deletes.
        scope.launch {
            while (isActive) {
                runCatching { ActivityHistorySyncer.sync(this@SyncForegroundService) }
                delay(ACTIVITY_SYNC_INTERVAL_MS)
            }
        }
        // Single authoritative background remote-wallpaper poll (no duplicate RealtimeSyncManager).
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
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return
        val updated = runCatching {
            rest.updateLastSeen(preferences.userId, Instant.now().toString())
        }.getOrDefault(false)
        if (!updated) {
            UsageStatsCollector.collectAndUpload(this, rest, preferences)
        }
    }

    private suspend fun collectUsage() {
        val rest = api ?: return
        if (preferences.pairCode.isNullOrBlank()) return
        UsageStatsCollector.collectAndUpload(this, rest, preferences)
    }

    /** Polls the local device row for a wallpaper pushed by the partner (`_remote.jpg` only). */
    private suspend fun pollRemoteWallpaper() {
        val rest = api ?: return
        val manager = wallpaperSync ?: return
        if (preferences.pairCode.isNullOrBlank()) return
        if (!preferences.allowRemoteWallpaperControl) return

        val myStatus = runCatching { rest.fetchDeviceStatus(preferences.userId) }.getOrNull() ?: return
        val url = myStatus.current_wallpaper_url ?: return
        if (!url.contains(Constants.REMOTE_WALLPAPER_SUFFIX)) return
        if (url == preferences.lastAppliedWallpaperUrl) return

        runCatching { manager.applyRemoteWallpaperFromRow(myStatus) }
    }

    companion object {
        private const val TAG = "SyncForegroundService"
        const val ACTION_REFRESH_NOTIFICATION = "com.pairsync.app.action.REFRESH_NOTIFICATION"
        const val ACTION_SYNC_NOW = "com.pairsync.app.action.SYNC_NOW"
        private const val PRESENCE_INTERVAL_MS = 2L * 60L * 1000L
        private const val REMOTE_WALLPAPER_POLL_MS = Constants.REMOTE_WALLPAPER_POLL_MS
        private const val ACTIVITY_SYNC_INTERVAL_MS = 10L * 1000L

        /** Starts (or refreshes) the foreground service. */
        fun start(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java)
            runCatching { context.startForegroundService(intent) }
                .onFailure { error -> Log.w(TAG, "Unable to start foreground service", error) }
        }

        /** Re-posts the foreground notification, e.g. after the mute switch changed. */
        fun refreshNotification(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java)
                .setAction(ACTION_REFRESH_NOTIFICATION)
            runCatching { context.startService(intent) }
                .onFailure { error -> Log.w(TAG, "Unable to refresh foreground notification", error) }
        }

        /** Triggers an immediate synchronisation round. */
        fun syncNow(context: Context) {
            val intent = Intent(context, SyncForegroundService::class.java)
                .setAction(ACTION_SYNC_NOW)
            runCatching { context.startService(intent) }
                .onFailure { error -> Log.w(TAG, "Unable to signal syncNow", error) }
        }
    }
}
