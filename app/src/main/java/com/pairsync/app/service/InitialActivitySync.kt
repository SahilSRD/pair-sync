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
 * Pushes the most recent calls and texts into the activity feed when the dashboard opens, so a
 * freshly paired device does not have to wait for the next live call or SMS.
 *
 * Only rows newer than `last_synced_activity_ts` are inserted, and the timestamp is advanced
 * after every pass to keep subsequent dashboard opens idempotent.
 */
object InitialActivitySync {

    private const val MAX_ROWS = 5

    suspend fun sync(context: Context): Unit = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val preferences = AppPreferences(appContext)
        if (preferences.pairCode.isNullOrBlank()) return@withContext

        val hasCalls = PermissionUtils.hasCallLogAccess(appContext)
        val hasSms = PermissionUtils.hasSmsAccess(appContext)
        if (!hasCalls && !hasSms) return@withContext

        val previous = preferences.lastSyncedActivityTs
        var newest = previous

        if (hasCalls) {
            newest = maxOf(newest, syncCalls(appContext, preferences, previous))
        }
        if (hasSms) {
            newest = maxOf(newest, syncSms(appContext, preferences, previous))
        }

        if (newest > previous) {
            preferences.setLastSyncedActivityTs(newest)
        }
    }

    private fun syncCalls(
        context: Context,
        preferences: AppPreferences,
        previous: Long
    ): Long {
        if (!preferences.isSharingEnabled(ActivityType.CALL)) return previous

        val projection = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DURATION,
            CallLog.Calls.DATE
        )

        val rows = runCatching {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val result = mutableListOf<CallLogRow>()
                val numberIndex = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIndex = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val durationIndex = cursor.getColumnIndex(CallLog.Calls.DURATION)
                val dateIndex = cursor.getColumnIndex(CallLog.Calls.DATE)
                while (cursor.moveToNext() && result.size < MAX_ROWS) {
                    val date = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L
                    if (date <= previous) break
                    result.add(
                        CallLogRow(
                            number = if (numberIndex >= 0) cursor.getString(numberIndex).orEmpty() else "",
                            type = if (typeIndex >= 0) cursor.getInt(typeIndex) else 0,
                            durationSeconds = if (durationIndex >= 0) cursor.getLong(durationIndex) else 0L,
                            date = date
                        )
                    )
                }
                result
            }
        }.getOrNull().orEmpty()

        var newest = previous
        rows.forEach { row ->
            val (who, body) = CallLogObserver.buildEntry(context, row.number, row.type, row.durationSeconds)
            ActivityLogger.log(
                context = context,
                type = ActivityType.CALL,
                title = who,
                body = body,
                dedupeKey = ActivityLogger.keyOf(row.number, body)
            )
            if (row.date > newest) newest = row.date
        }
        return newest
    }

    private fun syncSms(
        context: Context,
        preferences: AppPreferences,
        previous: Long
    ): Long {
        if (!preferences.isSharingEnabled(ActivityType.SMS)) return previous

        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )

        val rows = runCatching {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val result = mutableListOf<SmsRow>()
                val addressIndex = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIndex = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIndex = cursor.getColumnIndex(Telephony.Sms.DATE)
                while (cursor.moveToNext() && result.size < MAX_ROWS) {
                    val date = if (dateIndex >= 0) cursor.getLong(dateIndex) else 0L
                    if (date <= previous) break
                    val body = if (bodyIndex >= 0) cursor.getString(bodyIndex).orEmpty() else ""
                    if (body.isBlank()) continue
                    result.add(
                        SmsRow(
                            address = if (addressIndex >= 0) cursor.getString(addressIndex).orEmpty() else "",
                            body = body,
                            date = date
                        )
                    )
                }
                result
            }
        }.getOrNull().orEmpty()

        var newest = previous
        rows.forEach { row ->
            val sender = ContactResolver.resolvePhoneNumber(context, row.address)
            ActivityLogger.log(
                context = context,
                type = ActivityType.SMS,
                title = sender,
                body = row.body,
                dedupeKey = ActivityLogger.keyOf(row.address, row.body)
            )
            if (row.date > newest) newest = row.date
        }
        return newest
    }

    private data class CallLogRow(
        val number: String,
        val type: Int,
        val durationSeconds: Long,
        val date: Long
    )

    private data class SmsRow(
        val address: String,
        val body: String,
        val date: Long
    )
}
