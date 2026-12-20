package com.healthplus.statistics

import com.healthplus.common.error.ApiException
import com.healthplus.statistics.domain.DateRange
import com.healthplus.statistics.dashboard.Buckets
import com.healthplus.statistics.dashboard.Granularity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class BucketsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = ZonedDateTime.of(2026, 12, 16, 14, 30, 0, 0, zone)

    @Test
    fun `today is hourly up to the current hour`() {
        val b = Buckets.of(DateRange.TODAY, now)
        assertEquals(Granularity.HOUR, b.granularity)
        assertEquals(15, b.labels.size)
    }

    @Test
    fun `yesterday is 24 hours`() {
        val b = Buckets.of(DateRange.YESTERDAY, now)
        assertEquals(Granularity.HOUR, b.granularity)
        assertEquals(24, b.labels.size)
        assertEquals(LocalDate.of(2026, 12, 15), b.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 16), b.end.toLocalDate())
    }

    @Test
    fun `last 90 days is daily`() {
        val b = Buckets.of(DateRange.LAST_90_DAYS, now)
        assertEquals(Granularity.DAY, b.granularity)
        assertEquals(90, b.labels.size)
    }

    @Test
    fun `custom range across years labels the year and clamps the end to today`() {
        val b = Buckets.of(DateRange.CUSTOM, now, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31))
        assertEquals(Granularity.DAY, b.granularity)
        assertEquals(16, b.labels.size)
        assertEquals("12-01", b.labels.first())
        val across = Buckets.of(DateRange.CUSTOM, now, LocalDate.of(2025, 12, 20), LocalDate.of(2026, 1, 10))
        assertEquals("2025-12-20", across.labels.first())
    }

    @Test
    fun `long custom range is monthly`() {
        val b = Buckets.of(DateRange.CUSTOM, now, LocalDate.of(2026, 1, 15), LocalDate.of(2026, 12, 16))
        assertEquals(Granularity.MONTH, b.granularity)
        assertEquals(12, b.labels.size)
        assertEquals("2026-01", b.labels.first())
        assertEquals(0, b.indexOf(ZonedDateTime.of(2026, 1, 31, 23, 0, 0, 0, zone).toInstant()))
        assertEquals(11, b.indexOf(ZonedDateTime.of(2026, 12, 16, 9, 0, 0, 0, zone).toInstant()))
    }

    @Test
    fun `single custom day is hourly`() {
        val b = Buckets.of(DateRange.CUSTOM, now, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10))
        assertEquals(Granularity.HOUR, b.granularity)
        assertEquals(24, b.labels.size)
    }

    @Test
    fun `invalid custom ranges are refused`() {
        assertThrows<ApiException> { Buckets.of(DateRange.CUSTOM, now) }
        assertThrows<ApiException> { Buckets.of(DateRange.CUSTOM, now, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 1)) }
        assertThrows<ApiException> { Buckets.of(DateRange.CUSTOM, now, LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 25)) }
        assertThrows<ApiException> { Buckets.of(DateRange.CUSTOM, now, LocalDate.of(2023, 1, 1), LocalDate.of(2026, 12, 1)) }
    }
}
