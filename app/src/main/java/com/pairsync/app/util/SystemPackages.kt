package com.pairsync.app.util

import android.content.Context
import android.content.pm.ApplicationInfo

/**
 * Decides which notification sources are ignored. System UI, installers and the platform
 * dialer would only add noise to the shared feed, while messaging apps are kept because their
 * notifications are meaningful for the couple.
 */
object SystemPackages {

    private val alwaysIgnored = setOf(
        "android",
        "com.android.systemui",
        "com.android.providers.downloads",
        "com.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.shell",
        "com.android.externalstorage",
        "com.google.android.projection.gearhead",
        "com.pairsync.app",
        "com.pairsync.app.debug"
    )

    private val messagingHints = listOf(
        "messaging", "sms", "mms", "whatsapp", "telegram", "signal", "messenger", "viber", "line", "wechat"
    )

    /** True when notifications from this package must not be shared. */
    fun shouldIgnore(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return true
        if (packageName in alwaysIgnored) return true
        if (packageName == context.packageName) return true

        val lower = packageName.lowercase()
        if (messagingHints.any { lower.contains(it) }) return false

        val info = runCatching {
            context.packageManager.getApplicationInfo(packageName, 0)
        }.getOrNull() ?: return true

        val isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        val isUpdatedSystem = info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
        return isSystem && !isUpdatedSystem
    }
}
