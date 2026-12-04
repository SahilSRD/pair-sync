package com.pairsync.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pairsync.app.data.local.AppPreferences

/** Restarts the sync service after a reboot or an application update. */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val preferences = AppPreferences(context)
        if (preferences.pairCode.isNullOrBlank()) return
        SyncForegroundService.start(context)
    }
}
