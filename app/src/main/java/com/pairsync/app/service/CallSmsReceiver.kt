package com.pairsync.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Receives `ACTION_PHONE_STATE_CHANGED` broadcasts and triggers call-log reconciliation once a
 * call ends (`EXTRA_STATE_IDLE`). Incoming SMS broadcasts are handled separately by
 * [SmsBroadcastReceiver], which is guarded by `android.permission.BROADCAST_SMS`.
 */
class CallSmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
        // RINGING has no call-log row yet; IDLE is when duration + outcome exist.
        if (state != TelephonyManager.EXTRA_STATE_IDLE) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(GO_ASYNC_TIMEOUT_MS) {
                    // Wait briefly for the dialer to commit the completed call-log row.
                    delay(CALL_WRITE_DELAY_MS)
                    ActivityHistorySyncer.syncNow(appContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val CALL_WRITE_DELAY_MS = 1_500L
        const val GO_ASYNC_TIMEOUT_MS = 7_500L
    }
}
