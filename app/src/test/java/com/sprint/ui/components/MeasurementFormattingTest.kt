package com.sprint.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MeasurementFormattingTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val nowMs = ZonedDateTime.of(2026, 12, 29, 15, 30, 0, 0, zone)
        .toInstant().toEpochMilli()

    @Test
    fun todayUsesTodayPrefixAndMinutePrecision() {
        val epochMs = ZonedDateTime.of(2026, 12, 29, 8, 5, 59, 0, zone).toInstant().toEpochMilli()
        assertEquals("今天 08:05", formatFriendlyDateTime(epochMs, nowMs, zone))
    }

    @Test
    fun dayBoundaryIsEvaluatedInRequestedZone() {
        val utcMidnightPlusThirty = ZonedDateTime.of(2026, 12, 28, 16, 30, 0, 0, ZoneId.of("UTC"))
            .toInstant().toEpochMilli()
        assertEquals("今天 00:30", formatFriendlyDateTime(utcMidnightPlusThirty, nowMs, zone))

        val nowInUtc = ZonedDateTime.of(2026, 12, 29, 0, 10, 0, 0, ZoneId.of("UTC"))
            .toInstant().toEpochMilli()
        val justBeforeMidnightInZone = ZonedDateTime.of(2026, 12, 28, 23, 59, 0, 0, zone)
            .toInstant().toEpochMilli()
        assertEquals("12月28日 23:59", formatFriendlyDateTime(justBeforeMidnightInZone, nowInUtc, zone))
    }

    @Test
    fun sameYearOmitsYearAndOtherYearOmitsTime() {
        val sameYear = ZonedDateTime.of(2026, 5, 4, 6, 7, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("5月4日 06:07", formatFriendlyDateTime(sameYear, nowMs, zone))

        val lastYear = ZonedDateTime.of(2025, 12, 31, 23, 58, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("2025年12月31日", formatFriendlyDateTime(lastYear, nowMs, zone))
    }
}
