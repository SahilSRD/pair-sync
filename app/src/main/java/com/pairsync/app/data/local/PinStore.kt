package com.pairsync.app.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Stores a salted SHA-256 hash of the local 4-digit PIN inside [EncryptedSharedPreferences] with
 * basic attempt throttling.
 *
 * Existing installs upgrading from v1.1.4 (which saved the raw PIN string) are transparently
 * migrated on the first successful unlock so users are never locked out.
 */
class PinStore(context: Context) {

    private val appContext = context.applicationContext
    private var fallbackUsed = false

    private val storage: SharedPreferences by lazy { createStorage() }

    /** True when the Android Keystore failed and a private fallback preference file is in use. */
    val isUsingFallbackStorage: Boolean
        get() {
            // Touch storage so initialization happens before reporting status.
            storage
            return fallbackUsed
        }

    /** True when a PIN has already been created (hashed or legacy raw). */
    fun hasPin(): Boolean =
        storage.getString(KEY_PIN_HASH, null)?.isNotBlank() == true ||
            storage.getString(KEY_LEGACY_PIN, null)?.isNotBlank() == true

    /** Persists a new PIN as a random-salted SHA-256 hash. */
    fun savePin(pin: String) {
        val salt = generateSalt()
        val hash = hashPin(salt, pin)
        storage.edit {
            putString(KEY_PIN_SALT, salt)
            putString(KEY_PIN_HASH, hash)
            remove(KEY_LEGACY_PIN)
            remove(KEY_FAILED_ATTEMPTS)
            remove(KEY_LOCKED_UNTIL_MS)
        }
    }

    /** Remaining lockout duration in whole seconds (`0` when unlocked for entry). */
    fun remainingLockoutSeconds(nowMs: Long = System.currentTimeMillis()): Int {
        val lockedUntil = storage.getLong(KEY_LOCKED_UNTIL_MS, 0L)
        if (lockedUntil <= nowMs) return 0
        return (((lockedUntil - nowMs) + 999L) / 1000L).toInt()
    }

    /**
     * Verifies [pin] against the stored hash (or legacy raw entry), applying escalating cooldowns
     * after repeated failures.
     */
    fun verifyPin(pin: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (remainingLockoutSeconds(nowMs) > 0) return false

        val storedSalt = storage.getString(KEY_PIN_SALT, null)
        val storedHash = storage.getString(KEY_PIN_HASH, null)
        val matched = when {
            !storedSalt.isNullOrBlank() && !storedHash.isNullOrBlank() -> {
                val actual = hashPin(storedSalt, pin).toByteArray(StandardCharsets.UTF_8)
                val expected = storedHash.toByteArray(StandardCharsets.UTF_8)
                MessageDigest.isEqual(actual, expected)
            }
            else -> {
                val legacy = storage.getString(KEY_LEGACY_PIN, null)
                val ok = legacy != null && legacy == pin
                if (ok) savePin(pin)
                ok
            }
        }

        if (matched) {
            storage.edit {
                remove(KEY_FAILED_ATTEMPTS)
                remove(KEY_LOCKED_UNTIL_MS)
            }
            return true
        }

        val attempts = storage.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        val cooldownMs = when {
            attempts >= 10 -> 120_000L
            attempts >= 5 -> 30_000L
            else -> 0L
        }
        storage.edit {
            putInt(KEY_FAILED_ATTEMPTS, attempts)
            if (cooldownMs > 0L) putLong(KEY_LOCKED_UNTIL_MS, nowMs + cooldownMs)
        }
        return false
    }

    /** Removes the stored PIN and lockout state. */
    fun clearPin() {
        storage.edit {
            remove(KEY_PIN_SALT)
            remove(KEY_PIN_HASH)
            remove(KEY_LEGACY_PIN)
            remove(KEY_FAILED_ATTEMPTS)
            remove(KEY_LOCKED_UNTIL_MS)
        }
    }

    private fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun hashPin(salt: String, pin: String): String {
        val payload = "$salt:$pin".toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(payload)
            .joinToString("") { "%02x".format(it) }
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
        fallbackUsed = true
        Log.w(TAG, "EncryptedSharedPreferences unavailable; falling back to private prefs", error)
        appContext.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private companion object {
        const val TAG = "PinStore"
        const val SECURE_PREFS_NAME = "pairsync_secure_prefs"
        const val FALLBACK_PREFS_NAME = "pairsync_secure_prefs_fallback"
        const val KEY_LEGACY_PIN = "local_pin"
        const val KEY_PIN_SALT = "local_pin_salt"
        const val KEY_PIN_HASH = "local_pin_hash"
        const val KEY_FAILED_ATTEMPTS = "pin_failed_attempts"
        const val KEY_LOCKED_UNTIL_MS = "pin_locked_until_ms"
    }
}
