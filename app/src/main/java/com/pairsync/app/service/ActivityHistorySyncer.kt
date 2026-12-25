package com.pairsync.app.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.local.OfflineActivityQueue
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.util.ContactResolver
import com.pairsync.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Call/SMS reconciliation backed by provider `_id` cursors and [OfflineActivityQueue].
 *
 * Cursors only advance after rows are durably written to SQLite, so transient network outages,
 * Doze mode, or process death never skip or lose calls or text messages. Flushing to Supabase
 * happens outside [syncMutex] so slow connections never stall local reconciliation.
 */
object ActivityHistorySyncer {

    private const val INITIAL_ROWS = 15
    private val syncMutex = Mutex()

    /** Reconciles both providers locally, then drains the durable upload queue. */
    suspend fun sync(context: Context): Unit = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        syncMutex.withLock { syncLocked(appContext) }
        ActivityQueueFlusher.flushActivities(appContext)
        ActivityQueueFlusher.flushLetterDeletes(appContext)
    }

    /** Alias used by receivers after a call or SMS arrives. */
    suspend fun syncNow(context: Context) = sync(context)

    private fun syncLocked(appContext: Context) {
        val preferences = AppPreferences(appContext)
        if (preferences.pairCode.isNullOrBlank()) return

        if (PermissionUtils.hasCallLogAccess(appContext)) {
            runCatching { syncCalls(appContext, preferences) }
        }
        if (PermissionUtils.hasSmsAccess(appContext)) {
            runCatching { syncSms(appContext, preferences) }
        }
    }

    /* ------------------------------------------------------------------ calls */

    private fun syncCalls(context: Context, preferences: AppPreferences) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val lastId = preferences.lastSyncedCallId
        val initial = lastId < 0L
        val selection = if (initial) null else "${CallLog.Calls._ID} > ?"
        val selectionArgs = if (initial) null else arrayOf(lastId.toString())
        val sortOrder = if (initial) "${CallLog.Calls._ID} DESC" else "${CallLog.Calls._ID} ASC"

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
                    while (cursor.moveToNext() && (!initial || size < INITIAL_ROWS)) {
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

        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return
        val queue = OfflineActivityQueue.get(context)
        val sharing = preferences.isSharingEnabled(ActivityType.CALL)

        for (row in rows.sortedBy { it.id }) {
            if (row.id <= lastId) continue
            if (!sharing) {
                preferences.setLastSyncedCallId(row.id)
                continue
            }

            val nameOrNumber = row.cachedName.takeIf { it.isNotBlank() }
                ?: ContactResolver.resolvePhoneNumber(context, row.number)
            val title = "${callLabel(row.type)}: $nameOrNumber"
            val body = "Duration: ${formatDuration(row.durationSeconds)}"

            val queued = queue.enqueueActivity(
                userId = preferences.userId,
                pairCode = pairCode,
                type = ActivityType.CALL.wire,
                title = title,
                body = body,
                dedupeKey = "call_id:${row.id}"
            )
            if (queued) {
                preferences.setLastSyncedCallId(row.id)
            } else {
                return
            }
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
        val sortOrder = if (initial) "${Telephony.Sms._ID} DESC" else "${Telephony.Sms._ID} ASC"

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
                    while (cursor.moveToNext() && (!initial || size < INITIAL_ROWS)) {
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

        val pairCode = preferences.pairCode?.takeIf { it.isNotBlank() } ?: return
        val queue = OfflineActivityQueue.get(context)
        val sharing = preferences.isSharingEnabled(ActivityType.SMS)

        for (row in rows.sortedBy { it.id }) {
            if (row.id <= lastId) continue
            if (!sharing || row.body.isBlank()) {
                preferences.setLastSyncedSmsId(row.id)
                continue
            }

            // Skip only if SmsBroadcastReceiver already durably queued this exact SMS.
            if (row.type == Telephony.Sms.MESSAGE_TYPE_INBOX &&
                ActivityLogger.wasSmsSeenRecently(row.address, row.body)
            ) {
                preferences.setLastSyncedSmsId(row.id)
                continue
            }

            val resolvedContact = ContactResolver.resolvePhoneNumber(context, row.address)
            val title = if (row.type == Telephony.Sms.MESSAGE_TYPE_SENT) {
                "To: $resolvedContact"
            } else {
                "From: $resolvedContact"
            }

            val queued = queue.enqueueActivity(
                userId = preferences.userId,
                pairCode = pairCode,
                type = ActivityType.SMS.wire,
                title = title,
                body = row.body,
                dedupeKey = "sms_id:${row.id}"
            )
            if (queued) {
                preferences.setLastSyncedSmsId(row.id)
            } else {
                return
            }
        }
    }

    private fun callLabel(type: Int): String = when (type) {
        CallLog.Calls.INCOMING_TYPE -> "Incoming"
        CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
        CallLog.Calls.MISSED_TYPE -> "Missed"
        CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE -> "Declined"
        CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
        else -> "Call"
    }

    private fun formatDuration(totalSeconds: Long): String {
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return if (minutes > 0) "${minutes}m ${seconds}s" else "${seconds}s"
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
