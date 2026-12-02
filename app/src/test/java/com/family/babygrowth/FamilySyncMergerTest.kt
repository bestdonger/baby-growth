package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.SyncTombstone
import com.family.babygrowth.data.sync.FamilySyncMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilySyncMergerTest {

    private fun emptyPayload(
        children: List<Child> = emptyList(),
        careLogs: List<CareLog> = emptyList(),
        diary: List<DiaryEntry> = emptyList(),
        photos: List<Photo> = emptyList(),
        tombstones: List<SyncTombstone> = emptyList(),
    ) = BackupPayload(
        version = BackupPayload.CURRENT_VERSION,
        exportedAt = 1000L,
        children = children,
        growth = emptyList(),
        vaccinations = emptyList(),
        vaccineOptions = emptyList(),
        diary = diary,
        careLogs = careLogs,
        medical = emptyList(),
        photos = photos,
        tombstones = tombstones,
    )

    @Test
    fun momAndDadConcurrentLogsBothSurviveForSyncedChild() {
        // 妈妈和爸爸同步同一宝宝档案（相同 syncId），分别录了喂奶、尿布与日记照片
        val mom = emptyPayload(
            children = listOf(Child(id = 1, name = "翘翘", gender = "F", birthDay = 20659, syncId = "child-qiaoqiao", updatedAt = 1000L)),
            careLogs = listOf(
                CareLog(id = 1, childId = 1, kind = CareKind.FORMULA, start = 10_000L, end = 10_000L, amountMl = 120, syncId = "feed-1", updatedAt = 10_000L),
            ),
        )
        val dad = emptyPayload(
            children = listOf(Child(id = 1, name = "翘翘", gender = "F", birthDay = 20659, syncId = "child-qiaoqiao", updatedAt = 1200L)),
            careLogs = listOf(
                CareLog(id = 1, childId = 1, kind = CareKind.DIAPER, start = 20_000L, end = 20_000L, diaper = "WET", syncId = "diaper-1", updatedAt = 20_000L),
            ),
            diary = listOf(
                DiaryEntry(id = 1, childId = 1, time = 25_000L, title = "笑出声啦", syncId = "diary-1", updatedAt = 25_000L),
            ),
            photos = listOf(
                Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/dad1.jpg", sort = 0),
            ),
        )

        val res = FamilySyncMerger.merge(mom, dad)
        assertTrue(res.localNeedsUpdate)
        assertTrue(res.remoteNeedsUpdate)
        assertEquals(1, res.merged.children.size)
        // 妈妈的喂奶 + 爸爸的尿布全部保留
        assertEquals(2, res.merged.careLogs.size)
        assertEquals(setOf("feed-1", "diaper-1"), res.merged.careLogs.map { it.syncId }.toSet())
        // 爸爸的日记和照片也合并进来并正确重绑 ownerId
        assertEquals(1, res.merged.diary.size)
        assertEquals(1, res.merged.photos.size)
        assertEquals(res.merged.diary.first().id, res.merged.photos.first().ownerId)
    }

    @Test
    fun editConflictUsesLatestTimestampAndDeletionTombstonePropagates() {
        val baby = Child(id = 1, name = "翘翘", gender = "F", birthDay = 20659, syncId = "c1", updatedAt = 1000L)
        // 妈妈先记 120ml（t=1000）和一条误录尿布（t=1500）；爸爸把奶粉改成了 90ml（t=2000）并删除了误录尿布（t=3000）
        val mom = emptyPayload(
            children = listOf(baby),
            careLogs = listOf(
                CareLog(id = 1, childId = 1, kind = CareKind.FORMULA, start = 1000L, end = 1000L, amountMl = 120, syncId = "f1", updatedAt = 1000L),
                CareLog(id = 2, childId = 1, kind = CareKind.DIAPER, start = 1500L, end = 1500L, diaper = "WET", syncId = "d-del", updatedAt = 1500L),
            ),
        )
        val dad = emptyPayload(
            children = listOf(baby),
            careLogs = listOf(
                CareLog(id = 1, childId = 1, kind = CareKind.FORMULA, start = 1000L, end = 1000L, amountMl = 90, syncId = "f1", updatedAt = 2000L),
            ),
            tombstones = listOf(
                SyncTombstone(SyncTombstone.CARE, "d-del", deletedAt = 3000L),
            ),
        )

        val res = FamilySyncMerger.merge(mom, dad)
        assertEquals(1, res.merged.careLogs.size)
        assertEquals(90, res.merged.careLogs.first().amountMl)
        assertTrue(res.localNeedsUpdate)
        assertFalse(res.remoteNeedsUpdate)
    }
}
