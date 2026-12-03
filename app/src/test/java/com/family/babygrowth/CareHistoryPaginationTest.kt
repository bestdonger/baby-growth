package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodItem
import com.family.babygrowth.data.SolidFoodLedger
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.ui.care.CareHistoryHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CareHistoryPaginationTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun paginationHandlesOver12000LogsPastOld2000CapWithSameTimestampTies() {
        val baseTime = LocalDate.of(2025, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val total = 12_500
        // 构造 12,500 条记录（包含同毫秒 start 冲突，按 start DESC, id DESC 排序）
        val allSorted = (1..total).map { i ->
            val groupTime = baseTime + (i / 3) * 60_000L
            val kind = when {
                i == 1 -> CareKind.SOLID // 最早第 1 条（第 1 个月）是辅食
                i % 5 == 0 -> CareKind.SLEEP
                else -> CareKind.FORMULA
            }
            CareLog(
                id = i.toLong(),
                childId = 1L,
                kind = kind,
                start = groupTime,
                end = groupTime,
                solidDetails = if (kind == CareKind.SOLID) SolidDetails(listOf(SolidFoodItem("强化铁米粉", true)), revisedAt = 1L) else null,
            )
        }.sortedWith(compareByDescending<CareLog> { it.start }.thenByDescending { it.id })

        // 模拟页面逐级加载超过旧 2000 条上限
        val page1 = CareHistoryHelper.slicePage(
            rawRows = allSorted.take(CareHistoryHelper.DEFAULT_PAGE_SIZE + 1),
            expectedChildId = 1L,
            kinds = null,
            visibleLimit = CareHistoryHelper.DEFAULT_PAGE_SIZE,
            jumpDate = null,
            zone = zone,
        )
        assertEquals(100, page1.items.size)
        assertTrue(page1.hasMore)

        val page2500 = CareHistoryHelper.slicePage(
            rawRows = allSorted.take(2501),
            expectedChildId = 1L,
            kinds = null,
            visibleLimit = 2500,
            jumpDate = null,
            zone = zone,
        )
        assertEquals(2500, page2500.items.size)
        assertTrue(page2500.hasMore)

        // 到达最底部 12,500 条时 hasMore 必须为 false，且能直达最早记录 id=1
        val pageAll = CareHistoryHelper.slicePage(
            rawRows = allSorted.take(total + 1),
            expectedChildId = 1L,
            kinds = null,
            visibleLimit = total,
            jumpDate = null,
            zone = zone,
        )
        assertEquals(total, pageAll.items.size)
        assertFalse(pageAll.hasMore)
        assertEquals(1L, pageAll.items.last().id)

        // 独立辅食查询不受 100 条分页限制，可直接看到第 1 个月的辅食记录
        val solidSnapshot = SolidFoodLedger.build(allSorted.filter { it.kind == CareKind.SOLID })
        assertEquals(1, solidSnapshot.foods.size)
        assertEquals("强化铁米粉", solidSnapshot.foods.first().displayName)
    }

    @Test
    fun dateJumpAndFirstMonthJumpHandleEmptyDayAndMonthClamping() {
        val dEarly = LocalDate.of(2025, 3, 5)
        val dJumpEmpty = LocalDate.of(2025, 3, 10)
        val today = LocalDate.of(2025, 3, 20)

        val earlyStart = dEarly.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val newerStaleStart = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val beforeExcl = CareHistoryHelper.beforeExclusiveMillis(dJumpEmpty, zone)!!
        // 即使传入包含旧查询残留的更新记录，slicePage 也必须按 beforeExclusive 严格过滤掉超范围数据
        val rows = listOf(
            CareLog(id = 2, childId = 1, kind = CareKind.FORMULA, start = newerStaleStart, end = newerStaleStart, amountMl = 150),
            CareLog(id = 1, childId = 1, kind = CareKind.FORMULA, start = earlyStart, end = earlyStart, amountMl = 120),
        )

        val slice = CareHistoryHelper.slicePage(
            rawRows = rows,
            expectedChildId = 1L,
            kinds = null,
            visibleLimit = 100,
            jumpDate = dJumpEmpty,
            zone = zone,
            beforeExclusive = beforeExcl,
        )
        assertEquals(1, slice.items.size)
        assertEquals(1L, slice.items.single().id)
        assertFalse(slice.jumpDateHasRecords)

        // 最早记录日直接返回实际本地日期（不再强制跳到月底）
        assertEquals(dEarly, CareHistoryHelper.earliestRecordDate(earlyStart, zone = zone))
        assertNull(CareHistoryHelper.earliestRecordDate(null, zone = zone))
        assertNull(CareHistoryHelper.earliestRecordDate(0L, zone = zone))

        // 首个记录月在当月时，自动截断到 today
        assertEquals(today, CareHistoryHelper.firstMonthJumpDate(earlyStart, today = today, zone = zone))
        // 首个记录月在历史月份时，跳到该月月底
        assertEquals(
            LocalDate.of(2025, 3, 31),
            CareHistoryHelper.firstMonthJumpDate(earlyStart, today = LocalDate.of(2025, 8, 1), zone = zone),
        )
        assertNull(CareHistoryHelper.firstMonthJumpDate(null, today = today, zone = zone))
    }
}
