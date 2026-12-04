package com.pairsync.app.util

/** Application wide constants shared between the data, service and UI layers. */
object Constants {

    /* Supabase */
    const val WALLPAPER_BUCKET = "wallpapers"
    const val TABLE_ROOMS = "rooms"
    const val TABLE_DEVICE_STATUS = "device_status"
    const val TABLE_ACTIVITY_FEED = "activity_feed"

    /* Sync cadence */
    const val USAGE_SYNC_INTERVAL_MS = 15L * 60L * 1000L
    const val WALLPAPER_SYNC_INTERVAL_MS = 30L * 60L * 1000L
    const val PARTNER_POLL_INTERVAL_MS = 5L * 1000L
    const val REMOTE_WALLPAPER_POLL_MS = 60L * 1000L

    /* Wallpaper processing */
    const val MAX_WALLPAPER_WIDTH = 1080
    const val WALLPAPER_JPEG_QUALITY = 80
    const val MAX_WALLPAPER_BYTES = 500 * 1024
    const val OWN_WALLPAPER_SUFFIX = "_current.jpg"
    const val REMOTE_WALLPAPER_SUFFIX = "_remote.jpg"

    /* Presence */
    const val ONLINE_WINDOW_MS = 5L * 60L * 1000L

    /* Notifications */
    const val CHANNEL_STATUS_VISIBLE = "pairsync_status_visible"
    const val CHANNEL_STATUS_SILENT = "pairsync_status_silent"
    const val CHANNEL_MESSAGES = "pairsync_messages"
    const val FOREGROUND_NOTIFICATION_ID = 4242
    const val CHAT_NOTIFICATION_ID = 4250

    /* Pairing */
    const val PAIR_CODE_LENGTH = 6
    const val PAIR_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /* App usage */
    const val TOP_APPS_COUNT = 6
}
