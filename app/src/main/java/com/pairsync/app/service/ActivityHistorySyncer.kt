package com.pairsync.app.service

import android.content.Context
import android.provider.CallLog
import android.provider.Telephony
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.util.ContactResolver
import com.pairsync.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Permanent call/SMS reconciliation for the shared activity feed.
 *
 * Rows are tracked by their provider `_id` instead of their timestamp: `_id` is monotonic on
 * AOSP, Samsung, ColorOS and every other OEM, while `date` can be rewritten by backups, clock
 * changes or SMS restore tools. That means a row can never be skipped and never be inserted
 * twice.
 *
 * The first pass backfills the latest [INITIAL_ROWS] rows chronologically; every later pass only
 * reads `_id > lastSyncedId`, so calls and texts that arrive while the app is closed are picked
 * up within 15 seconds of the service (or on the next app start).
 */
object ActivityHistorySyncer {

    private const val INITIAL_ROWS = 10

    /** Reconciles both providers. Safe to call concurrently; the provider queries are cheap. */
    suspend fun sync(context: Context): Unit = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val preferences = AppPreferences(appContext)
        // Do not advance the cursors before the device is paired, otherwise the history would be
        // consumed while there is nowhere to publish it.
        if (preferences.pairCode.isNullOrBlank()) return@withContext

        if (PermissionUtils.hasCallLogAccess(appContext)) {
            runCatching { syncCalls(appContext, preferences) }
        }
        if (PermissionUtils.hasSmsAccess(appContext)) {
            runCatching { syncSms(appContext, preferences) }
        }
    }

    /* ------------------------------------------------------------------ calls */

    private fun syncCalls(context: Context, preferences: AppPreferences) {
        val lastId = preferences.lastSyncedCallId
        val initial = lastId < 0L
        val selection = if (initial) null else "${CallLog.Calls._ID} > ?"
        val selectionArgs = if (initial) null else arrayOf(lastId.toString())
        val sortOrder = if (initial) {
            "${CallLog.Calls._ID} DESC LIMIT $INITIAL_ROWS"
        } else {
            "${CallLog.Calls._ID} ASC"
        }

        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DURATION,
            CallLog.Calls.DATE,
            CallLog.Calls.CACHED_NAME
        )

        val rows = runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(CallLog.Calls._ID)
                val numberIndex = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIndex = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val durationIndex = cursor.getColumnIndex(CallLog.Calls.DURATION)
                val dateIndex = cursor.getColumnIndex(CallLog.Calls.DATE)
                val nameIndex = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            CallRow(
                                id = if (idIndex >= 0) cursor.getLong(idIndex) else 0L,
                                number = if (numberIndex >= 0) cursor.getString(numberIndex).orEmpty() else "",
                                type = if (typeIndex >= 0) cursor.getInt(typeIndex) else 0,
                                durationSeconds = if (durationIndex >= 0) cursor.getLong(durationIndex) else 0L,
                                date = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L,
                                cachedName = if (nameIndex >= 0) cursor.getString(nameIndex).orEmpty() else ""
                            )
                        )
                    }
                }
            }
        }.getOrNull().orEmpty()

        if (rows.isEmpty()) return

        // The initial query is DESC LIMIT 10; publish it oldest -> newest so the feed reads like a
        // conversation, then remember the highest id.
        val chronological = if (initial) rows.sortedBy { it.id } else rows.sortedBy { it.id }
        val sharing = preferences.isSharingEnabled(ActivityType.CALL)
        var highest = lastId

        chronological.forEach { row ->
            if (row.id > highest) highest = row.id
            if (!sharing || row.id <= lastId) return@forEach

            val title = row.cachedName
                .takeIf { it.isNotBlank() }
                ?: row.number.takeIf { it.isNotBlank() }
                ?: ContactResolver.resolvePhoneNumber(context, row.number)
            val body = buildString {
                append(callLabel(row.type))
                if (row.durationSeconds > 0) append(" · ${row.durationSeconds}s")
            }

            ActivityLogger.log(
                context = context,
                type = ActivityType.CALL,
                title = title,
                body = body,
                dedupeKey = ActivityLogger.keyOf("call", row.id.toString())
            )
        }

        if (highest > lastId) {
            preferences.setLastSyncedCallId(highest)
        }
    }

    /* -------------------------------------------------------------------- sms */

    private fun syncSms(context: Context, preferences: AppPreferences) {
        val lastId = preferences.lastSyncedSmsId
        val initial = lastId < 0L
        val typeFilter = "(${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_INBOX} " +
            "OR ${Telephony.Sms.TYPE} = ${Telephony.Sms.MESSAGE_TYPE_SENT})"
        val selection = if (initial) typeFilter else "$typeFilter AND ${Telephony.Sms._ID} > ?"
        val selectionArgs = if (initial) null else arrayOf(lastId.toString())
        val sortOrder = if (initial) {
            "${Telephony.Sms._ID} DESC LIMIT $INITIAL_ROWS"
        } else {
            "${Telephony.Sms._ID} ASC"
        }

        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE
        )

        val rows = runCatching {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(Telephony.Sms._ID)
                val addressIndex = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIndex = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE)
                val typeIndex = cursor.getColumnIndex(Telephony.Sms.TYPE)
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            SmsRow(
                                id = if (idIndex >= 0) cursor.getLong(idIndex) else 0L,
                                address = if (addressIndex >= 0) cursor.getString(addressIndex).orEmpty() else "",
                                body = if (bodyIndex >= 0) cursor.getString(bodyIndex).orEmpty() else "",
                                date = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L,
                                type = if (typeIndex >= 0) cursor.getInt(typeIndex) else 0
                            )
                        )
                    }
                }
            }
        }.getOrNull().orEmpty()

        if (rows.isEmpty()) return

        val chronological = if (initial) rows.sortedBy { it.id } else rows.sortedBy { it.id }
        val sharing = preferences.isSharingEnabled(ActivityType.SMS)
        var highest = lastId

        chronological.forEach { row ->
            if (row.id > highest) highest = row.id
            if (!sharing || row.id <= lastId) return@forEach
            if (row.body.isBlank()) return@forEach

            val address = row.address.ifBlank { "Unknown" }
            val title = if (row.type == Telephony.Sms.MESSAGE_TYPE_SENT) {
                "To: $address"
            } else {
                "From: $address"
            }

            ActivityLogger.log(
                context = context,
                type = ActivityType.SMS,
                title = title,
                body = row.body,
                // Matches CallSmsReceiver.markHandled(address, body), so a broadcast that was
                // already published live is not published again by the reconciliation pass.
                dedupeKey = ActivityLogger.keyOf(row.address, row.body)
            )
        }

        if (highest > lastId) {
            preferences.setLastSyncedSmsId(highest)
        }
    }

    private fun callLabel(type: Int): String = when (type) {
        CallLog.Calls.INCOMING_TYPE -> "Incoming"
        CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
        CallLog.Calls.MISSED_TYPE -> "Missed"
        CallLog.Calls.REJECTED_TYPE -> "Rejected"
        CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
        CallLog.Calls.BLOCKED_TYPE -> "Blocked"
        else -> "Call"
    }

    private data class CallRow(
        val id: Long,
        val number: String,
        val type: Int,
        val durationSeconds: Long,
        val date: Long,
        val cachedName: String
    )

    private data class SmsRow(
        val id: Long,
        val address: String,
        val body: String,
        val date: Long,
        val type: Int
    )
}
