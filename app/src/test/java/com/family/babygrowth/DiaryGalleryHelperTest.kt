package com.family.babygrowth

import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.DiaryVideo
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.ui.diary.DiaryGalleryHelper
import com.family.babygrowth.ui.diary.PhotoIdentity
import com.family.babygrowth.ui.diary.WallRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class DiaryGalleryHelperTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val birthDay = LocalDate.of(2026, 6, 1).toEpochDay()

    private fun ms(date: LocalDate, hour: Int = 10): Long =
        date.atTime(LocalTime.of(hour, 0)).atZone(zone).toInstant().toEpochMilli()

    private val diary = DiaryEntry(id = 1, childId = 1, time = ms(LocalDate.of(2026, 12, 15)), syncId = "entry")
    private val oct = Photo(ownerType = Photo.DIARY, ownerId = 1, path = "oct",
        capturedAt = ms(LocalDate.of(2026, 10, 31)), captureSource = 2)
    private val nov = DiaryVideo(childId = 1, diarySyncId = "entry", syncId = "video", videoPath = "movie",
        posterPath = "nov", capturedAt = ms(LocalDate.of(2026, 11, 1)), captureSource = 1)

    @Test
    fun mixedMonths() {
        val photos = listOf(oct, oct.copy(path = "dec", capturedAt = ms(LocalDate.of(2026, 12, 1))))
        val entries = listOf(diary to photos)
        val wall = DiaryGalleryHelper.buildWallLayout(entries, birthDay, zone, mapOf("entry" to listOf(nov)))
        assertEquals(listOf("dec", "nov", "oct"), wall.photos.map { it.path })
        assertEquals(listOf("2026年12月", "2026年11月", "2026年10月"), wall.months.map { it.monthKey })
        assertEquals(listOf(0, 2, 4), wall.months.map { it.lazyIndex })
        val video = wall.photos[1]
        assertEquals("movie", video.videoPath)
        assertEquals("2026-11-01 10:00:00 · 5个月", video.caption)
        assertEquals("2026-10-31 10:00:00 · 4个月30天", wall.photos.last().caption)
        val timeline = DiaryGalleryHelper.buildTimelineLayout(entries, birthDay, zone = zone)
        assertEquals(diary.id, DiaryGalleryHelper.resolveTimelineTarget(timeline, entries, video.entryId, video.entrySyncId)?.entryId)
        val gallery = DiaryGalleryHelper.buildEntryGallery(diary, photos, birthDay, zone, listOf(nov))
        assertEquals(listOf("oct", "dec", "nov"), gallery.map { it.path })
        assertTrue(gallery.all { it.caption.startsWith("2026-12-15") })
    }

    @Test
    fun sameSecond() {
        val second = requireNotNull(oct.capturedAt)
        val photos = listOf(oct, oct.copy(path = "later", capturedAt = second + 1_000))
        val video = nov.copy(capturedAt = second + 999)
        val wall = DiaryGalleryHelper.buildWallLayout(listOf(diary to photos), birthDay, zone, mapOf("entry" to listOf(video)))
        assertEquals(listOf("later", "oct", "nov"), wall.photos.map { it.path })
    }

    @Test
    fun redateAndReturnTarget() {
        val photos = listOf(oct, oct.copy(path = "unknown", capturedAt = null, captureSource = 0))
        val before = DiaryGalleryHelper.buildWallLayout(listOf(diary to photos), birthDay, zone)
        val moved = diary.copy(createdAt = ms(LocalDate.of(2026, 9, 3)))
        val after = DiaryGalleryHelper.buildWallLayout(listOf(moved to photos), birthDay, zone)
        assertEquals("unknown", before.photos.first().path)
        assertEquals(before.photos.last(), after.photos.first())
        assertEquals("2026-09-03 10:00:00 · 3个月2天", after.photos.last().caption)
        val target = DiaryGalleryHelper.resolveWallReturnTarget(after, before.photos, 0)
        assertEquals(3, target?.rowIndex)
        assertEquals(before.photos.first().identity, target?.highlightIdentity)
    }

    @Test
    fun wallLayoutMapsMonthsRowsAndDuplicatePathsUniquely() {
        val decEntry = DiaryEntry(id = 10, childId = 1, time = ms(LocalDate.of(2026, 12, 1)), title = "十二月")
        val novEntry = DiaryEntry(id = 9, childId = 1, time = ms(LocalDate.of(2026, 11, 20)), milestone = "会翻身")
        val entries = listOf(
            decEntry to listOf(
                Photo(id = 1, ownerType = Photo.DIARY, ownerId = 10, path = "photos/a.jpg", sort = 0),
                Photo(id = 2, ownerType = Photo.DIARY, ownerId = 10, path = "photos/a.jpg", sort = 1),
                Photo(id = 3, ownerType = Photo.DIARY, ownerId = 10, path = "photos/b.jpg", sort = 2),
                Photo(id = 4, ownerType = Photo.DIARY, ownerId = 10, path = "photos/c.jpg", sort = 3),
            ),
            novEntry to listOf(
                Photo(id = 5, ownerType = Photo.DIARY, ownerId = 9, path = "photos/a.jpg", sort = 0),
            ),
        )

        val layout = DiaryGalleryHelper.buildWallLayout(entries, birthDay, zone)
        // 行布局：0=2026年12月标题, 1=第1行(3张), 2=第2行(1张), 3=2026年11月标题, 4=第1行(1张)
        assertEquals(5, layout.rows.size)
        assertEquals(5, layout.photos.size)
        assertEquals(2, layout.months.size)
        assertEquals("2026年12月", layout.months[0].monthKey)
        assertEquals(0, layout.months[0].lazyIndex)
        assertEquals("2026年11月", layout.months[1].monthKey)
        assertEquals(3, layout.months[1].lazyIndex)

        // 同一路径重复出现也能区分不同身份与所在行
        assertEquals(1, layout.photoToRowIndex[PhotoIdentity(10, "photos/a.jpg", 0)])
        assertEquals(1, layout.photoToRowIndex[PhotoIdentity(10, "photos/a.jpg", 1)])
        assertEquals(2, layout.photoToRowIndex[PhotoIdentity(10, "photos/c.jpg", 0)])
        assertEquals(4, layout.photoToRowIndex[PhotoIdentity(9, "photos/a.jpg", 0)])

        // 所有 LazyColumn row key 唯一
        assertEquals(layout.rows.size, layout.rows.map { it.key }.toSet().size)
        assertTrue(layout.rows[0] is WallRow.MonthHeader)
        assertTrue(layout.rows[4] is WallRow.PhotoRow)
    }

    @Test
    fun entryGalleryIncludesPhotosBeyondNineCardLimit() {
        val entry = DiaryEntry(id = 42, childId = 1, time = ms(LocalDate.of(2026, 12, 1)), title = "满月照")
        val photos = (0 until 12).map { idx ->
            Photo(id = idx.toLong() + 1, ownerType = Photo.DIARY, ownerId = 42, path = "photos/p$idx.jpg", sort = idx)
        }
        val gallery = DiaryGalleryHelper.buildEntryGallery(entry, photos, birthDay, zone)
        assertEquals(12, gallery.size)
        assertEquals("photos/p11.jpg", gallery[11].path)
        assertEquals(PhotoIdentity(42, "photos/p11.jpg", 0), gallery[11].identity)
    }

    @Test
    fun returnTargetTracksMonthMoveAndFallsBackOnDelete() {
        val e1 = DiaryEntry(id = 1, childId = 1, time = ms(LocalDate.of(2026, 12, 1)), title = "第一篇")
        val e2 = DiaryEntry(id = 2, childId = 1, time = ms(LocalDate.of(2026, 11, 15)), title = "第二篇")
        val initialEntries = listOf(
            e1 to listOf(
                Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/1.jpg", sort = 0),
                Photo(id = 2, ownerType = Photo.DIARY, ownerId = 1, path = "photos/2.jpg", sort = 1),
            ),
            e2 to listOf(
                Photo(id = 3, ownerType = Photo.DIARY, ownerId = 2, path = "photos/3.jpg", sort = 0),
            ),
        )
        val initialLayout = DiaryGalleryHelper.buildWallLayout(initialEntries, birthDay, zone)

        // 场景1：同步把 e2 从 11 月改到了 12 月 -> 合并到 12 月行，行索引确实发生变化（原 3 -> 新 1）
        val movedEntries = listOf(
            e1 to initialEntries[0].second,
            e2.copy(time = ms(LocalDate.of(2026, 12, 2))) to initialEntries[1].second,
        )
        val movedLayout = DiaryGalleryHelper.buildWallLayout(movedEntries, birthDay, zone)
        assertEquals(3, initialLayout.photoToRowIndex[PhotoIdentity(2, "photos/3.jpg", 0)])
        val movedTarget = DiaryGalleryHelper.resolveWallReturnTarget(movedLayout, initialLayout.photos, 2)
        assertNotNull(movedTarget)
        assertEquals(1, movedTarget!!.rowIndex)
        assertEquals(PhotoIdentity(2, "photos/3.jpg", 0), movedTarget.highlightIdentity)

        // 场景2：正在看的 photos/2.jpg 被删除 -> 回退到同一日记存活的 photos/1.jpg
        val siblingOnlyEntries = listOf(
            e1 to listOf(Photo(id = 11, ownerType = Photo.DIARY, ownerId = 1, path = "photos/1.jpg", sort = 0)),
            e2 to initialEntries[1].second,
        )
        val siblingLayout = DiaryGalleryHelper.buildWallLayout(siblingOnlyEntries, birthDay, zone)
        val siblingTarget = DiaryGalleryHelper.resolveWallReturnTarget(siblingLayout, initialLayout.photos, 1)
        assertNotNull(siblingTarget)
        assertEquals(PhotoIdentity(1, "photos/1.jpg", 0), siblingTarget!!.highlightIdentity)

        // 场景3：整条 e2 被删除 -> 回退到原相册相邻的存活照片 photos/2.jpg
        val deletedEntryLayout = DiaryGalleryHelper.buildWallLayout(listOf(initialEntries[0]), birthDay, zone)
        val neighborTarget = DiaryGalleryHelper.resolveWallReturnTarget(deletedEntryLayout, initialLayout.photos, 2)
        assertNotNull(neighborTarget)
        assertEquals(PhotoIdentity(1, "photos/2.jpg", 0), neighborTarget!!.highlightIdentity)

        // 场景4：全部清空 -> 返回 null 不崩溃
        val emptyLayout = DiaryGalleryHelper.buildWallLayout(emptyList(), birthDay, zone)
        assertNull(DiaryGalleryHelper.resolveWallReturnTarget(emptyLayout, initialLayout.photos, 0))
    }

    @Test
    fun resolveEntryIndexVerifiesSyncIdWhenLocalIdIsReused() {
        val reusedIdEntry = DiaryEntry(
            id = 5,
            childId = 1,
            time = ms(LocalDate.of(2026, 12, 1)),
            title = "同步新增的新日记",
            syncId = "sync-new-entry",
        )
        val entries = listOf(reusedIdEntry to emptyList<Photo>())
        // 旧记录（id=5, syncId=sync-old-deleted）已删且 id 被新记录复用 -> 不应误跳
        assertNull(DiaryGalleryHelper.resolveEntryIndex(entries, entryId = 5, entrySyncId = "sync-old-deleted"))
        // syncId 匹配时准确命中
        assertEquals(0, DiaryGalleryHelper.resolveEntryIndex(entries, entryId = 999, entrySyncId = "sync-new-entry"))
    }

    @Test
    fun unsavedChangeDetectorCatchesAnyFieldModification() {
        val d = LocalDate.of(2026, 12, 1)
        assertFalse(DiaryGalleryHelper.hasEditorUnsavedChanges(d, d, "a", "a", "b", "b", "", "", listOf("p1"), listOf("p1")))
        assertTrue(DiaryGalleryHelper.hasEditorUnsavedChanges(d, d.minusDays(1), "a", "a", "b", "b", "", "", listOf("p1"), listOf("p1")))
        assertTrue(DiaryGalleryHelper.hasEditorUnsavedChanges(d, d, "a", "a2", "b", "b", "", "", listOf("p1"), listOf("p1")))
        assertTrue(DiaryGalleryHelper.hasEditorUnsavedChanges(d, d, "a", "a", "b", "b", "", "", listOf("p1"), listOf("p1", "p2")))
    }
}
