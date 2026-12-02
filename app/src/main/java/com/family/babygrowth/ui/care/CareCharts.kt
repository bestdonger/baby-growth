package com.family.babygrowth.ui.care

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.family.babygrowth.AppContainer
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CareQuickHelper
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.ui.theme.AppTheme
import androidx.compose.runtime.collectAsState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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
)

object CareAnalytics {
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
                        val sHour = if (cursor == dayStart) 0f else localClockHour(cursor, dayEnd, zone)
                        val eHour = if (transitionMs == dayEnd) 24f else localClockHourBefore(nextTransition, date)
                        add(SleepSpan(sHour, max(eHour, sHour)))
                        cursor = transitionMs
                    } else {
                        val sHour = if (cursor == dayStart) 0f else localClockHour(cursor, dayEnd, zone)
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
        DailyTrend(date = d, milkMl = r.milkMl, milkCount = r.milkCount, sleepMinutes = r.sleepMinutes)
    }
}

@Composable
fun CareRhythmAndTrendCard(
    container: AppContainer,
    childId: Long,
    today: LocalDate,
    nowMillis: Long,
) {
    var tab by remember { mutableIntStateOf(0) } // 0 = 24h 节律, 1 = 近7天趋势
    var selectedDate by remember(today) { mutableStateOf(today) }
    var trendMetric by remember { mutableIntStateOf(0) } // 0 = 奶量, 1 = 睡眠
    val zone = remember { ZoneId.systemDefault() }

    // 直接按选中日期范围查询数据库，不受 2000 条历史列表上限截断
    val dayFrom = remember(selectedDate) { selectedDate.atStartOfDay(zone).toInstant().toEpochMilli() }
    val dayTo = remember(selectedDate) { selectedDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val dayLogs by remember(childId, dayFrom, dayTo) {
        container.repo.careInRange(childId, dayFrom, dayTo)
    }.collectAsState(initial = emptyList())

    val weekFrom = remember(today) { today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli() }
    val weekTo = remember(today) { today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() }
    val weekLogs by remember(childId, weekFrom, weekTo) {
        container.repo.careInRange(childId, weekFrom, weekTo)
    }.collectAsState(initial = emptyList())

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                val rhythm = remember(dayLogs, selectedDate, nowMillis) {
                    CareAnalytics.buildDayRhythm(dayLogs, selectedDate, nowMillis)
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
                val trend = remember(weekLogs, today, nowMillis) {
                    CareAnalytics.buildSevenDayTrend(weekLogs, today, nowMillis)
                }
                val isMilk = trendMetric == 0
                val avgLabel = if (isMilk) {
                    val avg = trend.map { it.milkMl }.average().toInt()
                    "日均奶量 ${avg} ml"
                } else {
                    val avgMins = trend.map { it.sleepMinutes }.average().toLong()
                    "日均睡眠 ${Formatters.durationMinutes(avgMins)}"
                }

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isMilk, onClick = { trendMetric = 0 }, label = { Text("奶量 ml") })
                        FilterChip(selected = !isMilk, onClick = { trendMetric = 1 }, label = { Text("睡眠时长") })
                    }
                    Text(avgLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }

                SevenDayBarChart(
                    trend = trend,
                    isMilk = isMilk,
                    modifier = Modifier.fillMaxWidth().height(148.dp),
                )
            }
        }
    }
}

@Composable
private fun DayRhythmBar(rhythm: DayRhythm, modifier: Modifier = Modifier) {
    val sem = AppTheme.colors
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val nightTint = sem.accentSleep.copy(alpha = 0.14f)
    val sleepBarColor = sem.accentSleep.copy(alpha = 0.78f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val pointHalo = sem.chartPointHalo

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

        // 睡眠区间色块
        rhythm.sleepSpans.forEach { span ->
            val sx = xOf(span.startHour)
            val ex = xOf(span.endHour)
            val sw = max(ex - sx, 4.dp.toPx())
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
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(
                (labelColor.alpha * 255).toInt(),
                (labelColor.red * 255).toInt(),
                (labelColor.green * 255).toInt(),
                (labelColor.blue * 255).toInt(),
            )
            textSize = 10.dp.toPx()
            textAlign = android.graphics.Paint.Align.CENTER
        }
        listOf(0, 6, 12, 18, 24).forEach { h ->
            val x = xOf(h.toFloat())
            drawLine(
                color = labelColor.copy(alpha = 0.25f),
                start = Offset(x, barTop + barHeight + 2.dp.toPx()),
                end = Offset(x, barTop + barHeight + 6.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
            drawContext.canvas.nativeCanvas.drawText("${h}h", x, barTop + barHeight + 19.dp.toPx(), paint)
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

    Canvas(modifier = modifier) {
        if (trend.isEmpty()) return@Canvas
        val padTop = 20.dp.toPx()
        val padBottom = 22.dp.toPx()
        val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)
        val slotW = size.width / trend.size
        val barW = (slotW * 0.46f).coerceAtMost(28.dp.toPx())

        val values = trend.map { if (isMilk) it.milkMl.toFloat() else it.sleepMinutes / 60f }
        val maxV = max(values.maxOrNull() ?: 1f, if (isMilk) 100f else 1f)

        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(
                (labelColor.alpha * 255).toInt(),
                (labelColor.red * 255).toInt(),
                (labelColor.green * 255).toInt(),
                (labelColor.blue * 255).toInt(),
            )
            textSize = 10.dp.toPx()
            textAlign = android.graphics.Paint.Align.CENTER
        }

        trend.forEachIndexed { idx, item ->
            val v = values[idx]
            val cx = slotW * idx + slotW / 2f
            val h = if (v <= 0f) 3.dp.toPx() else (v / maxV * chartH).coerceAtLeast(6.dp.toPx())
            val top = padTop + chartH - h

            drawRoundRect(
                color = if (v > 0f) barColor else barColor.copy(alpha = 0.2f),
                topLeft = Offset(cx - barW / 2f, top),
                size = Size(barW, h),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
            )
            if (v > 0f) {
                val topLabel = if (isMilk) "${item.milkMl}" else "${"%.1f".format(v)}h"
                drawContext.canvas.nativeCanvas.drawText(topLabel, cx, top - 5.dp.toPx(), paint)
            }
            val dateLabel = "${item.date.monthValue}/${item.date.dayOfMonth}"
            drawContext.canvas.nativeCanvas.drawText(dateLabel, cx, padTop + chartH + 15.dp.toPx(), paint)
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
