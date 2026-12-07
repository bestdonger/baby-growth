package com.family.babygrowth.ui.care

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CareQuickHelper
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.ui.components.KeepsakeSurfaceCard
import com.family.babygrowth.ui.theme.AppTheme
import androidx.compose.runtime.collectAsState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.max

data class SleepSpan(val startHour: Float, val endHour: Float)
data class CarePoint(val hour: Float, val kind: String)

data class DayRhythm(
    val date: LocalDate,
    val sleepSpans: List<SleepSpan>,
    val points: List<CarePoint>,
    val sleepMinutes: Long,
    val milkCount: Int,
    val breastCount: Int = 0,
    val milkMl: Int,
    val diaperCount: Int,
)

data class DailyTrend(
    val date: LocalDate,
    val milkMl: Int,
    val milkCount: Int,
    val sleepMinutes: Long,
    val breastCount: Int = 0,
)

data class DaySleepPatternRow(
    val date: LocalDate,
    val completedSpans: List<SleepSpan>,
    val activeSpans: List<SleepSpan>,
    val totalSleepMinutes: Long,
    /** 截至该日早晨（前晚 20:00 ~ 当日 08:00）的最长连续夜睡（分钟） */
    val longestNightSleepMinutes: Long,
    /** 当前时刻正处于该行的夜间统计窗口内（20:00 ~ 08:00） */
    val isNightOngoing: Boolean,
    /** 该行最长夜睡是否由进行中睡眠计时刷新（尚未保存结束时间） */
    val longestIncludesActive: Boolean,
)

data class SevenDaySleepPattern(
    val rows: List<DaySleepPatternRow>,
    val bestNightMinutes: Long,
    val avgNightMinutes: Long,
)

object CareAnalytics {
    const val NIGHT_START_HOUR: Int = 20
    const val NIGHT_END_HOUR: Int = 8

    private fun localClockHour(epochMillis: Long, dayEnd: Long, zone: ZoneId): Float {
        if (epochMillis >= dayEnd) return 24f
        val lt = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalTime()
        return (lt.toSecondOfDay() / 3600f).coerceIn(0f, 24f)
    }

    private fun localClockHourBefore(
        transition: java.time.zone.ZoneOffsetTransition,
        date: LocalDate,
    ): Float {
        val before = transition.dateTimeBefore
        return if (before.toLocalDate().isAfter(date)) 24f
        else (before.toLocalTime().toSecondOfDay() / 3600f).coerceIn(0f, 24f)
    }

    fun buildDayRhythm(
        logs: List<CareLog>,
        date: LocalDate,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): DayRhythm {
        val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val effectiveCap = minOf(dayEnd, nowMillis)

        val rawSleepIntervals = mutableListOf<Pair<Long, Long>>()
        val points = mutableListOf<CarePoint>()
        var milkCount = 0
        var breastCount = 0
        var milkMl = 0
        var diaperCount = 0

        for (log in logs) {
            if (log.start > nowMillis) continue
            if (log.kind == CareKind.SLEEP) {
                val endMs = log.end ?: effectiveCap
                val clampedStart = maxOf(log.start, dayStart)
                val clampedEnd = minOf(endMs, dayEnd)
                if (clampedEnd > clampedStart) {
                    rawSleepIntervals.add(clampedStart to clampedEnd)
                }
            } else if (log.start in dayStart until dayEnd) {
                val hour = localClockHour(log.start, dayEnd, zone)
                points.add(CarePoint(hour, log.kind))
                when {
                    CareKind.isMilk(log.kind) -> {
                        milkCount++
                        if (log.kind == CareKind.BREAST) breastCount++
                        milkMl += log.amountMl ?: 0
                    }
                    log.kind == CareKind.DIAPER -> diaperCount++
                }
            }
        }

        // 合并重叠睡眠区间，避免两位家长重复开启睡眠计时导致时长翻倍
        val mergedIntervals = mutableListOf<Pair<Long, Long>>()
        for ((s, e) in rawSleepIntervals.sortedBy { it.first }) {
            val prev = mergedIntervals.lastOrNull()
            if (prev != null && s <= prev.second) {
                mergedIntervals[mergedIntervals.lastIndex] = prev.first to maxOf(prev.second, e)
            } else {
                mergedIntervals.add(s to e)
            }
        }
        val sleepMinutes = mergedIntervals.sumOf { (s, e) -> e - s } / 60_000L
        val rules = zone.rules
        val sleepSpans = buildList {
            for ((s, e) in mergedIntervals) {
                var cursor = s
                while (cursor < e) {
                    val nextTransition = rules.nextTransition(Instant.ofEpochMilli(cursor))
                    val transitionMs = nextTransition?.instant?.toEpochMilli()
                    if (transitionMs != null && transitionMs in (cursor + 1)..e) {
                        val sHour = localClockHour(cursor, dayEnd, zone)
                        val eHour = if (transitionMs == dayEnd) 24f else localClockHourBefore(nextTransition, date)
                        add(SleepSpan(sHour, max(eHour, sHour)))
                        cursor = transitionMs
                    } else {
                        val sHour = localClockHour(cursor, dayEnd, zone)
                        val eHour = if (e == dayEnd) 24f else localClockHour(e, dayEnd, zone)
                        add(SleepSpan(sHour, max(eHour, sHour)))
                        cursor = e
                    }
                }
            }
        }

        return DayRhythm(
            date = date,
            sleepSpans = sleepSpans,
            points = points.sortedBy { it.hour },
            sleepMinutes = sleepMinutes,
            milkCount = milkCount,
            breastCount = breastCount,
            milkMl = milkMl,
            diaperCount = diaperCount,
        )
    }

