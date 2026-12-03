package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.ui.care.CareHistoryHelper
import com.family.babygrowth.ui.diary.SlideSelectHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class V41UxPolishTest {

    @Test
    fun careHistoryRange_normalizesFormatsAndSlicesBothBounds() {
        val zone = ZoneId.of("UTC")
        val d1 = LocalDate.of(2026, 11, 20)
        val d2 = LocalDate.of(2026, 11, 25)
        assertEquals(d1 to d2, CareHistoryHelper.normalizeRange(d2, d1))
        assertEquals("2026-11-20 当天", CareHistoryHelper.formatRangeLabel(d1, d1))
        assertEquals("2026-11-20 ~ 2026-11-25（共 6 天）", CareHistoryHelper.formatRangeLabel(d2, d1))

        val startMs = CareHistoryHelper.rangeStartMillis(d1, zone)!!
        val endMs = CareHistoryHelper.beforeExclusiveMillis(d2, zone)!!
        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.FORMULA, start = startMs - 1L), // 早于区间
            CareLog(id = 2, childId = 1, kind = CareKind.FORMULA, start = startMs), // 恰在区间起点
            CareLog(id = 3, childId = 1, kind = CareKind.SLEEP, start = endMs - 1L), // 恰在区间终点前 1ms
            CareLog(id = 4, childId = 1, kind = CareKind.FORMULA, start = endMs), // 恰在次日零点（排除）
        )

        val slice = CareHistoryHelper.slicePage(
            rawRows = logs,
            expectedChildId = 1L,
            kinds = null,
            visibleLimit = 10,
            zone = zone,
            startInclusive = startMs,
            beforeExclusive = endMs,
        )
        assertEquals(listOf(2L, 3L), slice.items.map { it.id })
        assertFalse(slice.hasMore)

        val milkOnly = CareHistoryHelper.slicePage(
            rawRows = logs,
            expectedChildId = 1L,
            kinds = listOf(CareKind.FORMULA),
            visibleLimit = 10,
            zone = zone,
            startInclusive = startMs,
            beforeExclusive = endMs,
        )
        assertEquals(listOf(2L), milkOnly.items.map { it.id })
    }

    @Test
    fun firstMonthRange_clampsToToday() {
        val earliest = LocalDate.of(2026, 12, 1)
        val today = LocalDate.of(2026, 12, 3)
        assertEquals(earliest to today, CareHistoryHelper.firstMonthRange(earliest, today))

        val oldEarliest = LocalDate.of(2026, 2, 10)
        assertEquals(
            oldEarliest to LocalDate.of(2026, 2, 28),
            CareHistoryHelper.firstMonthRange(oldEarliest, today),
        )
    }

    @Test
    fun slideSelectHelper_supportsForwardBackwardRetractCapAndDeselect() {
        val allIds = listOf(10L, 11L, 12L, 13L, 14L, 15L)

        // 正向拖动 1..4
        val forward = SlideSelectHelper.applyDragRange(
            baseSelection = listOf(10L),
            allIds = allIds,
            anchorIndex = 1,
            currentIndex = 4,
            selectMode = true,
            maxSelection = 9,
        )
        assertEquals(listOf(10L, 11L, 12L, 13L, 14L), forward)

        // 手指往回滑到 2 -> 自动撤回 3、4
        val retracted = SlideSelectHelper.applyDragRange(
            baseSelection = listOf(10L),
            allIds = allIds,
            anchorIndex = 1,
            currentIndex = 2,
            selectMode = true,
            maxSelection = 9,
        )
        assertEquals(listOf(10L, 11L, 12L), retracted)

        // 达到上限截断（maxSelection = 3）
        val capped = SlideSelectHelper.applyDragRange(
            baseSelection = listOf(10L),
            allIds = allIds,
            anchorIndex = 1,
            currentIndex = 5,
            selectMode = true,
            maxSelection = 3,
        )
        assertEquals(listOf(10L, 11L, 12L), capped)

        // 反向拖动（4 -> 2）按滑动方向编号
        val reverse = SlideSelectHelper.applyDragRange(
            baseSelection = emptyList(),
            allIds = allIds,
            anchorIndex = 4,
            currentIndex = 2,
            selectMode = true,
            maxSelection = 9,
        )
        assertEquals(listOf(14L, 13L, 12L), reverse)

        // 取消选中模式：从已选的 12 滑到 14，移除 12..14
        val deselected = SlideSelectHelper.applyDragRange(
            baseSelection = listOf(10L, 11L, 12L, 13L, 14L),
            allIds = allIds,
            anchorIndex = 2,
            currentIndex = 4,
            selectMode = false,
            maxSelection = 9,
        )
        assertEquals(listOf(10L, 11L), deselected)

        // 单点切换
        val t1 = SlideSelectHelper.toggleSingle(emptyList(), 10L, maxSelection = 2)
        val t2 = SlideSelectHelper.toggleSingle(t1, 11L, maxSelection = 2)
        val t3 = SlideSelectHelper.toggleSingle(t2, 12L, maxSelection = 2) // 超上限忽略
        val t4 = SlideSelectHelper.toggleSingle(t3, 10L, maxSelection = 2) // 取消 10
        assertEquals(listOf(11L), t4)
        assertTrue(t3.size == 2)
    }
}
