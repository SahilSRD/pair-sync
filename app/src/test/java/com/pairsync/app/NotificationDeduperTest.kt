package com.pairsync.app

import com.pairsync.app.util.NotificationDeduper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDeduperTest {

    @Test
    fun smsFingerprintMatchesFormattedAndRawPhoneNumbers() {
        val a = NotificationDeduper.smsFingerprint("+91 98765-43210", "Hey   there")
        val b = NotificationDeduper.smsFingerprint("9876543210", "Hey there")
        assertEquals(a, b)
    }

    @Test
    fun notificationFingerprintIgnoresCaseAndWhitespaceDiffs() {
        val a = NotificationDeduper.notificationFingerprint("com.WhatsApp", "Sam", "Hello\nworld")
        val b = NotificationDeduper.notificationFingerprint("com.whatsapp", " Sam ", "Hello world")
        assertEquals(a, b)
    }

    @Test
    fun recentKeyCacheDeduplicatesWithinWindowAndSupportsForget() {
        val cache = NotificationDeduper.RecentKeyCache(windowMs = 60_000L, maxEntries = 3)
        assertTrue(cache.markIfNew("k1", nowMs = 1_000L))
        assertFalse(cache.markIfNew("k1", nowMs = 30_000L))
        assertTrue(cache.wasSeenRecently("k1", nowMs = 30_000L))

        // After window expires, key is accepted again.
        assertTrue(cache.markIfNew("k1", nowMs = 62_000L))

        // Forgetting allows immediate retry.
        cache.forget("k1")
        assertFalse(cache.wasSeenRecently("k1", nowMs = 63_000L))
        assertTrue(cache.markIfNew("k1", nowMs = 63_000L))
    }
}