    fun buildSevenDayTrend(
        logs: List<CareLog>,
        endDate: LocalDate = LocalDate.now(),
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<DailyTrend> = (6 downTo 0).map { offset ->
        val d = endDate.minusDays(offset.toLong())
        val r = buildDayRhythm(logs, d, nowMillis, zone)
        DailyTrend(
            date = d,
            milkMl = r.milkMl,
            milkCount = r.milkCount,
            sleepMinutes = r.sleepMinutes,
            breastCount = r.breastCount,
        )
    }

    /**
     * 校准近 7 天日均文案：
     * - 仅统计「已结束且有有效记录」的自然日，排除空白日与尚未结束的今日，避免日均被拉低；
     * - 纯母乳亲喂（无瓶喂 ml 但有亲喂次数）自动切换为「日均亲喂 X 次」，避免显示尴尬的 0 ml。
     */
    fun summarizeSevenDayAverage(
        trend: List<DailyTrend>,
        today: LocalDate,
        isMilk: Boolean,
    ): String {
        val pastDays = trend.filter { it.date.isBefore(today) }
        return if (isMilk) {
            val bottleDays = pastDays.filter { it.milkMl > 0 }
            val breastOnlyDays = pastDays.filter { it.milkMl == 0 && it.breastCount > 0 }
            when {
                bottleDays.isNotEmpty() -> {
                    val avgMl = kotlin.math.round(bottleDays.map { it.milkMl }.average()).toInt()
                    if (breastOnlyDays.isNotEmpty()) {
                        "过去 ${bottleDays.size} 个计 ml 日日均 ${avgMl} ml（另有 ${breastOnlyDays.size} 天纯亲喂，不含今日）"
                    } else {
                        "过去 ${bottleDays.size} 个记录日日均 ${avgMl} ml（不含今日）"
                    }
                }
                breastOnlyDays.isNotEmpty() -> {
                    val avgBreast = breastOnlyDays.map { it.breastCount }.average()
                    val fmt = if (avgBreast % 1.0 == 0.0) {
                        "${avgBreast.toInt()}"
                    } else {
                        String.format(java.util.Locale.US, "%.1f", avgBreast)
                    }
                    "过去 ${breastOnlyDays.size} 个记录日日均亲喂 $fmt 次（纯亲喂未计 ml）"
                }
                trend.any { it.date == today && (it.milkMl > 0 || it.breastCount > 0) } ->
                    "仅今日有记录（满 1 个完整自然日后计算日均）"
                else -> "近 7 天暂无喂奶记录"
            }
        } else {
            val sleepDays = pastDays.filter { it.sleepMinutes > 0L }
            when {
                sleepDays.isNotEmpty() -> {
                    val avgMins = kotlin.math.round(sleepDays.map { it.sleepMinutes }.average()).toLong()
                    "过去 ${sleepDays.size} 个记录日日均睡眠 ${Formatters.durationMinutes(avgMins)}（不含今日）"
                }
                trend.any { it.date == today && it.sleepMinutes > 0L } ->
                    "仅今日有睡眠记录（满 1 个完整自然日后计算日均）"
                else -> "近 7 天暂无睡眠记录"
            }
        }
    }

    /** 构造显式时区下的本地时钟时刻；DST 跳空时推进至首个有效时刻，回拨重叠时取较早 offset */
    fun localClockToEpochMillis(
        date: LocalDate,
        hour: Int,
        minute: Int = 0,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toInstant().toEpochMilli()

    /** 近 7 天睡眠规律图查询下界：前推至最早一行（endDate-6）前一天的 20:00，确保首晚夜睡完整覆盖 */
    fun sevenDayQueryStartMillis(
        endDate: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = localClockToEpochMillis(endDate.minusDays(7), NIGHT_START_HOUR, 0, zone)

    private fun mergeEpochIntervals(raw: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        if (raw.isEmpty()) return emptyList()
        val merged = mutableListOf<Pair<Long, Long>>()
        for ((s, e) in raw.sortedBy { it.first }) {
            if (e <= s) continue
            val prev = merged.lastOrNull()
            if (prev != null && s <= prev.second) {
                merged[merged.lastIndex] = prev.first to maxOf(prev.second, e)
            } else {
                merged.add(s to e)
            }
        }
        return merged
    }

    private fun projectIntervalsToSpans(
        intervals: List<Pair<Long, Long>>,
        date: LocalDate,
        dayStart: Long,
        dayEnd: Long,
        zone: ZoneId,
    ): List<SleepSpan> {
        val rules = zone.rules
        return buildList {
            for ((s, e) in intervals) {
                var cursor = s
                while (cursor < e) {
                    val nextTransition = rules.nextTransition(Instant.ofEpochMilli(cursor))
                    val transitionMs = nextTransition?.instant?.toEpochMilli()
                    // 使用解析后的本地钟面小时（处理午夜夏令时跳时如 00:00 -> 01:00，不绘制不存在的 00:00..01:00）
                    val sHour = localClockHour(cursor, dayEnd, zone)
                    if (transitionMs != null && transitionMs in (cursor + 1)..e) {
                        val eHour = if (transitionMs == dayEnd) 24f else localClockHourBefore(nextTransition, date)
                        add(SleepSpan(sHour, max(eHour, sHour)))
                        cursor = transitionMs
                    } else {
                        val eHour = if (e == dayEnd) 24f else localClockHour(e, dayEnd, zone)
                        add(SleepSpan(sHour, max(eHour, sHour)))
                        cursor = e
                    }
                }
            }
        }
    }

    /**
     * 7 天昼夜睡眠规律图与夜间最长连续睡眠计算：
     * - 每天一行，共 7 天（endDate - 6 .. endDate），每行绘制该自然日 0..24h 全部已结束与进行中睡眠区间；
     * - 第 D 行的夜间窗口固定为 (D-1) 20:00 至 D 08:00（半开区间 [start, end)）；
     * - 重叠或端点相接合并，任何正间隔（哪怕 1ms）均断开；过滤未来开始、零长度与倒序异常记录。
     */
    fun buildSevenDaySleepPattern(
        logs: List<CareLog>,
        endDate: LocalDate = LocalDate.now(),
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): SevenDaySleepPattern {
        val validSleeps = logs.filter { log ->
            if (log.kind != CareKind.SLEEP) return@filter false
            if (log.start >= nowMillis) return@filter false
            val end = log.end
            if (end != null && end <= log.start) return@filter false
            true
        }

        val rows = (6 downTo 0).map { offset ->
            val date = endDate.minusDays(offset.toLong())
            val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val dayCap = minOf(dayEnd, nowMillis)

            val completedDayRaw = mutableListOf<Pair<Long, Long>>()
            val activeDayRaw = mutableListOf<Pair<Long, Long>>()
            val allDayRaw = mutableListOf<Pair<Long, Long>>()

            // 夜间窗口：(date - 1) 20:00 .. date 08:00
            val nightStart = localClockToEpochMillis(date.minusDays(1), NIGHT_START_HOUR, 0, zone)
            val nightEnd = localClockToEpochMillis(date, NIGHT_END_HOUR, 0, zone)
            val nightCap = minOf(nightEnd, nowMillis)
            val isNightOngoing = nowMillis in nightStart until nightEnd

            val completedNightRaw = mutableListOf<Pair<Long, Long>>()
            val allNightRaw = mutableListOf<Pair<Long, Long>>()

            for (log in validSleeps) {
                val isActive = log.end == null
                val rawEnd = log.end ?: nowMillis

                // 1. 当日 24h 色块裁剪
                if (dayCap > dayStart) {
                    val s = maxOf(log.start, dayStart)
                    val e = minOf(rawEnd, dayCap)
                    if (e > s) {
                        allDayRaw.add(s to e)
                        if (isActive) activeDayRaw.add(s to e) else completedDayRaw.add(s to e)
                    }
                }

                // 2. 夜间窗口裁剪（[nightStart, min(nightEnd, nowMillis))）
                if (nightCap > nightStart) {
                    val ns = maxOf(log.start, nightStart)
                    val ne = minOf(rawEnd, nightCap)
                    if (ne > ns) {
                        allNightRaw.add(ns to ne)
                        if (!isActive) completedNightRaw.add(ns to ne)
                    }
                }
            }

            val mergedAllDay = mergeEpochIntervals(allDayRaw)
            val mergedCompletedDay = mergeEpochIntervals(completedDayRaw)
            val mergedActiveDay = mergeEpochIntervals(activeDayRaw)
            val totalSleepMinutes = mergedAllDay.sumOf { (s, e) -> e - s } / 60_000L

            val mergedAllNight = mergeEpochIntervals(allNightRaw)
            val mergedCompletedNight = mergeEpochIntervals(completedNightRaw)
            val longestAllNightMs = mergedAllNight.maxOfOrNull { (s, e) -> e - s } ?: 0L
            val longestCompletedNightMs = mergedCompletedNight.maxOfOrNull { (s, e) -> e - s } ?: 0L
            val longestIncludesActive = longestAllNightMs > longestCompletedNightMs

            DaySleepPatternRow(
                date = date,
                completedSpans = projectIntervalsToSpans(mergedCompletedDay, date, dayStart, dayEnd, zone),
                activeSpans = projectIntervalsToSpans(mergedActiveDay, date, dayStart, dayEnd, zone),
                totalSleepMinutes = totalSleepMinutes,
                longestNightSleepMinutes = longestAllNightMs / 60_000L,
                isNightOngoing = isNightOngoing,
                longestIncludesActive = longestIncludesActive,
            )
        }

        val bestNight = rows.maxOfOrNull { it.longestNightSleepMinutes } ?: 0L
        val nonZeroNights = rows.map { it.longestNightSleepMinutes }.filter { it > 0L }
        val avgNight = if (nonZeroNights.isEmpty()) 0L else nonZeroNights.sum() / nonZeroNights.size

        return SevenDaySleepPattern(
            rows = rows,
            bestNightMinutes = bestNight,
            avgNightMinutes = avgNight,
        )
    }

    fun formatCompactNightDuration(minutes: Long): String {
        if (minutes <= 0L) return "无记录"
        val h = minutes / 60L
        val m = minutes % 60L
        return when {
            h > 0L && m > 0L -> "${h}h${m}m"
            h > 0L -> "${h}h"
            else -> "${m}m"
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CareRhythmAndTrendCard(
    container: AppContainer,
    childId: Long,
    today: LocalDate,
    nowMillis: Long,
) {
    var tab by remember { mutableIntStateOf(0) } // 0 = 24h 节律, 1 = 近7天趋势
    var selectedDate by remember(today) { mutableStateOf(today) }
    var trendMetric by remember { mutableIntStateOf(0) } // 0 = 奶量, 1 = 睡眠时长, 2 = 睡眠规律
    val zone = ZoneId.systemDefault()

    // 直接按选中日期范围查询数据库，不受列表分页上限截断
    val dayFrom = remember(selectedDate, zone) { selectedDate.atStartOfDay(zone).toInstant().toEpochMilli() }
    val dayTo = remember(selectedDate, zone) { selectedDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val dayLogs by remember(childId, dayFrom, dayTo) {
        container.repo.careInRange(childId, dayFrom, dayTo)
    }.collectAsState(initial = emptyList())

    // 近 7 天查询起点前移至最早一行前一天的 20:00，覆盖首晚夜间连续睡眠窗口
    val weekFrom = remember(today, zone) { CareAnalytics.sevenDayQueryStartMillis(today, zone) }
    val weekTo = remember(today, zone) { today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val weekLogs by remember(childId, weekFrom, weekTo) {
        container.repo.careInRange(childId, weekFrom, weekTo)
    }.collectAsState(initial = emptyList())
    // 每次底层 Room 数据更新或外部时钟刷新时同步有效时刻，避免刚落库的新记录被旧 nowMillis 截断
    var effectiveNowMillis by remember { mutableLongStateOf(maxOf(nowMillis, System.currentTimeMillis())) }
    LaunchedEffect(nowMillis, dayLogs, weekLogs) {
        effectiveNowMillis = maxOf(nowMillis, System.currentTimeMillis())
    }

    KeepsakeSurfaceCard(
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("24h 节律") })
                    FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("近7天趋势") })
                }
            }

            if (tab == 0) {
                val rhythm = remember(dayLogs, selectedDate, effectiveNowMillis) {
                    CareAnalytics.buildDayRhythm(dayLogs, selectedDate, effectiveNowMillis)
                }
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = { selectedDate = selectedDate.minusDays(1) }) { Text("‹ 前一天") }
                    Text(
                        text = if (selectedDate == today) "今天 · ${Formatters.dateShort(selectedDate)}" else Formatters.date(selectedDate),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(
                        onClick = { selectedDate = selectedDate.plusDays(1) },
                        enabled = selectedDate.isBefore(today),
                    ) { Text("后一天 ›") }
                }

                Text(
                    text = "${CareQuickHelper.formatRhythmMilkSummary(rhythm.milkCount, rhythm.breastCount, rhythm.milkMl)}" +
                        " · 睡眠 ${Formatters.durationMinutes(rhythm.sleepMinutes)} · 尿布 ${rhythm.diaperCount}次",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                DayRhythmBar(rhythm = rhythm, modifier = Modifier.fillMaxWidth().height(76.dp))

                val sem = AppTheme.colors
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot("睡眠", sem.accentSleep)
                    LegendDot("喂奶", sem.accentMilk)
                    LegendDot("尿布", sem.accentDiaper)
                    LegendDot("辅食", sem.accentSolid)
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(selected = trendMetric == 0, onClick = { trendMetric = 0 }, label = { Text("奶量 ml") })
                    FilterChip(selected = trendMetric == 1, onClick = { trendMetric = 1 }, label = { Text("睡眠时长") })
                    FilterChip(selected = trendMetric == 2, onClick = { trendMetric = 2 }, label = { Text("睡眠规律") })
                }

                if (trendMetric == 2) {
                    val pattern = remember(weekLogs, today, effectiveNowMillis, zone) {
                        CareAnalytics.buildSevenDaySleepPattern(weekLogs, today, effectiveNowMillis, zone)
                    }
                    val headline = if (pattern.bestNightMinutes > 0L) {
                        "夜间最长连续 ${Formatters.durationMinutes(pattern.bestNightMinutes)} · 均长 ${Formatters.durationMinutes(pattern.avgNightMinutes)}"
                    } else {
                        "近 7 天暂无夜间睡眠记录"
                    }
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "行尾显示截至该日早晨（前晚 20:00–次晨 08:00）最长连续夜睡",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SevenDaySleepPatternChart(pattern = pattern, today = today)
                } else {
                    val trend = remember(weekLogs, today, effectiveNowMillis, zone) {
                        CareAnalytics.buildSevenDayTrend(weekLogs, today, effectiveNowMillis, zone)
                    }
                    val isMilk = trendMetric == 0
                    val avgLabel = remember(trend, today, isMilk) {
                        CareAnalytics.summarizeSevenDayAverage(trend, today, isMilk)
                    }
                    val chartA11y = remember(trend, isMilk) {
                        trend.joinToString("；") { day ->
                            val dLabel = "${day.date.monthValue}月${day.date.dayOfMonth}日"
                            if (isMilk) {
                                when {
                                    day.milkMl > 0 -> "$dLabel 奶量 ${day.milkMl} 毫升"
                                    day.breastCount > 0 -> "$dLabel 亲喂 ${day.breastCount} 次"
                                    else -> "$dLabel 无记录"
                                }
                            } else {
                                if (day.sleepMinutes > 0L) "$dLabel 睡眠 ${Formatters.durationMinutes(day.sleepMinutes)}"
                                else "$dLabel 无记录"
                            }
                        }
                    }
                    Text(avgLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    SevenDayBarChart(
                        trend = trend,
                        isMilk = isMilk,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .semantics { contentDescription = chartA11y },
                    )
                }
            }
        }
    }
}

@Composable
private fun DayRhythmBar(rhythm: DayRhythm, modifier: Modifier = Modifier) {
    val sem = AppTheme.colors
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val nightTint = sem.accentSleep.copy(alpha = 0.14f)
    val sleepBarColor = sem.accentSleep
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val pointHalo = sem.chartPointHalo

    val density = androidx.compose.ui.platform.LocalDensity.current
    val tickPaint = remember(labelColor, density) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(
                (labelColor.alpha * 255).toInt(),
                (labelColor.red * 255).toInt(),
                (labelColor.green * 255).toInt(),
                (labelColor.blue * 255).toInt(),
            )
            textSize = with(density) { 10.dp.toPx() }
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }

