package com.pairsync.app.util

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Small helpers to turn the ISO-8601 timestamps stored by Postgres into readable text. */
object TimeUtils {

    private val clockFormatter: DateTimeFormatter
        get() = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
    private val dayFormatter: DateTimeFormatter
        get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    private val fullFormatter: DateTimeFormatter
        get() = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault())

    /** Parses a Postgres `timestamptz` value, returning null when it is absent or malformed. */
    fun parseIso(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return runCatching { Instant.parse(value) }
            .recoverCatching { java.time.OffsetDateTime.parse(value).toInstant() }
            .recoverCatching { java.time.LocalDateTime.parse(value).atZone(ZoneId.systemDefault()).toInstant() }
            .getOrNull()
    }

    /** Compact relative time such as `now`, `4m`, `3h`, `2d`. */
    fun relativeTime(value: String?, now: Instant = Instant.now()): String {
        val instant = parseIso(value) ?: return ""
        val seconds = Duration.between(instant, now).seconds
        return when {
            seconds < 60 -> "now"
            seconds < 3600 -> "${seconds / 60}m"
            seconds < 86_400 -> "${seconds / 3600}h"
            seconds < 172_800 -> "1d"
            seconds < 604_800 -> "${seconds / 86_400}d"
            else -> dayFormatter.format(instant.atZone(ZoneId.systemDefault()))
        }
    }

    /** Human readable "last seen" label used in the top bar. */
    fun lastSeenLabel(value: String?, now: Instant = Instant.now()): String {
        val instant = parseIso(value) ?: return "never"
        val seconds = Duration.between(instant, now).seconds
        return when {
            seconds < 60 -> "online now"
            seconds < 3600 -> "last seen ${seconds / 60}m ago"
            seconds < 86_400 -> "last seen ${seconds / 3600}h ago"
            seconds < 604_800 -> "last seen ${seconds / 86_400}d ago"
            else -> "last seen ${dayFormatter.format(instant.atZone(ZoneId.systemDefault()))}"
        }
    }

    /** True when the timestamp is recent enough to be considered online (tolerating minor clock skew). */
    fun isOnline(value: String?, now: Instant = Instant.now()): Boolean {
        val instant = parseIso(value) ?: return false
        val diffMs = Duration.between(instant, now).toMillis()
        return diffMs in -FORWARD_SKEW_TOLERANCE_MS..Constants.ONLINE_WINDOW_MS
    }

    /** Human-readable day header (`Today`, `Yesterday`, or `d MMM yyyy`) for Activity feed grouping. */
    fun dayBucketLabel(value: String?, now: Instant = Instant.now()): String {
        val instant = parseIso(value) ?: return "Earlier"
        val zone = ZoneId.systemDefault()
        val targetDate = instant.atZone(zone).toLocalDate()
        val today = now.atZone(zone).toLocalDate()
        return when (targetDate) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()).format(targetDate)
        }
    }

    /** Absolute clock time of an ISO timestamp, e.g. `14:32`. */
    fun clock(value: String?): String {
        val instant = parseIso(value) ?: return ""
        return clockFormatter.format(instant.atZone(ZoneId.systemDefault()))
    }

    /** Full date + time of an ISO timestamp. */
    fun full(value: String?): String {
        val instant = parseIso(value) ?: return ""
        return fullFormatter.format(instant.atZone(ZoneId.systemDefault()))
    }

    private const val FORWARD_SKEW_TOLERANCE_MS = 60_000L
}
