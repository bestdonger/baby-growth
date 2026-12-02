package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.ui.care.CareAnalytics
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class CareAnalyticsTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun ms(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun overnightSleepClipsAccuratelyAcrossMidnight() {
        val d1 = LocalDate.of(2026, 11, 29)
        val d2 = LocalDate.of(2026, 11, 30)
        // 22:00 睡到次日 06:30（跨午夜：d1 占 2 小时，d2 占 6.5 小时）
        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = ms(d1, 22, 0), end = ms(d2, 6, 30)),
            CareLog(id = 2, childId = 1, kind = CareKind.BOTTLE, start = ms(d2, 7, 0), end = ms(d2, 7, 0), amountMl = 150),
            CareLog(id = 3, childId = 1, kind = CareKind.FORMULA, start = ms(d2, 11, 30), end = ms(d2, 11, 30), amountMl = 120),
            CareLog(id = 4, childId = 1, kind = CareKind.BREAST, start = ms(d2, 9, 0), end = ms(d2, 9, 0), side = "L"),
            CareLog(id = 5, childId = 1, kind = CareKind.DIAPER, start = ms(d2, 8, 0), end = ms(d2, 8, 0), diaper = "WET"),
        )

        val r1 = CareAnalytics.buildDayRhythm(logs, d1, ms(d2, 18, 0), zone)
        assertEquals(120L, r1.sleepMinutes)
        assertEquals(1, r1.sleepSpans.size)
        assertEquals(22f, r1.sleepSpans[0].startHour, 0.01f)
        assertEquals(24f, r1.sleepSpans[0].endHour, 0.01f)

        val r2 = CareAnalytics.buildDayRhythm(logs, d2, ms(d2, 18, 0), zone)
        assertEquals(390L, r2.sleepMinutes)
        assertEquals(0f, r2.sleepSpans[0].startHour, 0.01f)
        assertEquals(6.5f, r2.sleepSpans[0].endHour, 0.01f)
        assertEquals(3, r2.milkCount)
        assertEquals(1, r2.breastCount)
        assertEquals(270, r2.milkMl)
        assertEquals(1, r2.diaperCount)
    }

    @Test
    fun sevenDayTrendReturnsOrderedSevenDays() {
        val end = LocalDate.of(2026, 11, 30)
        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.BOTTLE, start = ms(end.minusDays(6), 9, 0), end = ms(end.minusDays(6), 9, 0), amountMl = 100),
            CareLog(id = 2, childId = 1, kind = CareKind.BOTTLE, start = ms(end, 10, 0), end = ms(end, 10, 0), amountMl = 180),
        )
        val trend = CareAnalytics.buildSevenDayTrend(logs, end, ms(end, 18, 0), zone)
        assertEquals(7, trend.size)
        assertEquals(end.minusDays(6), trend.first().date)
        assertEquals(end, trend.last().date)
        assertEquals(100, trend.first().milkMl)
        assertEquals(180, trend.last().milkMl)
    }

    @Test
    fun overlappingSleepIntervalsCountSharedTimeOnlyOnce() {
        val d = LocalDate.of(2026, 12, 1)
        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = ms(d, 10, 0), end = ms(d, 11, 0)),
            CareLog(id = 2, childId = 1, kind = CareKind.SLEEP, start = ms(d, 10, 30), end = ms(d, 11, 30)),
        )
        val r = CareAnalytics.buildDayRhythm(logs, d, ms(d, 18, 0), zone)
        assertEquals(90L, r.sleepMinutes)
        assertEquals(1, r.sleepSpans.size)
        assertEquals(10f, r.sleepSpans[0].startHour, 0.01f)
        assertEquals(11.5f, r.sleepSpans[0].endHour, 0.01f)
    }

    @Test
    fun overlappingSleepAcrossFallBackPreservesVisibleCoverage() {
        val nyZone = ZoneId.of("America/New_York")
        val fallBackDay = LocalDate.of(2025, 11, 2)
        // 00:45 EDT -> 01:55 EDT 与 01:30 EDT -> 第二次 01:30 EST（跨夏令时回拨）合并后共 105 分钟
        val start1 = java.time.ZonedDateTime.of(2025, 11, 2, 0, 45, 0, 0, nyZone).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        val end1 = java.time.ZonedDateTime.of(2025, 11, 2, 1, 55, 0, 0, nyZone).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        val start2 = java.time.ZonedDateTime.of(2025, 11, 2, 1, 30, 0, 0, nyZone).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        val end2 = java.time.ZonedDateTime.of(2025, 11, 2, 1, 30, 0, 0, nyZone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        val noon = java.time.ZonedDateTime.of(2025, 11, 2, 12, 0, 0, 0, nyZone).toInstant().toEpochMilli()

        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = start1, end = end1),
            CareLog(id = 2, childId = 1, kind = CareKind.SLEEP, start = start2, end = end2),
        )
        val r = CareAnalytics.buildDayRhythm(logs, fallBackDay, noon, nyZone)
        assertEquals(105L, r.sleepMinutes)
        assertEquals(2, r.sleepSpans.size)
        assertEquals(0.75f, r.sleepSpans[0].startHour, 0.01f)
        assertEquals(2.0f, r.sleepSpans[0].endHour, 0.01f)
        assertEquals(1.0f, r.sleepSpans[1].startHour, 0.01f)
        assertEquals(1.5f, r.sleepSpans[1].endHour, 0.01f)
    }
}
