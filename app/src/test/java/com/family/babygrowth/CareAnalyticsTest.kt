package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.ui.care.CareAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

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

    @Test
    fun sevenDaySleepPatternComputesNightlyLongestUninterruptedSleepCorrectly() {
        val today = LocalDate.of(2026, 12, 7)
        val d0 = today.minusDays(6) // 2026-12-01
        val d1 = today.minusDays(5) // 2026-12-02
        val d2 = today.minusDays(4) // 2026-12-03
        val d3 = today.minusDays(3) // 2026-12-04
        val d4 = today.minusDays(2) // 2026-12-05
        val d5 = today.minusDays(1) // 2026-12-06
        val now = ms(today, 14, 0)

        val logs = listOf(
            // 夜窗 d0: (d0-1) 20:00 ~ d0 08:00 -> 19:00..02:30 (裁剪为 20:00..02:30 = 390m)
            CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = ms(d0.minusDays(1), 19, 0), end = ms(d0, 2, 30)),
            // 夜窗 d1: 两段重叠（21:00..01:00 与 00:30..04:00 -> 合并连续 420m）+ 一段 1 分钟间隔后的 04:01..06:00（119m）
            CareLog(id = 2, childId = 1, kind = CareKind.SLEEP, start = ms(d0, 21, 0), end = ms(d1, 1, 0)),
            CareLog(id = 3, childId = 1, kind = CareKind.SLEEP, start = ms(d1, 0, 30), end = ms(d1, 4, 0)),
            CareLog(id = 4, childId = 1, kind = CareKind.SLEEP, start = ms(d1, 4, 1), end = ms(d1, 6, 0)),
            // 夜窗 d2: 两段首尾无缝相接（22:00..01:00 与 01:00..05:00 -> 合并连续 420m）
            CareLog(id = 5, childId = 1, kind = CareKind.SLEEP, start = ms(d1, 22, 0), end = ms(d2, 1, 0)),
            CareLog(id = 6, childId = 1, kind = CareKind.SLEEP, start = ms(d2, 1, 0), end = ms(d2, 5, 0)),
            // 夜窗 d3: 精确边界 20:00..08:00 (720m) + 异常零长/倒置/未来睡眠（必须被忽略）
            CareLog(id = 7, childId = 1, kind = CareKind.SLEEP, start = ms(d2, 20, 0), end = ms(d3, 8, 0)),
            CareLog(id = 8, childId = 1, kind = CareKind.SLEEP, start = ms(d3, 2, 0), end = ms(d3, 2, 0)),
            CareLog(id = 9, childId = 1, kind = CareKind.SLEEP, start = ms(d3, 3, 0), end = ms(d3, 1, 0)),
            CareLog(id = 10, childId = 1, kind = CareKind.SLEEP, start = ms(today, 21, 0), end = ms(today, 22, 0)),
            // 夜窗 d4: 白天小睡不计入夜间连续睡
            CareLog(id = 11, childId = 1, kind = CareKind.SLEEP, start = ms(d4, 13, 0), end = ms(d4, 15, 0)),
            // 夜窗 d5: 仅 1 毫秒间隔应打断连续（22:00..01:00 与 01:00:00.001..03:30 -> 最长 180m）
            CareLog(id = 12, childId = 1, kind = CareKind.SLEEP, start = ms(d4, 22, 0), end = ms(d5, 1, 0)),
            CareLog(id = 13, childId = 1, kind = CareKind.SLEEP, start = ms(d5, 1, 0) + 1L, end = ms(d5, 3, 30)),
            // 夜窗 today: 23:00..06:30 (450m)
            CareLog(id = 14, childId = 1, kind = CareKind.SLEEP, start = ms(d5, 23, 0), end = ms(today, 6, 30)),
        )

        // 查询起点缓冲必须覆盖 (today - 7) 20:00
        assertEquals(ms(d0.minusDays(1), 20, 0), CareAnalytics.sevenDayQueryStartMillis(today, zone))

        val pattern = CareAnalytics.buildSevenDaySleepPattern(logs, today, now, zone)
        assertEquals(7, pattern.rows.size)
        assertEquals(390L, pattern.rows[0].longestNightSleepMinutes)
        assertEquals(420L, pattern.rows[1].longestNightSleepMinutes)
        assertEquals(420L, pattern.rows[2].longestNightSleepMinutes)
        assertEquals(720L, pattern.rows[3].longestNightSleepMinutes)
        assertEquals(0L, pattern.rows[4].longestNightSleepMinutes)
        assertEquals(180L, pattern.rows[5].longestNightSleepMinutes)
        assertEquals(450L, pattern.rows[6].longestNightSleepMinutes)
        assertEquals(720L, pattern.bestNightMinutes)
        assertEquals((390L + 420L + 420L + 720L + 180L + 450L) / 6L, pattern.avgNightMinutes)
        assertFalse(pattern.rows.any { it.longestIncludesActive })
        assertFalse(pattern.rows.any { it.isNightOngoing })
    }

    @Test
    fun sevenDaySleepPatternMarksActiveNightSleepProvisionalAndPreEightAmIncomplete() {
        val today = LocalDate.of(2026, 12, 7)
        val yesterday = today.minusDays(1)
        // 当前凌晨 05:30，宝宝自昨晚 22:00 起仍在睡（进行中）
        val now = ms(today, 5, 30)
        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = ms(yesterday, 22, 0), end = null),
        )
        val pattern = CareAnalytics.buildSevenDaySleepPattern(logs, today, now, zone)
        val todayRow = pattern.rows.last()
        assertEquals(450L, todayRow.longestNightSleepMinutes)
        assertTrue(todayRow.longestIncludesActive)
        assertTrue(todayRow.isNightOngoing)

        // 若凌晨 05:30 暂无记录，应标记统计中（isNightOngoing = true, longestNightSleepMinutes = 0）
        val emptyPattern = CareAnalytics.buildSevenDaySleepPattern(emptyList(), today, now, zone)
        val emptyTodayRow = emptyPattern.rows.last()
        assertEquals(0L, emptyTodayRow.longestNightSleepMinutes)
        assertFalse(emptyTodayRow.longestIncludesActive)
        assertTrue(emptyTodayRow.isNightOngoing)
    }

    @Test
    fun sevenDaySleepPatternHandlesDstSpringForwardAndFallBackAccurately() {
        val nyZone = ZoneId.of("America/New_York")
        // Spring forward: 2025-03-09 (02:00 跳至 03:00)，20:00..08:00 实际仅 11 小时 = 660 分钟
        val springDay = LocalDate.of(2025, 3, 9)
        val springStart = ZonedDateTime.of(2025, 3, 8, 20, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        val springEnd = ZonedDateTime.of(2025, 3, 9, 8, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        val springNow = ZonedDateTime.of(2025, 3, 9, 12, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        val springPattern = CareAnalytics.buildSevenDaySleepPattern(
            logs = listOf(CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = springStart, end = springEnd)),
            endDate = springDay,
            nowMillis = springNow,
            zone = nyZone,
        )
        assertEquals(660L, springPattern.rows.last().longestNightSleepMinutes)

        // Fall back: 2025-11-02 (01:00..02:00 重复)，20:00..08:00 实际 13 小时 = 780 分钟
        val fallDay = LocalDate.of(2025, 11, 2)
        val fallStart = ZonedDateTime.of(2025, 11, 1, 20, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        val fallEnd = ZonedDateTime.of(2025, 11, 2, 8, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        val fallNow = ZonedDateTime.of(2025, 11, 2, 12, 0, 0, 0, nyZone).toInstant().toEpochMilli()
        val fallPattern = CareAnalytics.buildSevenDaySleepPattern(
            logs = listOf(CareLog(id = 2, childId = 1, kind = CareKind.SLEEP, start = fallStart, end = fallEnd)),
            endDate = fallDay,
            nowMillis = fallNow,
            zone = nyZone,
        )
        assertEquals(780L, fallPattern.rows.last().longestNightSleepMinutes)

        // 午夜夏令时跳时（America/Havana 2025-03-09 00:00 直接跳至 01:00）：跨午夜睡眠起点必须投射在 1.0f 而非不存在的 0.0f
        val havanaZone = ZoneId.of("America/Havana")
        val havanaDay = LocalDate.of(2025, 3, 9)
        val havanaStart = ZonedDateTime.of(2025, 3, 8, 22, 0, 0, 0, havanaZone).toInstant().toEpochMilli()
        val havanaEnd = ZonedDateTime.of(2025, 3, 9, 4, 0, 0, 0, havanaZone).toInstant().toEpochMilli()
        val havanaNow = ZonedDateTime.of(2025, 3, 9, 12, 0, 0, 0, havanaZone).toInstant().toEpochMilli()
        val havanaPattern = CareAnalytics.buildSevenDaySleepPattern(
            logs = listOf(CareLog(id = 3, childId = 1, kind = CareKind.SLEEP, start = havanaStart, end = havanaEnd)),
            endDate = havanaDay,
            nowMillis = havanaNow,
            zone = havanaZone,
        )
        val havanaRow = havanaPattern.rows.last()
        assertEquals(1, havanaRow.completedSpans.size)
        assertEquals(1.0f, havanaRow.completedSpans.first().startHour, 0.01f)
        assertEquals(4.0f, havanaRow.completedSpans.first().endHour, 0.01f)
        assertEquals(300L, havanaRow.longestNightSleepMinutes) // 22:00..24:00 (2h) + 01:00..04:00 (3h) = 5h = 300m
    }

    @Test
    fun summarizeSevenDayAverage_excludesBlankAndIncompleteTodayAndHandlesBreastOnly() {
        val today = LocalDate.of(2026, 6, 10)
        // 仅 2 个已完成日有瓶喂（600ml、800ml），今日未结束仅 120ml，其余 4 天空白 -> 均值应为 700ml 而非 (600+800+120)/7=217ml
        val bottleTrend = listOf(
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(6), 0, 0, 0L, 0),
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(5), 0, 0, 0L, 0),
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(4), 0, 0, 0L, 0),
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(3), 0, 0, 0L, 0),
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(2), 600, 5, 660L, 0),
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(1), 800, 6, 780L, 0),
            com.family.babygrowth.ui.care.DailyTrend(today, 120, 1, 90L, 0),
        )
        assertEquals(
            "过去 2 个记录日日均 700 ml（不含今日）",
            CareAnalytics.summarizeSevenDayAverage(bottleTrend, today, isMilk = true),
        )
        assertEquals(
            "过去 2 个记录日日均睡眠 12小时（不含今日）",
            CareAnalytics.summarizeSevenDayAverage(bottleTrend, today, isMilk = false),
        )

        // 纯母乳亲喂（milkMl == 0，breastCount > 0）应显示日均亲喂次数而非 0 ml
        val breastOnlyTrend = listOf(
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(2), 0, 8, 600L, 8),
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(1), 0, 9, 660L, 9),
            com.family.babygrowth.ui.care.DailyTrend(today, 0, 2, 120L, 2),
        )
        assertEquals(
            "过去 2 个记录日日均亲喂 8.5 次（纯亲喂未计 ml）",
            CareAnalytics.summarizeSevenDayAverage(breastOnlyTrend, today, isMilk = true),
        )

        // 混合场景：1 天瓶喂 600ml + 1 天纯亲喂，应明确标注为「计 ml 日」并提示另有纯亲喂日
        val mixedTrend = listOf(
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(2), 600, 4, 600L, 0),
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(1), 0, 6, 600L, 6),
            com.family.babygrowth.ui.care.DailyTrend(today, 100, 1, 90L, 0),
        )
        assertEquals(
            "过去 1 个计 ml 日日均 600 ml（另有 1 天纯亲喂，不含今日）",
            CareAnalytics.summarizeSevenDayAverage(mixedTrend, today, isMilk = true),
        )

        // 仅今日有记录
        val todayOnly = listOf(
            com.family.babygrowth.ui.care.DailyTrend(today.minusDays(1), 0, 0, 0L, 0),
            com.family.babygrowth.ui.care.DailyTrend(today, 150, 1, 90L, 0),
        )
        assertEquals(
            "仅今日有记录（满 1 个完整自然日后计算日均）",
            CareAnalytics.summarizeSevenDayAverage(todayOnly, today, isMilk = true),
        )
    }
}
