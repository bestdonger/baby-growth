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

    @Test
    fun resolveActiveSleepStartMillis_preservesPastClampsToleranceRejectsFarFuture() {
        val now = 1_796_092_800_000L
        // 历史入睡时刻原样保留（如 10 分钟前 / 手动选择更早时刻）
        assertEquals(now - 600_000L, CareTimeHelper.resolveActiveSleepStartMillis(now - 600_000L, now))
        assertEquals(now, CareTimeHelper.resolveActiveSleepStartMillis(now, now))
        // 60s 容差内略晚于当前时刻 -> 钳位到 now，避免计时卡在 00:00
        assertEquals(now, CareTimeHelper.resolveActiveSleepStartMillis(now + 30_000L, now))
        assertEquals(now, CareTimeHelper.resolveActiveSleepStartMillis(now + 60_000L, now))
        // 超过 60s 未来容差 -> 拒绝
        assertEquals(null, CareTimeHelper.resolveActiveSleepStartMillis(now + 60_001L, now))
    }

    @Test
    fun formatSleepStartShort_handlesTodayYesterdayAndEarlierDates() {
        val zone = ZoneId.of("Asia/Shanghai")
        val today = LocalDate.of(2026, 12, 6)
        val todayMs = CareTimeHelper.toEpochMillis(today, 21, 35, zone)
        val yesterdayMs = CareTimeHelper.toEpochMillis(today.minusDays(1), 23, 40, zone)
        val sameYearMs = CareTimeHelper.toEpochMillis(LocalDate.of(2026, 11, 25), 14, 5, zone)
        val prevYearMs = CareTimeHelper.toEpochMillis(LocalDate.of(2025, 12, 31), 6, 0, zone)

        assertEquals("21:35", CareTimeHelper.formatSleepStartShort(todayMs, today, zone))
        assertEquals("昨天 23:40", CareTimeHelper.formatSleepStartShort(yesterdayMs, today, zone))
        assertEquals("11月25日 14:05", CareTimeHelper.formatSleepStartShort(sameYearMs, today, zone))
        assertEquals("2025-12-31 06:00", CareTimeHelper.formatSleepStartShort(prevYearMs, today, zone))
    }

    @Test
    fun nextSecondTickDelayMs_alignsToStartBoundaryAndHandlesFutureStart() {
        val start = 1_796_092_800_250L
        // 恰好整秒 -> 等 1000ms
        assertEquals(1_000L, CareTimeHelper.nextSecondTickDelayMs(start, start))
        // 过了 320ms -> 等 680ms 对齐下一整秒
        assertEquals(680L, CareTimeHelper.nextSecondTickDelayMs(start, start + 320L))
        // 距离下一秒仅 10ms -> 最小 50ms 保护
        assertEquals(50L, CareTimeHelper.nextSecondTickDelayMs(start, start + 990L))
        // 异常未来起点 -> 安全步进
        assertEquals(1_000L, CareTimeHelper.nextSecondTickDelayMs(start + 5_000L, start))
        assertEquals(300L, CareTimeHelper.nextSecondTickDelayMs(start + 300L, start))
        assertEquals(50L, CareTimeHelper.nextSecondTickDelayMs(start + 10L, start))

        // 秒级累计时长（含跨午夜、超 24 小时、未来起点钳位为 0）
        assertEquals(0L, CareTimeHelper.elapsedSeconds(start + 5_000L, start))
        assertEquals(0L, CareTimeHelper.elapsedSeconds(start, start + 999L))
        assertEquals(1L, CareTimeHelper.elapsedSeconds(start, start + 1_000L))
        assertEquals(12_600L, CareTimeHelper.elapsedSeconds(start, start + 210L * 60_000L))
        assertEquals(94_500L, CareTimeHelper.elapsedSeconds(start, start + 26L * 3_600_000L + 15L * 60_000L))
    }
}
