package com.pairsync.app.service

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.util.ContactResolver

/**
 * Watches the call log provider and publishes incoming, outgoing and missed calls into the
 * shared activity feed.
 */
class CallLogObserver(
    context: Context,
    private val onCall: (number: String, callType: Int, durationSeconds: Long, date: Long) -> Unit
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private val appContext = context.applicationContext
    private var lastCallId: Long = -1L
    private var registered = false

    /** Starts observing the call log provider. */
    fun start() {
        if (registered) return
        registered = true
        lastCallId = highestCallId() ?: -1L
        runCatching {
            appContext.contentResolver.registerContentObserver(
                CallLog.Calls.CONTENT_URI,
                true,
                this
            )
        }
    }

    /** Stops observing the call log provider. */
    fun stop() {
        if (!registered) return
        registered = false
        runCatching { appContext.contentResolver.unregisterContentObserver(this) }
    }

    override fun onChange(selfChange: Boolean) {
        super.onChange(selfChange)
        queryNewCalls()
    }

    private fun highestCallId(): Long? = runCatching {
        appContext.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls._ID),
            null,
            null,
            "${CallLog.Calls._ID} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
    }.getOrNull()

    private fun queryNewCalls() {
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DURATION,
            CallLog.Calls.DATE
        )
        val selection = if (lastCallId >= 0) "${CallLog.Calls._ID} > ?" else null
        val selectionArgs = if (lastCallId >= 0) arrayOf(lastCallId.toString()) else null

        val rows = runCatching {
            appContext.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${CallLog.Calls._ID} ASC"
            )?.use { cursor ->
                val result = mutableListOf<CallRecord>()
                val idIndex = cursor.getColumnIndex(CallLog.Calls._ID)
                val numberIndex = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIndex = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val durationIndex = cursor.getColumnIndex(CallLog.Calls.DURATION)
                val dateIndex = cursor.getColumnIndex(CallLog.Calls.DATE)
                while (cursor.moveToNext() && result.size < 25) {
                    result.add(
                        CallRecord(
                            id = if (idIndex >= 0) cursor.getLong(idIndex) else 0L,
                            number = if (numberIndex >= 0) cursor.getString(numberIndex).orEmpty() else "",
                            type = if (typeIndex >= 0) cursor.getInt(typeIndex) else 0,
                            durationSeconds = if (durationIndex >= 0) cursor.getLong(durationIndex) else 0L,
                            date = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L
                        )
                    )
                }
                result
            }
        }.getOrNull() ?: return

        rows.forEach { record ->
            if (record.id > lastCallId) lastCallId = record.id
            onCall(record.number, record.type, record.durationSeconds, record.date)
        }
    }

    private data class CallRecord(
        val id: Long,
        val number: String,
        val type: Int,
        val durationSeconds: Long,
        val date: Long
    )

    companion object {
        /** Converts a call log type into a human readable label. */
        fun labelFor(type: Int): String = when (type) {
            CallLog.Calls.INCOMING_TYPE -> "Incoming call"
            CallLog.Calls.OUTGOING_TYPE -> "Outgoing call"
            CallLog.Calls.MISSED_TYPE -> "Missed call"
            CallLog.Calls.REJECTED_TYPE -> "Rejected call"
            CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
            else -> "Call"
        }

        /** Builds the feed entry for a call. */
        fun buildEntry(context: Context, number: String, type: Int, durationSeconds: Long): Pair<String, String> {
            val who = ContactResolver.resolvePhoneNumber(context, number)
            val label = labelFor(type)
            val duration = if (durationSeconds > 0) {
                val minutes = durationSeconds / 60
                val seconds = durationSeconds % 60
                if (minutes > 0) "${minutes}m ${seconds}s" else "${seconds}s"
            } else {
                null
            }
            val body = listOfNotNull(label, duration).joinToString(" · ")
            return who to body
        }
    }
}
