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
        val totalMillis: Long = minutes * 60_000L,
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
        return DailySleepSummary(minutes = totalMs / 60_000L, sessionCount = sessions, totalMillis = totalMs)
    }

    /**
     * 计算首页「今日照护」下一次文字发生分钟级进位的精确等待毫秒数（纯 JVM 可单测）：
     * 综合考虑当日睡眠并集进位（如今日已睡 40s + 当前入睡 20s 即满 1m）、进行中睡眠、已清醒、上次奶、上次尿布及午夜边界，
     * 返回最早的变化时刻延迟（最小 1s、最大 60s），做到 0 秒滞后且避免无谓整页每秒重组。
     */
    fun nextHomeCareTickDelayMs(
        todaySleepLogs: List<CareLog>,
        activeSleeps: List<CareLog>,
        latestCompletedSleep: CareLog?,
        latestMilk: CareLog?,
        latestDiaper: CareLog?,
        dayStart: Long,
        dayEnd: Long,
        nowMillis: Long,
    ): Long {
        val candidates = mutableListOf<Long>()
        if (dayEnd > nowMillis) {
            // 午夜后增加 50ms 缓冲确保下次唤醒时 nowMillis 已跨过 dayEnd
            candidates.add((dayEnd - nowMillis) + 50L)
        }
        fun nextMinuteBoundaryFrom(anchorMs: Long): Long {
            val elapsed = (nowMillis - anchorMs).coerceAtLeast(0L)
            val rem = elapsed % 60_000L
            return if (rem == 0L) 60_000L else (60_000L - rem)
        }
        val activeLatest = activeSleeps.filter { it.end == null }.maxByOrNull { it.start }
        if (activeLatest != null) {
            // 1. 当日睡眠并集累计分钟进位
            val summary = todaySleepSummary(todaySleepLogs, dayStart, dayEnd, nowMillis)
            if (nowMillis in dayStart until dayEnd) {
                val rem = summary.totalMillis % 60_000L
                candidates.add(if (rem == 0L) 60_000L else (60_000L - rem))
            }
            // 2. 进行中睡眠自身分钟进位（与 buildHomeHandover 展示锚点保持一致：最新一条未结束睡眠）
            candidates.add(nextMinuteBoundaryFrom(activeLatest.start))
        } else if (latestCompletedSleep?.end != null) {
            candidates.add(nextMinuteBoundaryFrom(latestCompletedSleep.end))
        }
        latestMilk?.let { candidates.add(nextMinuteBoundaryFrom(it.end ?: it.start)) }
        latestDiaper?.let { candidates.add(nextMinuteBoundaryFrom(it.start)) }
        val earliest = candidates.minOrNull() ?: 60_000L
        return earliest.coerceIn(50L, 60_000L)
    }

    fun formatSleepCaption(sessionCount: Int): String =
        if (sessionCount > 0) "共 ${sessionCount} 次" else "今日累计"

    data class HomeHandoverSnapshot(
        val milkElapsed: String,
        val milkDetail: String,
        val wakeLabel: String,
        val wakeElapsed: String,
        val wakeDetail: String,
        val diaperElapsed: String,
        val diaperDetail: String,
    )

    fun formatRelativeAgo(eventMillis: Long, nowMillis: Long): String {
        val diffMin = ((nowMillis - eventMillis).coerceAtLeast(0L)) / 60_000L
        return when {
            diffMin < 1L -> "刚刚"
            diffMin < 60L -> "${diffMin}分前"
            diffMin < 24 * 60L -> {
                val h = diffMin / 60
                val m = diffMin % 60
                if (m == 0L) "${h}小时前" else "${h}h${m}m前"
            }
            else -> "${diffMin / (24 * 60)}天前"
        }
    }

    fun formatSpanCompact(spanMillis: Long, zeroLabel: String = "刚刚"): String {
        val mins = (spanMillis.coerceAtLeast(0L)) / 60_000L
        return when {
            mins < 1L -> zeroLabel
            mins < 60L -> "${mins}分钟"
            mins < 24 * 60L -> {
                val h = mins / 60
                val m = mins % 60
                if (m == 0L) "${h}小时" else "${h}h${m}m"
            }
            else -> "${mins / (24 * 60)}天+"
        }
    }

    /**
     * 首页全天候（跨午夜、熟睡期不遮挡）交接快照：
     * 始终展示「上次喂奶 · 当前睡眠/已清醒时长 · 上次换尿布」。
     */
    fun buildHomeHandover(
        latestMilk: CareLog?,
        activeSleeps: List<CareLog>,
        latestCompletedSleep: CareLog?,
        latestDiaper: CareLog?,
        nowMillis: Long,
    ): HomeHandoverSnapshot {
        val milkElapsed: String
        val milkDetail: String
        if (latestMilk == null) {
            milkElapsed = "未记录"
            milkDetail = "点此记喂奶"
        } else {
            val milkAnchor = latestMilk.end ?: latestMilk.start
            milkElapsed = formatRelativeAgo(milkAnchor, nowMillis)
            milkDetail = when (latestMilk.kind) {
                CareKind.BREAST -> "母乳${CareKind.sideLabel(latestMilk.side).take(1)} · ${Formatters.time(milkAnchor)}"
                else -> "${latestMilk.amountMl ?: 0}ml · ${Formatters.time(milkAnchor)}"
            }
        }

        val wakeLabel: String
        val wakeElapsed: String
        val wakeDetail: String
        val activeLatest = activeSleeps.filter { it.end == null }.maxByOrNull { it.start }
        when {
            activeLatest != null -> {
                wakeLabel = "正在睡觉"
                wakeElapsed = formatSpanCompact(nowMillis - activeLatest.start, zeroLabel = "刚入睡")
                wakeDetail = "${Formatters.time(activeLatest.start)} 入睡"
            }
            latestCompletedSleep?.end != null -> {
                val endMs = latestCompletedSleep.end
                wakeLabel = "已清醒"
                wakeElapsed = formatSpanCompact(nowMillis - endMs, zeroLabel = "刚醒")
                wakeDetail = "${Formatters.time(endMs)} 醒来"
            }
            else -> {
                wakeLabel = "睡眠状态"
                wakeElapsed = "未记录"
                wakeDetail = "点此记睡眠"
            }
        }

        val diaperElapsed: String
        val diaperDetail: String
        if (latestDiaper == null) {
            diaperElapsed = "未记录"
            diaperDetail = "点此记尿布"
        } else {
            diaperElapsed = formatRelativeAgo(latestDiaper.start, nowMillis)
            diaperDetail = "${CareKind.diaperLabel(latestDiaper.diaper)} · ${Formatters.time(latestDiaper.start)}"
        }

        return HomeHandoverSnapshot(
            milkElapsed = milkElapsed,
            milkDetail = milkDetail,
            wakeLabel = wakeLabel,
            wakeElapsed = wakeElapsed,
            wakeDetail = wakeDetail,
            diaperElapsed = diaperElapsed,
            diaperDetail = diaperDetail,
        )
    }

    fun formatRhythmMilkSummary(milkCount: Int, breastCount: Int, milkMl: Int): String {
        val details = buildList {
            if (breastCount > 0) add("母乳${breastCount}次")
            if (milkMl > 0) add("${milkMl}ml")
        }
        return if (details.isEmpty()) "喂奶 ${milkCount}次"
        else "喂奶 ${milkCount}次（${details.joinToString(" · ")}）"
    }
}
