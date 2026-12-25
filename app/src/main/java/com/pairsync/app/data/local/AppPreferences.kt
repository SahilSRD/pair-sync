package com.pairsync.app.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.pairsync.app.data.model.ActivityType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Everything PairSync stores locally in plain (non-sensitive) preferences. */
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
 * Local persistence for the device identity, pairing state, setup progress, and granular sharing
 * switches.
 *
 * All accessors read live from [SharedPreferences], and a change listener keeps [settings]
 * synchronized across separate instances (UI ViewModel, foreground service, receivers, listener).
 */
class AppPreferences(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<SharingSettings> = _settings.asStateFlow()

    // Hold a strong reference because SharedPreferences stores listeners weakly.
    private val changeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _settings.value = readSettings()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(changeListener)
    }

    /** Stable, anonymous identifier of this device. Created once on first launch. */
    val userId: String by lazy {
        prefs.getString(KEY_USER_ID, null) ?: UUID.randomUUID().toString().also { generated ->
            prefs.edit { putString(KEY_USER_ID, generated) }
        }
    }

    /** Live accessors backed straight by SharedPreferences so background services never go stale. */
    val displayName: String get() = prefs.getString(KEY_DISPLAY_NAME, "").orEmpty()
    val pairCode: String? get() = prefs.getString(KEY_PAIR_CODE, null)
    val mutedNotifications: Boolean get() = prefs.getBoolean(KEY_MUTED_NOTIFICATIONS, false)
    val allowRemoteWallpaperControl: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_REMOTE_WALLPAPER, true)
    val shareNotifications: Boolean get() = prefs.getBoolean(KEY_SHARE_NOTIFICATIONS, true)
    val shareCalls: Boolean get() = prefs.getBoolean(KEY_SHARE_CALLS, true)
    val shareSms: Boolean get() = prefs.getBoolean(KEY_SHARE_SMS, true)
    val shareAppUsage: Boolean get() = prefs.getBoolean(KEY_SHARE_APP_USAGE, true)

    /**
     * Tracks mid-setup progress across process death (`welcome`, `create_pin`, `pair`,
     * `permissions`, `done`). Null means legacy install created before this key existed.
     */
    var setupProgress: String?
        get() = prefs.getString(KEY_SETUP_PROGRESS, null)
        set(value) {
            prefs.edit {
                if (value == null) remove(KEY_SETUP_PROGRESS) else putString(KEY_SETUP_PROGRESS, value)
            }
        }

    /**
     * URL of the last wallpaper that was successfully applied from the partner or uploaded locally.
     */
    val lastAppliedWallpaperUrl: String
        get() = prefs.getString(KEY_LAST_APPLIED_WALLPAPER_URL, "").orEmpty()

    fun setLastAppliedWallpaperUrl(url: String) {
        prefs.edit { putString(KEY_LAST_APPLIED_WALLPAPER_URL, url) }
    }

    /**
     * SHA-256 hash of the last wallpaper this device uploaded. Used to detect a real wallpaper
     * change without uploading the same image repeatedly.
     */
    val lastUploadedOwnWallpaperHash: String
        get() = prefs.getString(KEY_LAST_UPLOADED_OWN_HASH, "").orEmpty()

    fun setLastUploadedOwnWallpaperHash(hash: String) {
        prefs.edit { putString(KEY_LAST_UPLOADED_OWN_HASH, hash) }
    }

    /**
     * Highest `CallLog.Calls._ID` already queued for the activity feed. `-1` means initial
     * backfill has not run yet.
     */
    val lastSyncedCallId: Long
        get() = prefs.getLong(KEY_LAST_SYNCED_CALL_ID, -1L)

    fun setLastSyncedCallId(id: Long) {
        prefs.edit { putLong(KEY_LAST_SYNCED_CALL_ID, id) }
    }

    /** Highest `Telephony.Sms._ID` already queued for the activity feed. */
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
    fun isAppUsageSharingEnabled(): Boolean = shareAppUsage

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

    /** Removes pairing data and resets sync cursors and wallpaper caches for a clean re-pair. */
    fun clearPairing() {
        prefs.edit {
            remove(KEY_PAIR_CODE)
            remove(KEY_LAST_REMOTE_URL)
            remove(KEY_LAST_REMOTE_SIGNATURE)
            remove(KEY_LAST_APPLIED_WALLPAPER_URL)
            remove(KEY_LAST_UPLOADED_OWN_HASH)
            remove(KEY_LAST_SYNCED_CALL_ID)
            remove(KEY_LAST_SYNCED_SMS_ID)
        }
        publish()
    }

    /** Full local reset used by "Reset PIN": clears pairing, display name, cursors, and toggles. */
    fun resetAllForPinReset() {
        prefs.edit {
            remove(KEY_PAIR_CODE)
            remove(KEY_DISPLAY_NAME)
            remove(KEY_SETUP_PROGRESS)
            remove(KEY_MUTED_NOTIFICATIONS)
            remove(KEY_SHARE_NOTIFICATIONS)
            remove(KEY_SHARE_CALLS)
            remove(KEY_SHARE_SMS)
            remove(KEY_SHARE_APP_USAGE)
            remove(KEY_ALLOW_REMOTE_WALLPAPER)
            remove(KEY_LAST_REMOTE_URL)
            remove(KEY_LAST_REMOTE_SIGNATURE)
            remove(KEY_LAST_APPLIED_WALLPAPER_URL)
            remove(KEY_LAST_UPLOADED_OWN_HASH)
            remove(KEY_LAST_SYNCED_CALL_ID)
            remove(KEY_LAST_SYNCED_SMS_ID)
        }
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
        const val KEY_SETUP_PROGRESS = "setup_progress"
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
