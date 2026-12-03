package com.family.babygrowth

import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.ui.diary.DiaryMemoryHelper
import com.family.babygrowth.ui.diary.DiarySearchHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class V42DiaryAndPickerTest {

    @Test
    fun diarySearchHelper_matchesMultiTokenCaseInsensitiveAcrossFieldsAndDate() {
        val zone = ZoneId.of("UTC")
        val d1 = LocalDate.of(2026, 6, 15).atStartOfDay(zone).toInstant().toEpochMilli()
        val d2 = LocalDate.of(2026, 11, 2).atStartOfDay(zone).toInstant().toEpochMilli()
        val entries = listOf(
            DiaryEntry(id = 1, childId = 1, time = d1, title = "海边旅行", content = "第一次看大海", milestone = "第一次出门") to emptyList<Photo>(),
            DiaryEntry(id = 2, childId = 1, time = d2, title = "Sunny Day", content = "学会自己扶站了", milestone = "第一次扶站") to emptyList<Photo>(),
        )

        assertEquals(2, DiarySearchHelper.filter(entries, "   ", zone).size)
        assertEquals(listOf(1L), DiarySearchHelper.filter(entries, "海边 第一次", zone).map { it.first.id })
        assertEquals(listOf(2L), DiarySearchHelper.filter(entries, "sunny 扶站", zone).map { it.first.id })
        assertEquals(listOf(1L), DiarySearchHelper.filter(entries, "2026-06-15", zone).map { it.first.id })
        assertEquals(listOf(2L), DiarySearchHelper.filter(entries, "11月2日", zone).map { it.first.id })
        assertTrue(DiarySearchHelper.filter(entries, "海边 扶站", zone).isEmpty())
    }

    @Test
    fun diaryMemoryHelper_finds1m3m6mAndYearlyMemoriesOnly() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 3)

        fun entryOn(id: Long, date: LocalDate) =
            DiaryEntry(id = id, childId = 1, time = date.atStartOfDay(zone).toInstant().toEpochMilli(), content = "day $date") to emptyList<Photo>()

        val entries = listOf(
            entryOn(1, today), // 今天不算历史回顾
            entryOn(2, today.minusDays(10)), // 非整月/整年节点
            entryOn(3, today.minusMonths(1)), // 1个月前
            entryOn(4, today.minusMonths(6)), // 半年前
            entryOn(5, today.minusYears(1)), // 1年前
        )

        val memories = DiaryMemoryHelper.findMemories(entries, today = today, zone = zone)
        assertEquals(listOf(3L, 4L, 5L), memories.map { it.entry.id })
        assertEquals("1 个月前的今天", memories[0].label)
        assertEquals("半年前的今天", memories[1].label)
        assertEquals("1 年前的今天", memories[2].label)

        // 闰年 2/29 与月末 3/31 边界：2028-02-29 的 1 年前为 2027-02-28，2026-03-31 的 1 个月前为 2026-02-28
        val leapToday = LocalDate.of(2028, 2, 29)
        val leapMemories = DiaryMemoryHelper.findMemories(
            listOf(entryOn(10, LocalDate.of(2027, 2, 28))),
            today = leapToday,
            zone = zone,
        )
        assertEquals(listOf(10L), leapMemories.map { it.entry.id })
        assertEquals("1 年前的今天", leapMemories[0].label)

        val monthEndToday = LocalDate.of(2026, 3, 31)
        val monthEndMemories = DiaryMemoryHelper.findMemories(
            listOf(entryOn(11, LocalDate.of(2026, 2, 28))),
            today = monthEndToday,
            zone = zone,
        )
        assertEquals(listOf(11L), monthEndMemories.map { it.entry.id })
        assertEquals("1 个月前的今天", monthEndMemories[0].label)
    }
}
