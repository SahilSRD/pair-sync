package com.pairsync.app.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.pairsync.app.data.model.ActivityType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Everything PairSync stores locally in plain (non sensitive) preferences. */
data class SharingSettings(
    val displayName: String = "",
    val pairCode: String? = null,
    val mutedNotifications: Boolean = false,
    val shareNotifications: Boolean = true,
    val shareCalls: Boolean = true,
    val shareSms: Boolean = true,
    val shareAppUsage: Boolean = true,
    val allowRemoteWallpaperControl: Boolean = true,
    val lastAppliedRemoteWallpaperUrl: String? = null,
    val lastAppliedRemoteSignature: String? = null
)

/**
 * Local persistence for the device identity, pairing state and the granular sharing switches.
 */
class AppPreferences(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<SharingSettings> = _settings.asStateFlow()

    /** Stable, anonymous identifier of this device. Created once on first launch. */
    val userId: String by lazy {
        prefs.getString(KEY_USER_ID, null) ?: UUID.randomUUID().toString().also { generated ->
            prefs.edit().putString(KEY_USER_ID, generated).apply()
        }
    }

    /** Convenience accessors for the most frequently read values. */
    val displayName: String get() = _settings.value.displayName
    val pairCode: String? get() = _settings.value.pairCode
    val mutedNotifications: Boolean get() = _settings.value.mutedNotifications
    val allowRemoteWallpaperControl: Boolean get() = _settings.value.allowRemoteWallpaperControl

    /**
     * Raw sharing switches read straight from SharedPreferences with a `true` default, so
     * background services (notification listener, call/SMS receiver, foreground service) always
     * see the same values as the UI even when their [SharingSettings] snapshot is stale.
     */
    val shareNotifications: Boolean get() = prefs.getBoolean(KEY_SHARE_NOTIFICATIONS, true)
    val shareCalls: Boolean get() = prefs.getBoolean(KEY_SHARE_CALLS, true)
    val shareSms: Boolean get() = prefs.getBoolean(KEY_SHARE_SMS, true)

    /**
     * URL of the last wallpaper that was successfully applied from the partner. Stored under the
     * literal key `last_applied_wallpaper_url` so background workers can compare it cheaply.
     */
    val lastAppliedWallpaperUrl: String
        get() = prefs.getString(KEY_LAST_APPLIED_WALLPAPER_URL, "").orEmpty()

    fun setLastAppliedWallpaperUrl(url: String) {
        prefs.edit { putString(KEY_LAST_APPLIED_WALLPAPER_URL, url) }
    }

    /**
     * SHA-256 hash of the last wallpaper this device uploaded. Used to detect a real wallpaper
     * change without uploading the same image over and over.
     */
    val lastUploadedOwnWallpaperHash: String
        get() = prefs.getString(KEY_LAST_UPLOADED_OWN_HASH, "").orEmpty()

    fun setLastUploadedOwnWallpaperHash(hash: String) {
        prefs.edit { putString(KEY_LAST_UPLOADED_OWN_HASH, hash) }
    }

    /**
     * Highest `CallLog.Calls._ID` already pushed to the activity feed. `-1` means the initial
     * backfill has not run yet. IDs are monotonic on every OEM, unlike timestamps.
     */
    val lastSyncedCallId: Long
        get() = prefs.getLong(KEY_LAST_SYNCED_CALL_ID, -1L)

    fun setLastSyncedCallId(id: Long) {
        prefs.edit { putLong(KEY_LAST_SYNCED_CALL_ID, id) }
    }

    /** Highest `Telephony.Sms._ID` already pushed to the activity feed. */
    val lastSyncedSmsId: Long
        get() = prefs.getLong(KEY_LAST_SYNCED_SMS_ID, -1L)

    fun setLastSyncedSmsId(id: Long) {
        prefs.edit { putLong(KEY_LAST_SYNCED_SMS_ID, id) }
    }

    /** True when the given activity kind may be uploaded to the shared feed. */
    fun isSharingEnabled(type: ActivityType): Boolean = when (type) {
        ActivityType.NOTIFICATION -> shareNotifications
        ActivityType.CALL -> shareCalls
        ActivityType.SMS -> shareSms
    }

    /** True when app usage statistics may be uploaded. */
    fun isAppUsageSharingEnabled(): Boolean = _settings.value.shareAppUsage

    fun setDisplayName(value: String) {
        prefs.edit { putString(KEY_DISPLAY_NAME, value.trim()) }
        publish()
    }

    fun setPairCode(value: String?) {
        prefs.edit {
            if (value == null) remove(KEY_PAIR_CODE) else putString(KEY_PAIR_CODE, value)
        }
        publish()
    }

    fun setMutedNotifications(value: Boolean) {
        prefs.edit { putBoolean(KEY_MUTED_NOTIFICATIONS, value) }
        publish()
    }

    fun setShareNotifications(value: Boolean) {
        prefs.edit { putBoolean(KEY_SHARE_NOTIFICATIONS, value) }
        publish()
    }

    fun setShareCalls(value: Boolean) {
        prefs.edit { putBoolean(KEY_SHARE_CALLS, value) }
        publish()
    }

    fun setShareSms(value: Boolean) {
        prefs.edit { putBoolean(KEY_SHARE_SMS, value) }
        publish()
    }

    fun setShareAppUsage(value: Boolean) {
        prefs.edit { putBoolean(KEY_SHARE_APP_USAGE, value) }
        publish()
    }

    fun setAllowRemoteWallpaperControl(value: Boolean) {
        prefs.edit { putBoolean(KEY_ALLOW_REMOTE_WALLPAPER, value) }
        publish()
    }

    fun setLastAppliedRemoteWallpaper(url: String?, signature: String?) {
        prefs.edit {
            if (url == null) remove(KEY_LAST_REMOTE_URL) else putString(KEY_LAST_REMOTE_URL, url)
            if (signature == null) {
                remove(KEY_LAST_REMOTE_SIGNATURE)
            } else {
                putString(KEY_LAST_REMOTE_SIGNATURE, signature)
            }
        }
        publish()
    }

    /** Removes the pairing information but keeps the device identity and preferences. */
    fun clearPairing() {
        prefs.edit { remove(KEY_PAIR_CODE) }
        publish()
    }

    private fun readSettings(): SharingSettings = SharingSettings(
        displayName = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty(),
        pairCode = prefs.getString(KEY_PAIR_CODE, null),
        mutedNotifications = prefs.getBoolean(KEY_MUTED_NOTIFICATIONS, false),
        shareNotifications = prefs.getBoolean(KEY_SHARE_NOTIFICATIONS, true),
        shareCalls = prefs.getBoolean(KEY_SHARE_CALLS, true),
        shareSms = prefs.getBoolean(KEY_SHARE_SMS, true),
        shareAppUsage = prefs.getBoolean(KEY_SHARE_APP_USAGE, true),
        allowRemoteWallpaperControl = prefs.getBoolean(KEY_ALLOW_REMOTE_WALLPAPER, true),
        lastAppliedRemoteWallpaperUrl = prefs.getString(KEY_LAST_REMOTE_URL, null),
        lastAppliedRemoteSignature = prefs.getString(KEY_LAST_REMOTE_SIGNATURE, null)
    )

    private fun publish() {
        _settings.value = readSettings()
    }

    private companion object {
        const val PREFS_NAME = "pairsync_prefs"
        const val KEY_USER_ID = "user_id"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_PAIR_CODE = "pair_code"
        const val KEY_MUTED_NOTIFICATIONS = "muted_notifications"
        const val KEY_SHARE_NOTIFICATIONS = "share_notifications"
        const val KEY_SHARE_CALLS = "share_calls"
        const val KEY_SHARE_SMS = "share_sms"
        const val KEY_SHARE_APP_USAGE = "share_app_usage"
        const val KEY_ALLOW_REMOTE_WALLPAPER = "allow_remote_wallpaper"
        const val KEY_LAST_REMOTE_URL = "last_remote_wallpaper_url"
        const val KEY_LAST_REMOTE_SIGNATURE = "last_remote_wallpaper_signature"
        const val KEY_LAST_APPLIED_WALLPAPER_URL = "last_applied_wallpaper_url"
        const val KEY_LAST_UPLOADED_OWN_HASH = "last_uploaded_own_wallpaper_hash"
        const val KEY_LAST_SYNCED_CALL_ID = "last_synced_call_id"
        const val KEY_LAST_SYNCED_SMS_ID = "last_synced_sms_id"
    }
}
