package com.pairsync.app.util

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Pure-Kotlin helper that verifies the hidden letter-composer passphrase against a salted
 * SHA-256 hash baked into `BuildConfig`. No plaintext passphrase ever lives in the repository.
 */
object SecretLetterAuth {

    /** True when both a non-blank salt and a valid 64-character hex SHA-256 hash are configured. */
    fun isConfigured(salt: String, expectedHashHex: String): Boolean {
        val cleanHash = expectedHashHex.trim().lowercase()
        return salt.isNotBlank() &&
            cleanHash.length == 64 &&
            cleanHash.all { it in '0'..'9' || it in 'a'..'f' }
    }

    /**
     * Computes `SHA-256("$salt:$passphrase")` encoded as lowercase hex.
     * Both sides trim leading/trailing whitespace so soft-keyboard trailing spaces do not fail.
     */
    fun hash(salt: String, passphrase: String): String {
        val payload = "${salt.trim()}:${passphrase.trim()}".toByteArray(StandardCharsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Constant-time verification of [candidate] against [expectedHashHex]. */
    fun verify(candidate: String, salt: String, expectedHashHex: String): Boolean {
        if (!isConfigured(salt, expectedHashHex)) return false
        if (candidate.isBlank()) return false
        val actualBytes = hash(salt, candidate).toByteArray(StandardCharsets.UTF_8)
        val expectedBytes = expectedHashHex.trim().lowercase().toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.isEqual(actualBytes, expectedBytes)
    }
}
