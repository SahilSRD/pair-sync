package com.pairsync.app.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import com.pairsync.app.data.local.AppPreferences
import com.pairsync.app.data.model.ActivityType
import com.pairsync.app.data.remote.ActivityInsertRow
import com.pairsync.app.data.remote.SupabaseProvider
import com.pairsync.app.util.ContactResolver
import com.pairsync.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    private const val INITIAL_ROWS = 15

    /** Serialises reconciliation passes so the 15s loop, receiver and observers never race. */
    private val syncMutex = Mutex()

    /** Reconciles both providers. Safe to call concurrently; passes are serialised. */
    suspend fun sync(context: Context): Unit = withContext(Dispatchers.IO) {
        syncMutex.withLock { syncLocked(context.applicationContext) }
    }

    /** Alias used by the telephony receiver after the dialer finished writing the call row. */
    suspend fun syncNow(context: Context) = sync(context)

    private suspend fun syncLocked(appContext: Context) {
        val preferences = AppPreferences(appContext)
        // Do not advance the cursors before the device is paired, otherwise the history would be
        // consumed while there is nowhere to publish it.
        if (preferences.pairCode.isNullOrBlank()) return

        if (PermissionUtils.hasCallLogAccess(appContext)) {
            runCatching { syncCalls(appContext, preferences) }
        }
        if (PermissionUtils.hasSmsAccess(appContext)) {
            runCatching { syncSms(appContext, preferences) }
        }
    }

    /* ------------------------------------------------------------------ calls */

    private suspend fun syncCalls(context: Context, preferences: AppPreferences) {
        // Never touch the cursor before READ_CALL_LOG is actually granted: a failed query used
        // to leave an unusable saved id behind and stalled call syncing forever.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val lastId = preferences.lastSyncedCallId
        val initial = lastId < 0L
        val selection = if (initial) null else "${CallLog.Calls._ID} > ?"
        val selectionArgs = if (initial) null else arrayOf(lastId.toString())
        // Never embed "LIMIT" in sortOrder: strict providers (AOSP Android 11+) throw
        // "Invalid token LIMIT". Read at most INITIAL_ROWS rows from the cursor instead.
        val sortOrder = if (initial) {
            "${CallLog.Calls._ID} DESC"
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
        val api = SupabaseProvider.restOrNull() ?: return
        val initialRows = if (initial) rows.sortedBy { it.id } else rows.sortedBy { it.id }
        val sharing = preferences.isSharingEnabled(ActivityType.CALL)

        for (row in initialRows) {
            if (row.id <= lastId) continue

            if (!sharing) {
                // Sharing is off: consume the row without publishing so re-enabling sharing does
                // not flood the feed with old calls.
                preferences.setLastSyncedCallId(row.id)
                continue
            }

            val nameOrNumber = row.cachedName
                .takeIf { it.isNotBlank() }
                ?: row.number.takeIf { it.isNotBlank() }
                ?: ContactResolver.resolvePhoneNumber(context, row.number)
            val title = "${callLabel(row.type)}: $nameOrNumber"
            val body = "Duration: ${formatDuration(row.durationSeconds)}"

            try {
                api.insertActivity(
                    ActivityInsertRow(
                        user_id = preferences.userId,
                        pair_code = pairCode,
                        type = ActivityType.CALL.wire,
                        title = title,
                        body = body
                    )
                )
                // Advance only after a successful insert: a transient network failure retries the
                // same rows on the next pass instead of skipping them forever.
                preferences.setLastSyncedCallId(row.id)
            } catch (error: Exception) {
                Log.w(TAG, "Call ${row.id} not published, will retry", error)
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
        // See syncCalls(): no LIMIT inside sortOrder on strict AOSP providers.
        val sortOrder = if (initial) {
            "${Telephony.Sms._ID} DESC"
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

    private const val TAG = "ActivityHistorySyncer"
}
