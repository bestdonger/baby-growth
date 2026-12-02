package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodItem
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.SyncTombstone
import com.family.babygrowth.data.sync.FamilySyncMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun v2DeviceNewerNoteEditDoesNotWipeV3SolidDetails() {
        val baby = Child(id = 1, name = "翘翘", gender = "F", birthDay = 20659, syncId = "c1", updatedAt = 1000L)
        val v3Solid = SolidDetails(
            items = listOf(SolidFoodItem("蛋黄", true)),
            reaction = SolidReaction.RASH,
            revisedAt = 2000L,
        )
        // 妈妈设备（v3.6）录入了结构化辅食（updatedAt=2000）
        val momV3 = emptyPayload(
            children = listOf(baby),
            careLogs = listOf(
                CareLog(
                    id = 1,
                    childId = 1,
                    kind = CareKind.SOLID,
                    start = 1500L,
                    end = 1500L,
                    note = "吃了半勺",
                    solidDetails = v3Solid,
                    syncId = "solid-1",
                    updatedAt = 2000L,
                ),
            ),
        )
        // 爸爸旧版设备（v3.5，不认识 solidDetails -> null）仅改了备注（updatedAt=3000 更大）
        val dadV2 = emptyPayload(
            children = listOf(baby),
            careLogs = listOf(
                CareLog(
                    id = 5,
                    childId = 1,
                    kind = CareKind.SOLID,
                    start = 1500L,
                    end = 1500L,
                    note = "吃了半勺，下午观察",
                    solidDetails = null,
                    syncId = "solid-1",
                    updatedAt = 3000L,
                ),
            ),
        )

        val res = FamilySyncMerger.merge(momV3, dadV2)
        val merged = res.merged.careLogs.single()
        // 备注采用爸爸更新后的文本，同时妈妈的 v3 结构化食材与红疹反应完整保留！
        assertEquals("吃了半勺，下午观察", merged.note)
        assertNotNull(merged.solidDetails)
        assertEquals(listOf(SolidFoodItem("蛋黄", true)), merged.solidDetails?.items)
        assertEquals(SolidReaction.RASH, merged.solidDetails?.reaction)
        assertTrue(res.localNeedsUpdate)
        assertTrue(res.remoteNeedsUpdate)
    }

    @Test
    fun solidReactionOnlyEditAndExplicitClearPropagateDeterministically() {
        val baby = Child(id = 1, name = "翘翘", gender = "F", birthDay = 20659, syncId = "c1", updatedAt = 1000L)
        val before = CareLog(
            id = 1,
            childId = 1,
            kind = CareKind.SOLID,
            start = 1500L,
            end = 1500L,
            note = "蛋黄泥",
            solidDetails = SolidDetails(items = listOf(SolidFoodItem("蛋黄", true)), reaction = null, revisedAt = 1000L),
            syncId = "solid-2",
            updatedAt = 1000L,
        )
        // 仅补充了观察反应（未改 note），必须触发同步
        val afterReaction = before.copy(
            solidDetails = SolidDetails(items = listOf(SolidFoodItem("蛋黄", true)), reaction = SolidReaction.NONE, revisedAt = 2000L),
            updatedAt = 2000L,
        )
        val res1 = FamilySyncMerger.merge(
            emptyPayload(children = listOf(baby), careLogs = listOf(before)),
            emptyPayload(children = listOf(baby), careLogs = listOf(afterReaction)),
        )
        assertTrue(res1.localNeedsUpdate)
        assertFalse(res1.remoteNeedsUpdate)
        assertEquals(SolidReaction.NONE, res1.merged.careLogs.single().solidDetails?.reaction)

        // 新版显式清空结构化食材（空 SolidDetails + 更高 revisedAt）必须胜出且不复活旧食材
        val cleared = afterReaction.copy(
            solidDetails = SolidDetails(items = emptyList(), reaction = null, revisedAt = 3000L),
            updatedAt = 3000L,
        )
        val res2 = FamilySyncMerger.merge(
            emptyPayload(children = listOf(baby), careLogs = listOf(afterReaction)),
            emptyPayload(children = listOf(baby), careLogs = listOf(cleared)),
        )
        assertTrue(res2.localNeedsUpdate)
        assertTrue(res2.merged.careLogs.single().solidDetails?.items.orEmpty().isEmpty())
        assertNull(res2.merged.careLogs.single().solidDetails?.reaction)
        assertEquals(3000L, res2.merged.careLogs.single().solidDetails?.revisedAt)

        // 同 revisedAt 冲突时，两个方向合并结果完全确定且一致（交换顺序对称）
        val sideA = before.copy(
            solidDetails = SolidDetails(items = listOf(SolidFoodItem("苹果", false)), reaction = SolidReaction.NONE, revisedAt = 5000L),
            updatedAt = 5000L,
        )
        val sideB = before.copy(
            solidDetails = SolidDetails(items = listOf(SolidFoodItem("香蕉", false)), reaction = SolidReaction.RASH, revisedAt = 5000L),
            updatedAt = 5000L,
        )
        val ab = FamilySyncMerger.merge(
            emptyPayload(children = listOf(baby), careLogs = listOf(sideA)),
            emptyPayload(children = listOf(baby), careLogs = listOf(sideB)),
        )
        val ba = FamilySyncMerger.merge(
            emptyPayload(children = listOf(baby), careLogs = listOf(sideB)),
            emptyPayload(children = listOf(baby), careLogs = listOf(sideA)),
        )
        assertEquals(ab.merged.careLogs.single().solidDetails, ba.merged.careLogs.single().solidDetails)
    }

    @Test
    fun threeWayMergeOfBaseNoteAndIndependentSolidRevisionIsOrderInvariant() {
        val baby = Child(id = 1, name = "翘翘", gender = "F", birthDay = 20659, syncId = "c1", updatedAt = 1000L)
        val snapA = emptyPayload(
            children = listOf(baby),
            careLogs = listOf(
                CareLog(id = 1, childId = 1, kind = CareKind.SOLID, start = 1000L, end = 1000L, note = "A", solidDetails = null, syncId = "s3", updatedAt = 100L),
            ),
        )
        val snapB = emptyPayload(
            children = listOf(baby),
            careLogs = listOf(
                CareLog(
                    id = 2, childId = 1, kind = CareKind.SOLID, start = 1000L, end = 1000L, note = "B",
                    solidDetails = SolidDetails(listOf(SolidFoodItem("蛋黄", true)), SolidReaction.RASH, revisedAt = 300L),
                    syncId = "s3", updatedAt = 200L,
                ),
            ),
        )
        val snapC = emptyPayload(
            children = listOf(baby),
            careLogs = listOf(
                CareLog(id = 3, childId = 1, kind = CareKind.SOLID, start = 1000L, end = 1000L, note = "C", solidDetails = null, syncId = "s3", updatedAt = 250L),
            ),
        )

        val abThenC = FamilySyncMerger.merge(FamilySyncMerger.merge(snapA, snapB).merged, snapC).merged.careLogs.single()
        val acThenB = FamilySyncMerger.merge(FamilySyncMerger.merge(snapA, snapC).merged, snapB).merged.careLogs.single()
        val bcThenA = FamilySyncMerger.merge(FamilySyncMerger.merge(snapB, snapC).merged, snapA).merged.careLogs.single()

        // 无论任意合并顺序，updatedAt=250 的备注 "C" 必须胜出（不被 B 的 solidDetails.revisedAt=300 污染），且 B 的红疹观察完整保留
        for (res in listOf(abThenC, acThenB, bcThenA)) {
            assertEquals("C", res.note)
            assertEquals(250L, res.updatedAt)
            assertEquals(SolidReaction.RASH, res.solidDetails?.reaction)
            assertEquals(300L, res.solidDetails?.revisedAt)
        }
    }
}
