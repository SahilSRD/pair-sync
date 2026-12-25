package com.pairsync.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.util.ContactResolver
import com.pairsync.app.util.NotificationDeduper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles `SMS_RECEIVED` broadcasts. Guarded in `AndroidManifest.xml` by
 * `android.permission.BROADCAST_SMS` so other apps cannot spoof fake SMS entries.
 */
class SmsBroadcastReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handleSms(appContext, intent)
                withTimeoutOrNull(GO_ASYNC_TIMEOUT_MS) {
                    ActivityHistorySyncer.syncNow(appContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleSms(context: Context, intent: Intent) {
        val preferences = AppPreferences(context)
        if (!preferences.isSharingEnabled(ActivityType.SMS)) return
        if (preferences.pairCode.isNullOrBlank()) return

        val messages = runCatching {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        }.getOrNull() ?: return
        if (messages.isEmpty()) return

        val grouped = LinkedHashMap<String, StringBuilder>()
        messages.forEach { message ->
            val address = message.displayOriginatingAddress ?: message.originatingAddress.orEmpty()
            grouped.getOrPut(address) { StringBuilder() }.append(message.messageBody.orEmpty())
        }

        grouped.forEach { (address, bodyBuilder) ->
            val body = bodyBuilder.toString().trim()
            if (body.isBlank()) return@forEach

            val sender = ContactResolver.resolvePhoneNumber(context, address)
            val fingerprint = NotificationDeduper.smsFingerprint(address, body)
            val bucket = System.currentTimeMillis() / SMS_BUCKET_MS
            val queued = ActivityLogger.log(
                context = context,
                type = ActivityType.SMS,
                title = "From: $sender",
                body = body,
                dedupeKey = "${fingerprint}_$bucket"
            )
            // Only suppress reconciliation after the message is durably stored in SQLite.
            if (queued) {
                ActivityLogger.markSmsSeen(address, body)
            }
        }
    }

    private companion object {
        const val GO_ASYNC_TIMEOUT_MS = 7_500L
        const val SMS_BUCKET_MS = 2L * 60L * 1000L
    }
}
