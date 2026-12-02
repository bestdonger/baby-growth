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
}
