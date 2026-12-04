package com.pairsync.app.util

import android.content.Context
import android.provider.ContactsContract
import androidx.core.content.getSystemService

/** Resolves human readable names for phone numbers and installed applications. */
object ContactResolver {

    /** Returns the contact display name for a phone number, falling back to the raw number. */
    fun resolvePhoneNumber(context: Context, number: String?): String {
        if (number.isNullOrBlank()) return "Unknown"
        val cleaned = number.trim()
        val lookup = runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME),
                "${ContactsContract.CommonDataKinds.Phone.NUMBER} = ?",
                arrayOf(cleaned),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
        }.getOrNull()
        return lookup ?: cleaned
    }

    /** Returns the label of an installed package, falling back to the package name. */
    fun resolveAppName(context: Context, packageName: String): String {
        if (packageName.isBlank()) return "Unknown"
        val label = runCatching {
            val packageManager = context.packageManager
            val applicationInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(applicationInfo).toString()
        }.getOrNull()
        return label?.takeIf { it.isNotBlank() } ?: packageName
    }

    /** Returns the telephony service name for the SIM, useful in call log entries. */
    fun resolveCarrierName(context: Context): String {
        val telephonyManager = context.getSystemService<android.telephony.TelephonyManager>()
        return runCatching { telephonyManager?.networkOperatorName }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "Phone"
    }
}
