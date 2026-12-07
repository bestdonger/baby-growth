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
        assertEquals("出生月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 7, 25)))
        assertEquals("出生月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 7, 31)))
        // 跨到次月但未满 1 个月
        assertEquals("第1个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 8, 10)))
        assertEquals("1个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 8, 25)))
        assertEquals("4个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2026, 12, 7)))
        assertEquals("1岁", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2027, 7, 30)))
        assertEquals("1岁3个月", DiaryGalleryHelper.formatAgeChapterLabel(birthDay, LocalDate.of(2027, 10, 28)))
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
            time = epochMs(2026, 11, 28, 18, 0, 0),
            title = "十一月记录",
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
        // 0: MonthChapter(2026-12, 4个月, 3篇, 4张(3 photos + 1 video))
        // 1: EntryItem(e1, firstInDay=true, lastInDay=false, firstInMonth=true, lastInMonth=false, dayHasMilestone=true)
        // 2: EntryItem(e2, firstInDay=false, lastInDay=true, firstInMonth=false, lastInMonth=false, dayHasMilestone=true)
        // 3: EntryItem(e3, firstInDay=true, lastInDay=true, firstInMonth=false, lastInMonth=true, dayHasMilestone=false)
        // 4: MonthChapter(2026-11, 4个月, 1篇, 1张)
        // 5: EntryItem(e4, firstInDay=true, lastInDay=true, firstInMonth=true, lastInMonth=true, isLastOverall=true)
        assertEquals(6, layout.rows.size)

        val decChapter = layout.rows[0] as DiaryTimelineRow.MonthChapter
        assertEquals("2026-12", decChapter.yearMonthKey)
        assertEquals("4个月", decChapter.ageChapterLabel)
        assertEquals("2026年12月", decChapter.yearMonthLabel)
        assertEquals(3, decChapter.entryCount)
        assertEquals(4, decChapter.mediaCount)
        assertTrue(decChapter.isFirstChapter)

        val row1 = layout.rows[1] as DiaryTimelineRow.EntryItem
        assertEquals(10L, row1.entry.id)
        assertTrue(row1.isFirstInDay)
        assertFalse(row1.isLastInDay)
        assertTrue(row1.isFirstInMonth)
        assertFalse(row1.isLastInMonth)
        assertTrue(row1.dayHasMilestone)

        val row2 = layout.rows[2] as DiaryTimelineRow.EntryItem
        assertEquals(11L, row2.entry.id)
        assertFalse(row2.isFirstInDay)
        assertTrue(row2.isLastInDay)
        assertFalse(row2.isFirstInMonth)
        assertFalse(row2.isLastInMonth)
        assertTrue(row2.dayHasMilestone)

        val row3 = layout.rows[3] as DiaryTimelineRow.EntryItem
        assertEquals(12L, row3.entry.id)
        assertTrue(row3.isFirstInDay)
        assertTrue(row3.isLastInDay)
        assertFalse(row3.isFirstInMonth)
        assertTrue(row3.isLastInMonth)
        assertFalse(row3.isLastOverall)
        assertFalse(row3.dayHasMilestone)

        val novChapter = layout.rows[4] as DiaryTimelineRow.MonthChapter
        assertEquals("2026-11", novChapter.yearMonthKey)
        assertFalse(novChapter.isFirstChapter)
        assertEquals(1, novChapter.entryCount)
        assertEquals(1, novChapter.mediaCount)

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
    fun resolveStickyTimelineDate_showsOnlyAfterDayHeaderScrollsOffOrOnFollowupEntries() {
        val birthDay = LocalDate.of(2026, 7, 25).toEpochDay()
        val entries = listOf(
            DiaryEntry(id = 1L, childId = 1L, time = epochMs(2026, 12, 7, 18, 0, 0), milestone = "第一次翻身") to emptyList<Photo>(),
            DiaryEntry(id = 2L, childId = 1L, time = epochMs(2026, 12, 7, 14, 0, 0)) to emptyList<Photo>(),
            DiaryEntry(id = 3L, childId = 1L, time = epochMs(2026, 12, 7, 9, 0, 0)) to emptyList<Photo>(),
            DiaryEntry(id = 4L, childId = 1L, time = epochMs(2026, 12, 5, 20, 0, 0)) to emptyList<Photo>(),
        )
        val layout = DiaryGalleryHelper.buildTimelineLayout(entries, birthDay, zone = shanghai)
        // Rows: 0=Chapter(Dec), 1=Dec7#1, 2=Dec7#2, 3=Dec7#3, 4=Dec5#1
        val thresholdPx = 80

        // 1. Header card above timeline (headerOffset=1, index=0) -> hidden
        assertNull(DiaryGalleryHelper.resolveStickyTimelineDate(layout, headerOffset = 1, firstVisibleItemIndex = 0, firstVisibleItemScrollOffsetPx = 200, dayHeaderThresholdPx = thresholdPx))

        // 2. MonthChapter at top (headerOffset=1, index=1 -> row 0) -> hidden
        assertNull(DiaryGalleryHelper.resolveStickyTimelineDate(layout, headerOffset = 1, firstVisibleItemIndex = 1, firstVisibleItemScrollOffsetPx = 50, dayHeaderThresholdPx = thresholdPx))

        // 3. First entry of Dec 7 with day header still visible (offset < 80) -> hidden
        assertNull(DiaryGalleryHelper.resolveStickyTimelineDate(layout, headerOffset = 1, firstVisibleItemIndex = 2, firstVisibleItemScrollOffsetPx = 40, dayHeaderThresholdPx = thresholdPx))

        // 4. First entry of Dec 7 scrolled past its day header (offset >= 80) -> shown!
        val midFirst = DiaryGalleryHelper.resolveStickyTimelineDate(layout, headerOffset = 1, firstVisibleItemIndex = 2, firstVisibleItemScrollOffsetPx = 80, dayHeaderThresholdPx = thresholdPx)
        assertEquals(LocalDate.of(2026, 12, 7), midFirst?.date)
        assertTrue(midFirst?.dayHasMilestone == true)
        assertEquals(3, midFirst?.dayEntryCount)
        assertEquals(1, midFirst?.dayFirstRowIndex)

        // 5. Second & third entries of Dec 7 even at scrollOffset = 0 -> ALWAYS shown!
        val second = DiaryGalleryHelper.resolveStickyTimelineDate(layout, headerOffset = 1, firstVisibleItemIndex = 3, firstVisibleItemScrollOffsetPx = 0, dayHeaderThresholdPx = thresholdPx)
        assertEquals(LocalDate.of(2026, 12, 7), second?.date)
        assertEquals(3, second?.dayEntryCount)
        assertEquals(1, second?.dayFirstRowIndex)

        val third = DiaryGalleryHelper.resolveStickyTimelineDate(layout, headerOffset = 1, firstVisibleItemIndex = 4, firstVisibleItemScrollOffsetPx = 0, dayHeaderThresholdPx = thresholdPx)
        assertEquals(LocalDate.of(2026, 12, 7), third?.date)

        // 6. Reached Dec 5 first entry at offset 0 -> Dec 5 header is visible, so sticky hides!
        assertNull(DiaryGalleryHelper.resolveStickyTimelineDate(layout, headerOffset = 1, firstVisibleItemIndex = 5, firstVisibleItemScrollOffsetPx = 0, dayHeaderThresholdPx = thresholdPx))

        // 7. Scrolled into Dec 5 card past header -> shows Dec 5 (dayEntryCount = 1, no milestone)
        val dec5 = DiaryGalleryHelper.resolveStickyTimelineDate(layout, headerOffset = 1, firstVisibleItemIndex = 5, firstVisibleItemScrollOffsetPx = 100, dayHeaderThresholdPx = thresholdPx)
        assertEquals(LocalDate.of(2026, 12, 5), dec5?.date)
        assertFalse(dec5?.dayHasMilestone == true)
        assertEquals(1, dec5?.dayEntryCount)
        assertEquals(4, dec5?.dayFirstRowIndex)
    }
}
