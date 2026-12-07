package com.family.babygrowth

import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.DiaryVideo
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.ui.diary.DiaryGalleryHelper
import com.family.babygrowth.ui.diary.DiaryTimelineRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class DiaryTimelineLayoutTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun epochMs(year: Int, month: Int, day: Int, hour: Int, min: Int, sec: Int, zone: ZoneId = shanghai): Long =
        LocalDateTime.of(year, month, day, hour, min, sec).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun formatAgeChapterLabel_coversBirthMonthFirstMonthMonthsAndYears() {
        val birthDay = LocalDate.of(2026, 7, 25).toEpochDay()

        assertEquals("即将到来", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 7, 20)))
        assertEquals("出生首月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 7, 25)))
        assertEquals("出生首月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 7, 31)))
        // 跨到次月但未满 1 个月，仍在出生首月周期（7.25–8.24）
        assertEquals("出生首月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 8, 24)))
        assertEquals("1个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 8, 25)))
        assertEquals("3个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 11, 24)))
        assertEquals("4个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 11, 25)))
        assertEquals("4个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 12, 7)))
        assertEquals("4个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 12, 24)))
        assertEquals("5个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 12, 25)))
        assertEquals("1岁", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2027, 7, 30)))
        assertEquals("1岁3个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2027, 10, 28)))

        // 校验跨年区间与月底生日（1月31日出生在2月28日进入1个月）无重叠无缝隙
        val birth = LocalDate.of(2026, 7, 25)
        assertEquals("出生前", DiaryGalleryHelper.formatAgeMonthPeriodRange(birth, -1))
        assertEquals("2026.7.25–8.24", DiaryGalleryHelper.formatAgeMonthPeriodRange(birth, 0))
        assertEquals("2026.11.25–12.24", DiaryGalleryHelper.formatAgeMonthPeriodRange(birth, 4))
        assertEquals("2026.12.25–2027.1.24", DiaryGalleryHelper.formatAgeMonthPeriodRange(birth, 5))

        val jan31 = LocalDate.of(2026, 1, 31)
        assertEquals(0, DiaryGalleryHelper.resolveAgeMonthIndex(jan31, LocalDate.of(2026, 2, 27)))
        assertEquals(1, DiaryGalleryHelper.resolveAgeMonthIndex(jan31, LocalDate.of(2026, 2, 28)))
        assertEquals("2026.1.31–2.27", DiaryGalleryHelper.formatAgeMonthPeriodRange(jan31, 0))
        assertEquals("2026.2.28–3.30", DiaryGalleryHelper.formatAgeMonthPeriodRange(jan31, 1))
    }

    @Test
    fun buildTimelineLayout_emptyEntries_returnsEmpty() {
        val layout = DiaryGalleryHelper.buildTimelineLayout(
            entries = emptyList(),
            childBirthDay = LocalDate.of(2026, 7, 25).toEpochDay(),
            zone = shanghai,
        )
        assertTrue(layout.rows.isEmpty())
        assertTrue(layout.entryIdToRowIndex.isEmpty())
        assertTrue(layout.entrySyncIdToRowIndex.isEmpty())
    }

    @Test
    fun buildTimelineLayout_groupsMonthsAndSameDaysWithExactCountsAndFlags() {
        val birthDay = LocalDate.of(2026, 7, 25).toEpochDay()
        val e1 = DiaryEntry(
            id = 10L,
            syncId = "sync-10",
            childId = 1L,
            time = epochMs(2026, 12, 7, 16, 25, 11),
            title = "第一次翻身",
            milestone = "第一次翻身",
        )
        val e2 = DiaryEntry(
            id = 11L,
            syncId = "sync-11",
            childId = 1L,
            time = epochMs(2026, 12, 7, 9, 12, 4),
            title = "早上晒太阳",
        )
        val e3 = DiaryEntry(
            id = 12L,
            syncId = "sync-12",
            childId = 1L,
            time = epochMs(2026, 12, 5, 20, 41, 33),
            title = "称体重",
        )
        val e4 = DiaryEntry(
            id = 13L,
            syncId = "sync-13",
            childId = 1L,
            time = epochMs(2026, 11, 20, 18, 0, 0),
            title = "三个月记录",
        )

        val entries = listOf(
            e1 to listOf(
                Photo(id = 1, ownerType = Photo.DIARY, ownerId = 10L, path = "p1.webp", sort = 0),
                Photo(id = 2, ownerType = Photo.DIARY, ownerId = 10L, path = "p2.webp", sort = 1),
            ),
            e2 to listOf(
                Photo(id = 3, ownerType = Photo.DIARY, ownerId = 11L, path = "p3.webp", sort = 0),
            ),
            e3 to emptyList(),
            e4 to listOf(
                Photo(id = 4, ownerType = Photo.DIARY, ownerId = 13L, path = "p4.webp", sort = 0),
            ),
        )
        val videos = mapOf(
            "sync-10" to listOf(
                DiaryVideo(
                    id = 1L,
                    syncId = "v1",
                    childId = 1L,
                    diarySyncId = "sync-10",
                    videoPath = "v1.mp4",
                    posterPath = "v1.webp",
                    durationMs = 14_000L,
                ),
            ),
        )

        val layout = DiaryGalleryHelper.buildTimelineLayout(
            entries = entries,
            childBirthDay = birthDay,
            videosByDiarySyncId = videos,
            zone = shanghai,
        )

        // Expected rows:
        // 0: MonthChapter(age_4, 4个月, 2026.11.25–12.24, 3篇, 4张(3 photos + 1 video))
        // 1: EntryItem(e1, firstInDay=true, lastInDay=false, firstInMonth=true, lastInMonth=false, dayHasMilestone=true)
        // 2: EntryItem(e2, firstInDay=false, lastInDay=true, firstInMonth=false, lastInMonth=false, dayHasMilestone=true)
        // 3: EntryItem(e3, firstInDay=true, lastInDay=true, firstInMonth=false, lastInMonth=true, dayHasMilestone=false)
        // 4: MonthChapter(age_3, 3个月, 2026.10.25–11.24, 1篇, 1张)
        // 5: EntryItem(e4, firstInDay=true, lastInDay=true, firstInMonth=true, lastInMonth=true, isLastOverall=true)
        assertEquals(6, layout.rows.size)

        val age4Chapter = layout.rows[0] as DiaryTimelineRow.MonthChapter
        assertEquals("age_4", age4Chapter.yearMonthKey)
        assertEquals("4个月", age4Chapter.ageChapterLabel)
        assertEquals("2026.11.25–12.24", age4Chapter.yearMonthLabel)
        assertEquals(3, age4Chapter.entryCount)
        assertEquals(3, age4Chapter.photoCount)
        assertEquals(1, age4Chapter.videoCount)
        assertEquals(4, age4Chapter.mediaCount)
        assertTrue(age4Chapter.isFirstChapter)

        val row1 = layout.rows[1] as DiaryTimelineRow.EntryItem
        assertEquals(10L, row1.entry.id)
        assertTrue(row1.isFirstInDay)
        assertFalse(row1.isLastInDay)
        assertTrue(row1.isFirstInMonth)
        assertFalse(row1.isLastInMonth)
        assertTrue(row1.dayHasMilestone)
        assertEquals(2, row1.dayEntryCount)

        val row2 = layout.rows[2] as DiaryTimelineRow.EntryItem
        assertEquals(11L, row2.entry.id)
        assertFalse(row2.isFirstInDay)
        assertTrue(row2.isLastInDay)
        assertFalse(row2.isFirstInMonth)
        assertFalse(row2.isLastInMonth)
        assertTrue(row2.dayHasMilestone)
        assertEquals(2, row2.dayEntryCount)

        val row3 = layout.rows[3] as DiaryTimelineRow.EntryItem
        assertEquals(12L, row3.entry.id)
        assertTrue(row3.isFirstInDay)
        assertTrue(row3.isLastInDay)
        assertFalse(row3.isFirstInMonth)
        assertTrue(row3.isLastInMonth)
        assertFalse(row3.isLastOverall)
        assertFalse(row3.dayHasMilestone)
        assertEquals(1, row3.dayEntryCount)

        val age3Chapter = layout.rows[4] as DiaryTimelineRow.MonthChapter
        assertEquals("age_3", age3Chapter.yearMonthKey)
        assertEquals("3个月", age3Chapter.ageChapterLabel)
        assertEquals("2026.10.25–11.24", age3Chapter.yearMonthLabel)
        assertFalse(age3Chapter.isFirstChapter)
        assertEquals(1, age3Chapter.entryCount)
        assertEquals(1, age3Chapter.mediaCount)

        val row5 = layout.rows[5] as DiaryTimelineRow.EntryItem
        assertEquals(13L, row5.entry.id)
        assertTrue(row5.isFirstInMonth)
        assertTrue(row5.isLastInMonth)
        assertTrue(row5.isLastOverall)

        // Check row index mappings
        assertEquals(1, layout.entryIdToRowIndex[10L])
        assertEquals(2, layout.entryIdToRowIndex[11L])
        assertEquals(3, layout.entryIdToRowIndex[12L])
        assertEquals(5, layout.entryIdToRowIndex[13L])
        assertEquals(5, layout.entrySyncIdToRowIndex["sync-13"])
    }

    @Test
    fun resolveTimelineTarget_respectsSyncIdGuardAgainstReusedLocalId() {
        val birthDay = LocalDate.of(2026, 7, 25).toEpochDay()
        val e1 = DiaryEntry(id = 10L, syncId = "sync-A", childId = 1L, time = epochMs(2026, 12, 7, 10, 0, 0))
        val e2 = DiaryEntry(id = 20L, syncId = "sync-B", childId = 1L, time = epochMs(2026, 11, 1, 10, 0, 0))
        val entries = listOf(e1 to emptyList<Photo>(), e2 to emptyList<Photo>())
        val layout = DiaryGalleryHelper.buildTimelineLayout(entries, birthDay, zone = shanghai)

        // 1. Exact syncId hit even when local id changed
        val bySync = DiaryGalleryHelper.resolveTimelineTarget(layout, entries, entryId = 999L, entrySyncId = "sync-B")
        assertEquals(20L, bySync?.entryId)
        assertEquals(3, bySync?.rowIndex)

        // 2. Deleted syncId whose old local id=10L was reused by sync-A -> must NOT jump to sync-A
        val reusedLocal = DiaryGalleryHelper.resolveTimelineTarget(layout, entries, entryId = 10L, entrySyncId = "sync-DELETED")
        assertNull(reusedLocal)

        // 3. Fallback by local id when syncId is blank
        val byId = DiaryGalleryHelper.resolveTimelineTarget(layout, entries, entryId = 10L, entrySyncId = "")
        assertEquals(10L, byId?.entryId)
        assertEquals(1, byId?.rowIndex)

        // 4. Duplicate non-blank syncId across two distinct local IDs:
        //    - When local id is missing (e.g. synced recreate), fallback stays matched to first row (30L, row 1)
        //    - When local id still exists on the second duplicate (31L), exact (id + syncId) pair selects row 3!
        val dup1 = DiaryEntry(id = 30L, syncId = "sync-DUP", childId = 1L, time = epochMs(2026, 12, 8, 9, 0, 0))
        val dup2 = DiaryEntry(id = 31L, syncId = "sync-DUP", childId = 1L, time = epochMs(2026, 10, 1, 9, 0, 0))
        val dupEntries = listOf(dup1 to emptyList<Photo>(), dup2 to emptyList<Photo>())
        val dupLayout = DiaryGalleryHelper.buildTimelineLayout(dupEntries, birthDay, zone = shanghai)
        val resolvedDupFallback = DiaryGalleryHelper.resolveTimelineTarget(dupLayout, dupEntries, entryId = 999L, entrySyncId = "sync-DUP")
        assertEquals(30L, resolvedDupFallback?.entryId)
        assertEquals(1, resolvedDupFallback?.rowIndex)
        assertEquals(1, dupLayout.entrySyncIdToRowIndex["sync-DUP"])

        val resolvedDupExact = DiaryGalleryHelper.resolveTimelineTarget(dupLayout, dupEntries, entryId = 31L, entrySyncId = "sync-DUP")
        assertEquals(31L, resolvedDupExact?.entryId)
        assertEquals(3, resolvedDupExact?.rowIndex)
    }

    @Test
    fun buildTimelineLayout_respectsTimezoneAcrossMidnight() {
        val birthDay = LocalDate.of(2026, 12, 1).toEpochDay()
        val utc = ZoneId.of("UTC")
        // 2026-12-07 00:15:00 +08:00 == 2026-12-06 16:15:00 UTC
        val t1 = epochMs(2026, 12, 7, 0, 15, 0, shanghai)
        // 2026-12-06 23:45:00 +08:00 == 2026-12-06 15:45:00 UTC
        val t2 = epochMs(2026, 12, 6, 23, 45, 0, shanghai)
        val entries = listOf(
            DiaryEntry(id = 1L, childId = 1L, time = t1) to emptyList<Photo>(),
            DiaryEntry(id = 2L, childId = 1L, time = t2) to emptyList<Photo>(),
        )

        val shLayout = DiaryGalleryHelper.buildTimelineLayout(entries, birthDay, zone = shanghai)
        val utcLayout = DiaryGalleryHelper.buildTimelineLayout(entries, birthDay, zone = utc)

        // In Shanghai: Dec 7 and Dec 6 -> two separate days
        assertTrue((shLayout.rows[1] as DiaryTimelineRow.EntryItem).isLastInDay)
        assertTrue((shLayout.rows[2] as DiaryTimelineRow.EntryItem).isFirstInDay)

        // In UTC: both on Dec 6 -> grouped into the same day!
        assertFalse((utcLayout.rows[1] as DiaryTimelineRow.EntryItem).isLastInDay)
        assertFalse((utcLayout.rows[2] as DiaryTimelineRow.EntryItem).isFirstInDay)
    }

    @Test
    fun formatTimelineCardTimestamp_showsConsistentDateAndTimeAcrossAllEntries() {
        val dec7 = epochMs(2026, 12, 7, 9, 12, 4, shanghai)
        val prevYear = epochMs(2025, 12, 7, 20, 41, 33, shanghai)
        val crossMidnight = epochMs(2026, 12, 7, 0, 5, 9, shanghai) // 2026-12-06 16:05:09 UTC

        // 1. Same year: compact "M月d日 HH:mm:ss"
        assertEquals(
            "12月7日 09:12:04",
            DiaryGalleryHelper.formatTimelineCardTimestamp(dec7, todayYear = 2026, zone = shanghai),
        )

        // 2. Different year: full "yyyy-MM-dd HH:mm:ss"
        assertEquals(
            "2025-12-07 20:41:33",
            DiaryGalleryHelper.formatTimelineCardTimestamp(prevYear, todayYear = 2026, zone = shanghai),
        )

        // 3. Timezone consistency across midnight
        assertEquals(
            "12月7日 00:05:09",
            DiaryGalleryHelper.formatTimelineCardTimestamp(crossMidnight, todayYear = 2026, zone = shanghai),
        )
        assertEquals(
            "12月6日 16:05:09",
            DiaryGalleryHelper.formatTimelineCardTimestamp(crossMidnight, todayYear = 2026, zone = ZoneId.of("UTC")),
        )
    }
}
