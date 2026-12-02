package com.family.babygrowth.data

import com.family.babygrowth.data.db.CareLog

/**
 * 快捷照护纯逻辑辅助：
 * - 从最近喂奶记录中动态提炼 3 个常用奶量；
 * - 记忆最近一次瓶喂类型（配方奶 / 瓶喂母乳）；
 * - 自动交替推荐下次亲喂侧别（左 <-> 右）。
 */
object CareQuickHelper {
    val DEFAULT_MILK_AMOUNTS = listOf(60, 90, 120)

    fun topThreeMilkAmounts(recentMilkLogs: List<CareLog>): List<Int> {
        // 仅统计带正整数奶量的记录（假设已按 start 倒序，仍显式按 start 倒序排序保证稳定）
        val withAmount = recentMilkLogs
            .filter { (it.kind == CareKind.BOTTLE || it.kind == CareKind.FORMULA) && (it.amountMl ?: 0) > 0 }
            .sortedByDescending { it.start }

        if (withAmount.isEmpty()) return DEFAULT_MILK_AMOUNTS

        val chosen = linkedSetOf<Int>()
        // 1. 最近一次记录的奶量必入选（宝宝刚涨奶量时立刻出现在快捷键）
        chosen.add(withAmount.first().amountMl!!)

        // 2. 其余按出现频次降序、最近出现时间降序选出 Top 3
        val freq = withAmount.groupingBy { it.amountMl!! }.eachCount()
        val latestTime = mutableMapOf<Int, Long>()
        for (log in withAmount) {
            val ml = log.amountMl!!
            if (ml !in latestTime) latestTime[ml] = log.start
        }
        val ranked = freq.keys.sortedWith(
            compareByDescending<Int> { freq[it] ?: 0 }
                .thenByDescending { latestTime[it] ?: 0L }
                .thenBy { it }
        )
        for (ml in ranked) {
            if (chosen.size >= 3) break
            chosen.add(ml)
        }

        // 3. 不足 3 个时从默认值补齐
        for (fallback in DEFAULT_MILK_AMOUNTS) {
            if (chosen.size >= 3) break
            chosen.add(fallback)
        }

        return chosen.sorted()
    }

    fun preferredMilkKind(recentMilkLogs: List<CareLog>): String {
        val latest = recentMilkLogs
            .filter { it.kind == CareKind.BOTTLE || it.kind == CareKind.FORMULA }
            .maxByOrNull { it.start }
        return latest?.kind ?: CareKind.FORMULA
    }

    fun nextBreastSide(recentMilkLogs: List<CareLog>): String {
        val latest = recentMilkLogs
            .filter { it.kind == CareKind.BREAST }
            .maxByOrNull { it.start }
        return when (latest?.side) {
            "L" -> "R"
            "R" -> "L"
            else -> "L"
        }
    }

    data class DailySleepSummary(
        val minutes: Long,
        val sessionCount: Int,
    )

    /** 汇总指定日窗口内的有效睡眠时长与去重后的睡眠次数 */
    fun todaySleepSummary(
        logs: List<CareLog>,
        dayStart: Long,
        dayEnd: Long,
        nowMillis: Long,
    ): DailySleepSummary {
        val effectiveCap = minOf(dayEnd, nowMillis)
        val intervals = logs
            .filter { it.kind == CareKind.SLEEP }
            .mapNotNull { log ->
                val s = maxOf(log.start, dayStart)
                val e = minOf(log.end ?: effectiveCap, dayEnd)
                when {
                    e > s -> s to e
                    log.end == null && log.start < dayEnd && nowMillis >= dayStart && nowMillis >= log.start -> s to s
                    else -> null
                }
            }
            .sortedWith(compareBy<Pair<Long, Long>> { it.first }.thenBy { it.second })

        if (intervals.isEmpty()) return DailySleepSummary(0L, 0)

        var totalMs = 0L
        var sessions = 0
        var curS = intervals.first().first
        var curE = intervals.first().second
        for (i in 1 until intervals.size) {
            val (s, e) = intervals[i]
            if (s < curE || (s == curS && s == curE)) {
                curE = maxOf(curE, e)
            } else {
                totalMs += curE - curS
                sessions++
                curS = s
                curE = e
            }
        }
        totalMs += curE - curS
        sessions++
        return DailySleepSummary(minutes = totalMs / 60_000L, sessionCount = sessions)
    }

    fun formatSleepCaption(sessionCount: Int): String =
        if (sessionCount > 0) "共 ${sessionCount} 次" else "今日累计"

    fun formatRhythmMilkSummary(milkCount: Int, breastCount: Int, milkMl: Int): String {
        val details = buildList {
            if (breastCount > 0) add("母乳${breastCount}次")
            if (milkMl > 0) add("${milkMl}ml")
        }
        return if (details.isEmpty()) "喂奶 ${milkCount}次"
        else "喂奶 ${milkCount}次（${details.joinToString(" · ")}）"
    }
}
