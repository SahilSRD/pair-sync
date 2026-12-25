package com.pairsync.app

import com.pairsync.app.util.TimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TimeUtilsTest {

    @Test
    fun relativeTimeUsesCompactUnits() {
        val now = Instant.parse("2024-05-01T12:00:00Z")
        assertEquals("now", TimeUtils.relativeTime("2024-05-01T11:59:30Z", now))
        assertEquals("5m", TimeUtils.relativeTime("2024-05-01T11:55:00Z", now))
        assertEquals("3h", TimeUtils.relativeTime("2024-05-01T09:00:00Z", now))
    }

    @Test
    fun onlineWindowIsFiveMinutesWithSmallClockSkewTolerance() {
        val now = Instant.parse("2024-05-01T12:00:00Z")
        assertTrue(TimeUtils.isOnline("2024-05-01T11:58:00Z", now))
        assertTrue(TimeUtils.isOnline("2024-05-01T12:00:30Z", now))
        assertFalse(TimeUtils.isOnline("2024-05-01T12:02:00Z", now))
        assertFalse(TimeUtils.isOnline("2024-05-01T11:50:00Z", now))
    }

    @Test
    fun dayBucketLabelGroupsTodayYesterdayAndEarlier() {
        val now = Instant.parse("2024-05-10T12:00:00Z")
        assertEquals("Today", TimeUtils.dayBucketLabel("2024-05-10T09:00:00Z", now))
        assertEquals("Yesterday", TimeUtils.dayBucketLabel("2024-05-09T12:00:00Z", now))
        assertEquals("Earlier", TimeUtils.dayBucketLabel("bad-date", now))
    }

    @Test
    fun malformedTimestampsAreIgnored() {
        assertEquals(null, TimeUtils.parseIso("not-a-date"))
        assertEquals("", TimeUtils.relativeTime(null))
    }
}
