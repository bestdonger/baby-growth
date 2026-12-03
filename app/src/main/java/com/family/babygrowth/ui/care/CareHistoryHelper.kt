package com.family.babygrowth.ui.care

import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.db.CareLog
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class CarePageSlice(
    val items: List<CareLog>,
    val hasMore: Boolean,
    val jumpDateHasRecords: Boolean,
)

/**
 * 照护记录历史分页与日期区间筛选纯逻辑（便于 12,000+ 条压测与边界单测）。
 */
object CareHistoryHelper {
    const val DEFAULT_PAGE_SIZE: Int = 100

    fun rangeStartMillis(
        startDate: LocalDate?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? = startDate?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()

    fun beforeExclusiveMillis(
        endDate: LocalDate?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? = endDate?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()

    fun normalizeRange(a: LocalDate, b: LocalDate): Pair<LocalDate, LocalDate> =
        if (!a.isAfter(b)) a to b else b to a

    fun formatRangeLabel(start: LocalDate, end: LocalDate): String {
        val (s, e) = normalizeRange(start, end)
        return if (s == e) {
            "${Formatters.date(s)} 当天"
        } else {
            val days = ChronoUnit.DAYS.between(s, e) + 1
            "${Formatters.date(s)} ~ ${Formatters.date(e)}（共 ${days} 天）"
        }
    }

    fun earliestRecordDate(
        earliestStartMillis: Long?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): LocalDate? {
        if (earliestStartMillis == null || earliestStartMillis <= 0L) return null
        return Instant.ofEpochMilli(earliestStartMillis).atZone(zone).toLocalDate()
    }

    fun firstMonthRange(
        earliestDate: LocalDate,
        today: LocalDate = LocalDate.now(),
    ): Pair<LocalDate, LocalDate> {
        val endOfMonth = YearMonth.from(earliestDate).atEndOfMonth()
        val clampedEnd = if (endOfMonth.isAfter(today)) today else endOfMonth
        return normalizeRange(earliestDate, clampedEnd)
    }

    fun firstMonthJumpDate(
        earliestStartMillis: Long?,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): LocalDate? {
        val earliestDate = earliestRecordDate(earliestStartMillis, zone) ?: return null
        val endOfMonth = YearMonth.from(earliestDate).atEndOfMonth()
        return if (endOfMonth.isAfter(today)) today else endOfMonth
    }

    fun slicePage(
        rawRows: List<CareLog>,
        expectedChildId: Long,
        kinds: List<String>?,
        visibleLimit: Int,
        jumpDate: LocalDate? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        startInclusive: Long? = null,
        beforeExclusive: Long? = beforeExclusiveMillis(jumpDate, zone),
    ): CarePageSlice {
        val safeLimit = visibleLimit.coerceAtLeast(1)
        val filtered = rawRows.filter { log ->
            log.childId == expectedChildId &&
                (kinds == null || log.kind in kinds) &&
                (startInclusive == null || log.start >= startInclusive) &&
                (beforeExclusive == null || log.start < beforeExclusive)
        }
        val hasMore = filtered.size > safeLimit
        val items = if (hasMore) filtered.take(safeLimit) else filtered
        val jumpDateHasRecords = jumpDate == null || items.any { log ->
            Instant.ofEpochMilli(log.start).atZone(zone).toLocalDate() == jumpDate
        }
        return CarePageSlice(
            items = items,
            hasMore = hasMore,
            jumpDateHasRecords = jumpDateHasRecords,
        )
    }
}
