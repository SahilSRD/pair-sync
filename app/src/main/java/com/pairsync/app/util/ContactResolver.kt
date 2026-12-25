package com.pairsync.app.util

import android.content.Context
import android.provider.ContactsContract

/** Resolves human-readable names for phone numbers and installed applications. */
object ContactResolver {

    /**
     * Returns the contact display name for [number] when `READ_CONTACTS` is granted, falling back
     * to the cleaned phone number (or `"Unknown"` when blank).
     */
    fun resolvePhoneNumber(context: Context, number: String?): String {
        if (number.isNullOrBlank()) return "Unknown"
        val cleaned = number.trim()
        if (!PermissionUtils.hasContactsAccess(context)) return cleaned

        val lookup = runCatching {
            val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
                .appendPath(cleaned)
                .build()
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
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
}
