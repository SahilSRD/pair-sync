package com.pairsync.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.util.ContactResolver

/**
 * Receives incoming SMS broadcasts and publishes them into the shared activity feed.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (error: Throwable) {
            null
        } ?: return
        if (messages.isEmpty()) return

        val grouped = LinkedHashMap<String, StringBuilder>()
        messages.forEach { message ->
            val address = message.displayOriginatingAddress ?: message.originatingAddress.orEmpty()
            val body = message.messageBody.orEmpty()
            grouped.getOrPut(address) { StringBuilder() }.append(body)
        }

        grouped.forEach { (address, body) ->
            val sender = ContactResolver.resolvePhoneNumber(context, address)
            val message = body.toString().trim()
            if (message.isBlank()) return@forEach
            ActivityLogger.log(
                context = context,
                type = ActivityType.SMS,
                title = sender,
                body = message,
                dedupeKey = ActivityLogger.keyOf(address, message)
            )
        }
    }
}
