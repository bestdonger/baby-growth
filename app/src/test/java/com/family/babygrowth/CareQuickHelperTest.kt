package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CareQuickHelper
import com.family.babygrowth.data.db.CareLog
import org.junit.Assert.assertEquals
import org.junit.Test

class CareQuickHelperTest {

    @Test
    fun emptyLogsReturnDefaultAmountsAndDefaults() {
        assertEquals(listOf(60, 90, 120), CareQuickHelper.topThreeMilkAmounts(emptyList()))
        assertEquals(CareKind.FORMULA, CareQuickHelper.preferredMilkKind(emptyList()))
        assertEquals("L", CareQuickHelper.nextBreastSide(emptyList()))
    }

    @Test
    fun topThreeIncludesLatestAmountAndMostFrequentSortedAscending() {
        val logs = listOf(
            // 历史高频 120(4次)、150(3次)、100(2次)，但刚刚最新一次涨到了 180ml
            CareLog(id = 1, childId = 1, kind = CareKind.FORMULA, start = 1000, amountMl = 120),
            CareLog(id = 2, childId = 1, kind = CareKind.FORMULA, start = 2000, amountMl = 120),
            CareLog(id = 3, childId = 1, kind = CareKind.FORMULA, start = 3000, amountMl = 120),
            CareLog(id = 4, childId = 1, kind = CareKind.FORMULA, start = 4000, amountMl = 120),
            CareLog(id = 5, childId = 1, kind = CareKind.FORMULA, start = 5000, amountMl = 150),
            CareLog(id = 6, childId = 1, kind = CareKind.FORMULA, start = 6000, amountMl = 150),
            CareLog(id = 7, childId = 1, kind = CareKind.FORMULA, start = 7000, amountMl = 150),
            CareLog(id = 8, childId = 1, kind = CareKind.FORMULA, start = 8000, amountMl = 100),
            CareLog(id = 9, childId = 1, kind = CareKind.FORMULA, start = 9000, amountMl = 100),
            CareLog(id = 10, childId = 1, kind = CareKind.BOTTLE, start = 10000, amountMl = 180),
        )
        // 最新 180 必入选 + 频次最高的 120 和 150 -> 升序 [120, 150, 180]
        assertEquals(listOf(120, 150, 180), CareQuickHelper.topThreeMilkAmounts(logs))
        assertEquals(CareKind.BOTTLE, CareQuickHelper.preferredMilkKind(logs))
    }

    @Test
    fun breastSideAlternatesLeftAndRight() {
        val afterLeft = listOf(CareLog(id = 1, childId = 1, kind = CareKind.BREAST, start = 1000, side = "L"))
        val afterRight = listOf(CareLog(id = 2, childId = 1, kind = CareKind.BREAST, start = 2000, side = "R"))
        assertEquals("R", CareQuickHelper.nextBreastSide(afterLeft))
        assertEquals("L", CareQuickHelper.nextBreastSide(afterRight))
    }

    @Test
    fun rhythmMilkSummaryFormatsAllCombinations() {
        assertEquals("喂奶 5次（母乳3次 · 240ml）", CareQuickHelper.formatRhythmMilkSummary(5, 3, 240))
        assertEquals("喂奶 3次（母乳3次）", CareQuickHelper.formatRhythmMilkSummary(3, 3, 0))
        assertEquals("喂奶 2次（240ml）", CareQuickHelper.formatRhythmMilkSummary(2, 0, 240))
        assertEquals("喂奶 0次", CareQuickHelper.formatRhythmMilkSummary(0, 0, 0))
        assertEquals("共 3 次", CareQuickHelper.formatSleepCaption(3))
        assertEquals("今日累计", CareQuickHelper.formatSleepCaption(0))
    }

