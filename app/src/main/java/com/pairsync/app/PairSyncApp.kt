package com.pairsync.app

import android.app.Application
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.util.NotificationHelper

/** Application entry point: prepares the notification channels and the local identity. */
class PairSyncApp : Application() {

    companion object {
        /** The application instance, set in [onCreate]. */
        lateinit var instance: PairSyncApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        NotificationHelper.ensureChannels(this)
        // Touching the preferences creates the persistent device id on first launch.
        AppPreferences(this)
    }
}
