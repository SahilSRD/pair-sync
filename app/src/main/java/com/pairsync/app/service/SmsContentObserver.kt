package com.pairsync.app.service

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony

/**
 * Watches the SMS provider so messages that bypass the broadcast receiver (dual SIM, RCS or
 * messages written by other apps) are still picked up.
 */
class SmsContentObserver(
    context: Context,
    private val onSms: (address: String, body: String, timestamp: Long) -> Unit
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private val appContext = context.applicationContext
    private var lastTimestamp: Long = System.currentTimeMillis()
    private var registered = false

    /** Starts observing the SMS provider. */
    fun start() {
        if (registered) return
        registered = true
        lastTimestamp = System.currentTimeMillis()
        runCatching {
            appContext.contentResolver.registerContentObserver(
                Telephony.Sms.CONTENT_URI,
                true,
                this
            )
        }
    }

    /** Stops observing the SMS provider. */
    fun stop() {
        if (!registered) return
        registered = false
        runCatching { appContext.contentResolver.unregisterContentObserver(this) }
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        super.onChange(selfChange, uri)
        queryNewMessages()
    }

    private fun queryNewMessages() {
        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        val selection = "${Telephony.Sms.DATE} > ?"
        val selectionArgs = arrayOf(lastTimestamp.toString())

        val rows = runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val result = mutableListOf<Triple<String, String, Long>>()
                val addressIndex = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIndex = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext() && result.size < 25) {
                    val address = if (addressIndex >= 0) cursor.getString(addressIndex).orEmpty() else ""
                    val body = if (bodyIndex >= 0) cursor.getString(bodyIndex).orEmpty() else ""
                    val date = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L
                    result.add(Triple(address, body, date))
                }
                result
            }
        }.getOrNull() ?: return

        rows.forEach { (address, body, date) ->
            if (date > lastTimestamp) lastTimestamp = date
            if (body.isBlank()) return@forEach
            onSms(address, body, date)
        }
    }
}