    @Test
    fun todaySleepSummaryDeduplicatesOverlapAndCountsSessions() {
        val dayStart = 1_000_000L
        val hour = 3_600_000L
        val dayEnd = dayStart + 24 * hour
        val now = dayStart + 15 * hour
        val logs = listOf(
            // 跨午夜睡眠：昨晚 23:00 -> 今日 02:00（今日占 2h）
            CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = dayStart - hour, end = dayStart + 2 * hour),
            // 重叠小觉：10:00-11:00 与 10:30-11:30 合并为 1 次（90 分钟）
            CareLog(id = 2, childId = 1, kind = CareKind.SLEEP, start = dayStart + 10 * hour, end = dayStart + 11 * hour),
            CareLog(id = 3, childId = 1, kind = CareKind.SLEEP, start = dayStart + 10 * hour + hour / 2, end = dayStart + 11 * hour + hour / 2),
            // 刚刚开始的进行中睡眠（0ms）也立刻计为 1 次
            CareLog(id = 4, childId = 1, kind = CareKind.SLEEP, start = now, end = null),
        )
        val summary = CareQuickHelper.todaySleepSummary(logs, dayStart, dayEnd, now)
        assertEquals(210L, summary.minutes)
        assertEquals(3, summary.sessionCount)
    }

    @Test
    fun buildHomeHandover_keepsCrossMidnightAndActiveSleepContextVisible() {
        val minute = 60_000L
        val now = 1_750_000_000_000L
        val milk = CareLog(id = 10, childId = 1, kind = CareKind.FORMULA, start = now - 50 * minute, end = now - 50 * minute, amountMl = 150)
        val completedSleep = CareLog(id = 11, childId = 1, kind = CareKind.SLEEP, start = now - 150 * minute, end = now - 60 * minute)
        val diaper = CareLog(id = 12, childId = 1, kind = CareKind.DIAPER, start = now - 55 * minute, end = now - 55 * minute, diaper = "WET")

        // 1. 清醒态（含跨午夜场景）
        val awake = CareQuickHelper.buildHomeHandover(
            latestMilk = milk,
            activeSleeps = emptyList(),
            latestCompletedSleep = completedSleep,
            latestDiaper = diaper,
            nowMillis = now,
        )
        assertEquals("50分前", awake.milkElapsed)
        assertEquals("已清醒", awake.wakeLabel)
        assertEquals("1小时", awake.wakeElapsed)
        assertEquals("55分前", awake.diaperElapsed)

        // 2. 熟睡计时进行中：睡眠格显示正在睡觉，但喂奶与尿布依然完整可见不被遮挡
        val activeSleep = CareLog(id = 13, childId = 1, kind = CareKind.SLEEP, start = now - 75 * minute, end = null)
        val sleeping = CareQuickHelper.buildHomeHandover(
            latestMilk = milk,
            activeSleeps = listOf(activeSleep),
            latestCompletedSleep = completedSleep,
            latestDiaper = diaper,
            nowMillis = now,
        )
        assertEquals("50分前", sleeping.milkElapsed)
        assertEquals("正在睡觉", sleeping.wakeLabel)
        assertEquals("1h15m", sleeping.wakeElapsed)
        assertEquals("55分前", sleeping.diaperElapsed)

        // 3. 有结束时间的喂奶按结束时间计算距今间隔（与历史口径一致）
        val timedMilk = CareLog(
            id = 14,
            childId = 1,
            kind = CareKind.BREAST,
            start = now - 30 * minute,
            end = now - 10 * minute,
            side = "L",
        )
        val timedHandover = CareQuickHelper.buildHomeHandover(timedMilk, emptyList(), null, null, now)
        assertEquals("10分前", timedHandover.milkElapsed)

        // 4. 空状态优雅降级
        val empty = CareQuickHelper.buildHomeHandover(null, emptyList(), null, null, now)
        assertEquals("未记录", empty.milkElapsed)
        assertEquals("未记录", empty.wakeElapsed)
        assertEquals("未记录", empty.diaperElapsed)
    }
}