    Canvas(modifier = modifier) {
        val barTop = 10.dp.toPx()
        val barHeight = 32.dp.toPx()
        val padH = 8.dp.toPx()
        val w = (size.width - padH * 2).coerceAtLeast(1f)
        fun xOf(hour: Float): Float = padH + (hour / 24f) * w

        // 轨道底色
        drawRoundRect(
            color = trackBg,
            topLeft = Offset(padH, barTop),
            size = Size(w, barHeight),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
        )
        // 夜间微弱着色（0-6h, 20-24h）
        drawRoundRect(
            color = nightTint,
            topLeft = Offset(padH, barTop),
            size = Size(w * 6f / 24f, barHeight),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
        )
        drawRoundRect(
            color = nightTint,
            topLeft = Offset(xOf(20f), barTop),
            size = Size(w * 4f / 24f, barHeight),
            cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
        )

        // 睡眠区间色块（钳制右侧边界，避免临近 24h 的短色块因最小宽度溢出轨道）
        val rightEdge = padH + w
        rhythm.sleepSpans.forEach { span ->
            val rawSx = xOf(span.startHour)
            val ex = xOf(span.endHour)
            val sw = max(ex - rawSx, 4.dp.toPx()).coerceAtMost(w)
            val sx = rawSx.coerceIn(padH, (rightEdge - sw).coerceAtLeast(padH))
            drawRoundRect(
                color = sleepBarColor,
                topLeft = Offset(sx, barTop + 4.dp.toPx()),
                size = Size(sw, barHeight - 8.dp.toPx()),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
        }

        // 事件点（喂奶/尿布/辅食）
        rhythm.points.forEach { pt ->
            val cx = xOf(pt.hour)
            val (cy, col) = when {
                CareKind.isMilk(pt.kind) -> barTop + barHeight * 0.34f to sem.accentMilk
                pt.kind == CareKind.DIAPER -> barTop + barHeight * 0.68f to sem.accentDiaper
                else -> barTop + barHeight * 0.50f to sem.accentSolid
            }
            drawCircle(pointHalo, radius = 5.dp.toPx(), center = Offset(cx, cy))
            drawCircle(col, radius = 3.6.dp.toPx(), center = Offset(cx, cy))
        }

        // 刻度文字 0 / 6 / 12 / 18 / 24
        listOf(0, 6, 12, 18, 24).forEach { h ->
            val x = xOf(h.toFloat())
            drawLine(
                color = labelColor.copy(alpha = 0.25f),
                start = Offset(x, barTop + barHeight + 2.dp.toPx()),
                end = Offset(x, barTop + barHeight + 6.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
            drawContext.canvas.nativeCanvas.drawText("${h}h", x, barTop + barHeight + 19.dp.toPx(), tickPaint)
        }
    }
}

@Composable
private fun SevenDayBarChart(
    trend: List<DailyTrend>,
    isMilk: Boolean,
    modifier: Modifier = Modifier,
) {
    val sem = AppTheme.colors
    val barColor = if (isMilk) sem.accentMilk else sem.accentSleep
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    val density = androidx.compose.ui.platform.LocalDensity.current
    val tickPaint = remember(labelColor, density) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(
                (labelColor.alpha * 255).toInt(),
                (labelColor.red * 255).toInt(),
                (labelColor.green * 255).toInt(),
                (labelColor.blue * 255).toInt(),
            )
            textSize = with(density) { 10.dp.toPx() }
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }

    Canvas(modifier = modifier) {
        if (trend.isEmpty()) return@Canvas
        val padTop = 20.dp.toPx()
        val padBottom = 22.dp.toPx()
        val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)
        val slotW = size.width / trend.size
        val barW = (slotW * 0.46f).coerceAtMost(28.dp.toPx())

        val values = trend.map { if (isMilk) it.milkMl.toFloat() else it.sleepMinutes / 60f }
        val maxV = max(values.maxOrNull() ?: 1f, if (isMilk) 100f else 1f)
        val paint = tickPaint

        trend.forEachIndexed { idx, item ->
            val v = values[idx]
            val isBreastOnlyDay = isMilk && v <= 0f && item.breastCount > 0
            val cx = slotW * idx + slotW / 2f
            val h = when {
                v > 0f -> (v / maxV * chartH).coerceAtLeast(6.dp.toPx())
                isBreastOnlyDay -> 8.dp.toPx()
                else -> 3.dp.toPx()
            }
            val top = padTop + chartH - h

            drawRoundRect(
                color = when {
                    v > 0f -> barColor
                    isBreastOnlyDay -> barColor.copy(alpha = 0.5f)
                    else -> barColor.copy(alpha = 0.2f)
                },
                topLeft = Offset(cx - barW / 2f, top),
                size = Size(barW, h),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
            if (v > 0f) {
                val topLabel = if (isMilk) "${item.milkMl}" else "${"%.1f".format(v)}h"
                drawContext.canvas.nativeCanvas.drawText(topLabel, cx, top - 5.dp.toPx(), paint)
            } else if (isBreastOnlyDay) {
                drawContext.canvas.nativeCanvas.drawText("亲${item.breastCount}次", cx, top - 5.dp.toPx(), paint)
            }
            val dateLabel = "${item.date.monthValue}/${item.date.dayOfMonth}"
            drawContext.canvas.nativeCanvas.drawText(dateLabel, cx, padTop + chartH + 15.dp.toPx(), paint)
        }
    }
}

@Composable
private fun SevenDaySleepPatternChart(
    pattern: SevenDaySleepPattern,
    today: LocalDate,
) {
    val sem = AppTheme.colors
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val nightTint = sem.accentSleep.copy(alpha = 0.14f)
    val completedFill = sem.accentSleep
    val activeFill = sem.accentSleep.copy(alpha = 0.35f)
    val activeStroke = sem.accentSleep
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        // 顶部共用 0 / 6 / 12 / 18 / 24h 刻度栏（按真实坐标对齐，不随字宽偏移）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Spacer(Modifier.width(42.dp))
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(16.dp),
            ) {
                val w = size.width.coerceAtLeast(1f)
                val paint = android.graphics.Paint().apply {
                    color = axisColor.toArgb()
                    textSize = 10.dp.toPx()
                    isAntiAlias = true
                }
                val baseline = size.height - 2.dp.toPx()
                val ticks = listOf(0 to "0h", 6 to "6h", 12 to "12h", 18 to "18h", 24 to "24h")
                ticks.forEach { (hour, label) ->
                    paint.textAlign = when (hour) {
                        0 -> android.graphics.Paint.Align.LEFT
                        24 -> android.graphics.Paint.Align.RIGHT
                        else -> android.graphics.Paint.Align.CENTER
                    }
                    val x = (hour / 24f) * w
                    drawContext.canvas.nativeCanvas.drawText(label, x, baseline, paint)
                }
            }
            Text(
                text = "夜睡最长",
                style = MaterialTheme.typography.labelSmall,
                color = axisColor,
                textAlign = TextAlign.End,
                modifier = Modifier.width(74.dp),
            )
        }

