package com.family.babygrowth.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

data class CareDateTime(
    val date: LocalDate,
    val hour: Int,
    val minute: Int,
)

/** 纯逻辑喂奶/照护时间转换与校验工具（便于单元测试） */
object CareTimeHelper {
    const val FUTURE_TOLERANCE_MS = 60_000L

    fun toEpochMillis(
        date: LocalDate,
        hour: Int,
        minute: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        return LocalDateTime.of(date, LocalTime.of(safeHour, safeMinute))
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
    }

    fun fromEpochMillis(
        millis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): CareDateTime {
        val dt = Instant.ofEpochMilli(millis).atZone(zoneId).toLocalDateTime()
        return CareDateTime(date = dt.toLocalDate(), hour = dt.hour, minute = dt.minute)
    }

    fun formatFriendly(
        date: LocalDate,
        hour: Int,
        minute: Int,
        today: LocalDate = LocalDate.now(),
    ): String {
        val timeStr = "%02d:%02d".format(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        val dayLabel = when (date) {
            today -> "今天"
            today.minusDays(1) -> "昨天"
            else -> if (date.year == today.year) Formatters.dateShort(date) else Formatters.date(date)
        }
        return "$dayLabel $timeStr"
    }

    fun isFutureTime(
        selectedMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        toleranceMs: Long = FUTURE_TOLERANCE_MS,
    ): Boolean = selectedMillis > nowMillis + toleranceMs

    /**
     * 解析「开启实时睡眠计时」应写入的入睡时间戳：
     * - 超过未来容差（> now + toleranceMs）时返回 null 拒绝提交；
     * - 在容差内但略晚于 now 时钳位到 now，避免计时器卡在 00:00 等待；
     * - 历史或当前时刻原样返回。
     */
    fun resolveActiveSleepStartMillis(
        selectedMillis: Long,
        nowMillis: Long,
        toleranceMs: Long = FUTURE_TOLERANCE_MS,
    ): Long? {
        if (isFutureTime(selectedMillis, nowMillis, toleranceMs)) return null
        return minOf(selectedMillis, nowMillis)
    }

    /** 睡眠进行中横幅与按钮的简洁入睡时刻标签：今天仅显示 HH:mm，跨日带昨天/日期 */
    fun formatSleepStartShort(
        startMillis: Long,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val parts = fromEpochMillis(startMillis, zoneId)
        val timeStr = "%02d:%02d".format(parts.hour, parts.minute)
        return when (parts.date) {
            today -> timeStr
            today.minusDays(1) -> "昨天 $timeStr"
            else -> if (parts.date.year == today.year) {
                "${Formatters.dateShort(parts.date)} $timeStr"
            } else {
                "${Formatters.date(parts.date)} $timeStr"
            }
        }
    }

    /**
     * 计算秒级计时器距离下一次秒数跳动（相对 startMillis 整秒边界）的等待毫秒数：
     * - startMillis <= nowMillis 时对齐 (nowMillis - startMillis) % 1000 的下一整秒；
     * - 异常未来时间戳时安全步进等待，不产生负延迟。
     */
    fun nextSecondTickDelayMs(startMillis: Long, nowMillis: Long): Long {
        if (nowMillis < startMillis) {
            return (startMillis - nowMillis).coerceIn(50L, 1_000L)
        }
        val rem = (nowMillis - startMillis) % 1_000L
        return (1_000L - rem).coerceIn(50L, 1_000L)
    }

    fun elapsedSeconds(startMillis: Long, nowMillis: Long): Long =
        ((nowMillis - startMillis).coerceAtLeast(0L)) / 1_000L
}
