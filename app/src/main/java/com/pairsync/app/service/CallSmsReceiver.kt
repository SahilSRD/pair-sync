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
import com.pairsync.app.util.PermissionUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.Collections

/**
 * Receives live call-state and SMS broadcasts and publishes them into the shared activity feed.
 *
 * [goAsync] keeps the broadcast alive until the Ktor request has finished, and the pairing data
 * is read directly from [AppPreferences] so no ViewModel state is required.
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
                    Telephony.Sms.Intents.SMS_RECEIVED_ACTION -> handleSms(appContext, intent)
                    TelephonyManager.ACTION_PHONE_STATE_CHANGED -> handlePhoneState(appContext, intent)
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
        val now = Instant.now().toString()

        grouped.forEach { (address, bodyBuilder) ->
            val body = bodyBuilder.toString().trim()
            if (body.isBlank()) return@forEach

            // Keep the content observer from inserting the same SMS a second time.
            ActivityLogger.markHandled(address, body)

            val sender = ContactResolver.resolvePhoneNumber(context, address)
            runCatching {
                api.insertActivity(
                    ActivityInsertRow(
                        id = null,
                        user_id = myUserId,
                        pair_code = pairCode,
                        type = ActivityType.SMS.wire,
                        title = sender,
                        body = body,
                        timestamp = now
                    )
                )
            }
        }
    }

    private suspend fun handlePhoneState(context: Context, intent: Intent) {
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        if (state != TelephonyManager.EXTRA_STATE_RINGING) return
        if (!PermissionUtils.hasCallLogAccess(context)) return

        val preferences = AppPreferences(context)
        if (!preferences.isSharingEnabled(ActivityType.CALL)) return
        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return

        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
            ?: intent.getStringExtra("incoming_number")
        if (number.isNullOrBlank()) return

        val dedupeKey = "$number|ringing"
        if (!rememberCall(dedupeKey)) return

        val api = SupabaseProvider.restOrNull() ?: return
        val who = ContactResolver.resolvePhoneNumber(context, number)
        val body = CallLogObserver.labelFor(android.provider.CallLog.Calls.INCOMING_TYPE)

        runCatching {
            api.insertActivity(
                ActivityInsertRow(
                    id = null,
                    user_id = preferences.userId,
                    pair_code = pairCode,
                    type = ActivityType.CALL.wire,
                    title = who,
                    body = body,
                    timestamp = Instant.now().toString()
                )
            )
        }
    }

    private fun rememberCall(key: String): Boolean {
        val now = System.currentTimeMillis()
        synchronized(recentCalls) {
            recentCalls[key]?.let { previous ->
                if (now - previous < 30_000L) return false
            }
            recentCalls[key] = now
            while (recentCalls.size > 50) {
                val oldest = recentCalls.keys.firstOrNull() ?: break
                recentCalls.remove(oldest)
            }
        }
        return true
    }

    private companion object {
        val recentCalls: MutableMap<String, Long> = Collections.synchronizedMap(LinkedHashMap())
    }
}