        // 7 天水平睡眠条（旧 -> 新）
        pattern.rows.forEach { row ->
            val isToday = row.date == today
            val dateLabel = if (isToday) "今天" else "${row.date.monthValue}/${row.date.dayOfMonth}"
            val nightLabel = when {
                row.longestNightSleepMinutes <= 0L && row.isNightOngoing -> "统计中"
                row.longestNightSleepMinutes <= 0L -> "无记录"
                row.longestIncludesActive -> "${CareAnalytics.formatCompactNightDuration(row.longestNightSleepMinutes)} 暂计"
                row.isNightOngoing -> "${CareAnalytics.formatCompactNightDuration(row.longestNightSleepMinutes)} 统计中"
                else -> CareAnalytics.formatCompactNightDuration(row.longestNightSleepMinutes)
            }
            val isBest = pattern.bestNightMinutes > 0L && row.longestNightSleepMinutes == pattern.bestNightMinutes

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday) MaterialTheme.colorScheme.primary else axisColor,
                    maxLines = 1,
                    modifier = Modifier.width(42.dp),
                )
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(18.dp),
                ) {
                    val w = size.width.coerceAtLeast(1f)
                    val h = size.height
                    fun xOf(hour: Float): Float = (hour / 24f) * w
                    val r = CornerRadius(5.dp.toPx(), 5.dp.toPx())

                    drawRoundRect(color = trackBg, size = Size(w, h), cornerRadius = r)
                    // 夜间时段底纹（与统计窗口 (D-1) 20:00 ~ D 08:00 严格一致：0–8h、20–24h）
                    val morningFrac = CareAnalytics.NIGHT_END_HOUR / 24f
                    val eveningStart = CareAnalytics.NIGHT_START_HOUR.toFloat()
                    val eveningFrac = (24 - CareAnalytics.NIGHT_START_HOUR) / 24f
                    drawRoundRect(color = nightTint, topLeft = Offset.Zero, size = Size(w * morningFrac, h), cornerRadius = r)
                    drawRoundRect(color = nightTint, topLeft = Offset(xOf(eveningStart), 0f), size = Size(w * eveningFrac, h), cornerRadius = r)

                    val padV = 2.dp.toPx()
                    val blockH = (h - padV * 2).coerceAtLeast(4f)
                    val blockR = CornerRadius(4.dp.toPx(), 4.dp.toPx())

                    row.completedSpans.forEach { span ->
                        val rawSx = xOf(span.startHour)
                        val ex = xOf(span.endHour)
                        val sw = max(ex - rawSx, 3.dp.toPx()).coerceAtMost(w)
                        val sx = rawSx.coerceIn(0f, (w - sw).coerceAtLeast(0f))
                        drawRoundRect(
                            color = completedFill,
                            topLeft = Offset(sx, padV),
                            size = Size(sw, blockH),
                            cornerRadius = blockR,
                        )
                    }
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                    row.activeSpans.forEach { span ->
                        val rawSx = xOf(span.startHour)
                        val ex = xOf(span.endHour)
                        val sw = max(ex - rawSx, 4.dp.toPx()).coerceAtMost(w)
                        val sx = rawSx.coerceIn(0f, (w - sw).coerceAtLeast(0f))
                        drawRoundRect(
                            color = activeFill,
                            topLeft = Offset(sx, padV),
                            size = Size(sw, blockH),
                            cornerRadius = blockR,
                        )
                        drawRoundRect(
                            color = activeStroke,
                            topLeft = Offset(sx, padV),
                            size = Size(sw, blockH),
                            cornerRadius = blockR,
                            style = Stroke(width = 1.2.dp.toPx(), pathEffect = dash),
                        )
                    }
                }
                Text(
                    text = nightLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isBest) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        isBest -> sem.accentSleep
                        row.longestNightSleepMinutes <= 0L -> axisColor.copy(alpha = 0.7f)
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(74.dp),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendDot("已结束睡眠", completedFill)
            LegendDot("计时中", activeFill)
            LegendDot("夜间底纹 (${CareAnalytics.NIGHT_START_HOUR}–${CareAnalytics.NIGHT_END_HOUR}h)", nightTint)
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
