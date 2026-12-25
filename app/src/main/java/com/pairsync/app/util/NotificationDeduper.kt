package com.pairsync.app.util

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Pure-Kotlin deduplication and text helpers shared by notification and SMS collectors.
 */
object NotificationDeduper {

    /**
     * Returns a stable SHA-256 hex key for the given parts after trimming and collapsing whitespace.
     */
    fun keyOf(vararg parts: String?): String {
        val normalized = parts.joinToString("|") { part ->
            part.orEmpty().trim().replace(WHITESPACE_REGEX, " ")
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Normalizes a phone address for cross-collector SMS deduplication (so `+91 98765-43210` and
     * `9876543210` from the broadcast vs telephony provider match).
     */
    fun normalizeAddress(address: String?): String {
        val raw = address.orEmpty().trim()
        val digits = raw.filter { it.isDigit() }
        return if (digits.length >= 7) digits.takeLast(10) else raw.lowercase()
    }

    /** Builds a deduplication key matching the same SMS across live broadcast and history sync. */
    fun smsFingerprint(address: String?, body: String?): String =
        keyOf("sms", normalizeAddress(address), body)

    /** Builds a deduplication key for repeated/updated app notifications. */
    fun notificationFingerprint(packageName: String, title: String, body: String): String =
        keyOf("notif", packageName.lowercase(), title, body)

    /**
     * Tracks recently processed keys within a sliding time window. Bounded by [maxEntries].
     */
    class RecentKeyCache(
        private val windowMs: Long,
        private val maxEntries: Int = 250
    ) {
        private val entries = LinkedHashMap<String, Long>()

        /**
         * Returns `true` when [key] has not been seen within [windowMs] (and records it).
         * Returns `false` when it is a duplicate inside the window.
         */
        @Synchronized
        fun markIfNew(key: String, nowMs: Long = System.currentTimeMillis()): Boolean {
            prune(nowMs)
            val previous = entries[key]
            if (previous != null && nowMs - previous < windowMs) {
                return false
            }
            entries[key] = nowMs
            trimToCap()
            return true
        }

        /** True when [key] was already recorded within [windowMs]. */
        @Synchronized
        fun wasSeenRecently(key: String, nowMs: Long = System.currentTimeMillis()): Boolean {
            prune(nowMs)
            val previous = entries[key] ?: return false
            return nowMs - previous < windowMs
        }

        /** Removes [key] so a failed operation can be retried immediately. */
        @Synchronized
        fun forget(key: String) {
            entries.remove(key)
        }

        @Synchronized
        fun clear() {
            entries.clear()
        }

        private fun prune(nowMs: Long) {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (nowMs - entry.value >= windowMs) {
                    iterator.remove()
                }
            }
        }

        private fun trimToCap() {
            while (entries.size > maxEntries) {
                val oldest = entries.keys.firstOrNull() ?: break
                entries.remove(oldest)
            }
        }
    }

    private val WHITESPACE_REGEX = Regex("\\s+")
}
