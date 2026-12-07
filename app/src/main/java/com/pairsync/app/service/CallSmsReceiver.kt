package com.pairsync.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.TelephonyManager
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.data.remote.ActivityInsertRow
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.util.ContactResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Receives live call-state and SMS broadcasts.
 *
 * The receiver only provides the *immediate* SMS notification; the authoritative call/SMS
 * history is reconciled by [ActivityHistorySyncer] through provider row ids. Every broadcast
 * therefore also kicks a reconciliation pass, which picks up the final call-log row (with its
 * duration) as soon as the telephony provider has written it.
 */
class CallSmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION &&
            action != TelephonyManager.ACTION_PHONE_STATE_CHANGED
        ) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    Telephony.Sms.Intents.SMS_RECEIVED_ACTION -> {
                        handleSms(appContext, intent)
                        ActivityHistorySyncer.syncNow(appContext)
                    }

                    TelephonyManager.ACTION_PHONE_STATE_CHANGED -> {
                        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                        // RINGING has no call-log row yet; IDLE is when duration + outcome exist.
                        if (state == TelephonyManager.EXTRA_STATE_IDLE) {
                            // The dialer writes the completed call row shortly after IDLE; give
                            // it 2.5s so the row (duration + type) is present before syncing.
                            delay(2_500L)
                            ActivityHistorySyncer.syncNow(appContext)
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleSms(context: Context, intent: Intent) {
        val preferences = AppPreferences(context)
        if (!preferences.isSharingEnabled(ActivityType.SMS)) return
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return

        val messages = runCatching {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        }.getOrNull() ?: return
        if (messages.isEmpty()) return

        val grouped = LinkedHashMap<String, StringBuilder>()
        messages.forEach { message ->
            val address = message.displayOriginatingAddress ?: message.originatingAddress.orEmpty()
            grouped.getOrPut(address) { StringBuilder() }.append(message.messageBody.orEmpty())
        }

        val api = SupabaseProvider.restOrNull() ?: return
        val myUserId = preferences.userId

        grouped.forEach { (address, bodyBuilder) ->
            val body = bodyBuilder.toString().trim()
            if (body.isBlank()) return@forEach

            // Keep the ID reconciliation pass from inserting the same SMS a second time.
            ActivityLogger.markHandled(address, body)

            val sender = ContactResolver.resolvePhoneNumber(context, address)
            runCatching {
                api.insertActivity(
                    ActivityInsertRow(
                        user_id = myUserId,
                        pair_code = pairCode,
                        type = ActivityType.SMS.wire,
                        title = sender,
                        body = body
                    )
                )
            }
        }
    }
}
