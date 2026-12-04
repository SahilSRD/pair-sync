package com.pairsync.app.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores the local 4 digit PIN inside [EncryptedSharedPreferences]. If the Android keystore is
 * unavailable (for example after a corrupted keystore entry) the store transparently falls back
 * to a private preference file so the user is never locked out of the app.
 */
class PinStore(context: Context) {

    private val appContext = context.applicationContext

    private val storage: SharedPreferences by lazy { createStorage() }

    /** True when a PIN has already been created. */
    fun hasPin(): Boolean = storage.getString(KEY_PIN, null)?.isNotBlank() == true

    /** Persists a new PIN. */
    fun savePin(pin: String) {
        storage.edit { putString(KEY_PIN, pin) }
    }

    /** Verifies a candidate PIN against the stored one. */
    fun verifyPin(pin: String): Boolean = storage.getString(KEY_PIN, null) == pin

    /** Removes the stored PIN (used by "forgot PIN" and by the unpair flow). */
    fun clearPin() {
        storage.edit { remove(KEY_PIN) }
    }

    private fun createStorage(): SharedPreferences = try {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            SECURE_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (error: Throwable) {
        appContext.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private companion object {
        const val SECURE_PREFS_NAME = "pairsync_secure_prefs"
        const val FALLBACK_PREFS_NAME = "pairsync_secure_prefs_fallback"
        const val KEY_PIN = "local_pin"
    }
}
