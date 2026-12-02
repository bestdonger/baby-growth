package com.family.babygrowth

import com.family.babygrowth.data.CareTimeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CareTimeHelperTest {

    @Test
    fun toAndFromEpochMillis_roundTripsAccurately() {
        val zone = ZoneId.of("Asia/Shanghai")
        val date = LocalDate.of(2026, 12, 1)
        val millis = CareTimeHelper.toEpochMillis(date, hour = 9, minute = 42, zoneId = zone)
        val parsed = CareTimeHelper.fromEpochMillis(millis, zoneId = zone)
        assertEquals(date, parsed.date)
        assertEquals(9, parsed.hour)
        assertEquals(42, parsed.minute)
    }

    @Test
    fun formatFriendly_distinguishesTodayYesterdaySameYearAndOtherYear() {
        val today = LocalDate.of(2026, 12, 1)
        assertEquals("今天 08:05", CareTimeHelper.formatFriendly(today, 8, 5, today))
        assertEquals("昨天 23:40", CareTimeHelper.formatFriendly(today.minusDays(1), 23, 40, today))
        assertEquals("11月25日 14:30", CareTimeHelper.formatFriendly(LocalDate.of(2026, 11, 25), 14, 30, today))
        assertEquals("2025-12-31 06:00", CareTimeHelper.formatFriendly(LocalDate.of(2025, 12, 31), 6, 0, today))
    }

    @Test
    fun isFutureTime_respectsOneMinuteTolerance() {
        val now = 1_796_092_800_000L
        assertFalse(CareTimeHelper.isFutureTime(now - 60_000L, now))
        assertFalse(CareTimeHelper.isFutureTime(now + 30_000L, now))
        assertFalse(CareTimeHelper.isFutureTime(now + 60_000L, now))
        assertTrue(CareTimeHelper.isFutureTime(now + 60_001L, now))
    }
}
