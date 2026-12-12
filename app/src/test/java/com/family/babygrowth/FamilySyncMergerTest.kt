package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodItem
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.deferLocalDiaryDeletes
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryVideo
import java.io.ByteArrayOutputStream
import kotlin.io.path.createTempDirectory
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.SyncTombstone
import com.family.babygrowth.data.sync.FamilySyncMerger
import com.family.babygrowth.data.sync.RemoteHeadMerge
import com.family.babygrowth.data.sync.mediaToHeal
import com.family.babygrowth.data.sync.transferMedia
import org.junit.Assert.assertThrows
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

    @Test
    fun mergeCheckupQuestions_handlesConcurrentAddToggleAndTerminalDeleteAndGrowthLink() {
        val baby = Child(id = 1, name = "团团", gender = "F", birthDay = 20400, syncId = "c1", updatedAt = 100L)
        val local = emptyPayload(
            children = listOf(baby),
        ).copy(
            medical = listOf(
                MedicalRecord(
                    id = 1, childId = 1, day = 20500, kind = MedicalRecord.CHECKUP, title = "6月儿保",
                    syncId = "m1", updatedAt = 300L, linkedGrowthSyncId = "g-link-1",
                ),
            ),
            checkupQuestions = listOf(
                com.family.babygrowth.data.db.CheckupQuestionEntity(
                    id = 1, childId = 1, syncId = "q1", text = "要补钙吗", checked = false, createdAt = 100L, updatedAt = 100L,
                ),
                com.family.babygrowth.data.db.CheckupQuestionEntity(
                    id = 2, childId = 1, syncId = "q2", text = "夜醒频繁", checked = false, createdAt = 200L, updatedAt = 200L,
                ),
            ),
            hasCheckupQuestionsSection = true,
        )
        val remote = emptyPayload(
            children = listOf(baby),
            tombstones = listOf(SyncTombstone(SyncTombstone.CHECKUP_QUESTION, "q2", 250L)),
        ).copy(
            checkupQuestions = listOf(
                com.family.babygrowth.data.db.CheckupQuestionEntity(
                    id = 10, childId = 1, syncId = "q1", text = "要补钙吗", checked = true, createdAt = 150L, updatedAt = 300L,
                ),
                com.family.babygrowth.data.db.CheckupQuestionEntity(
                    id = 11, childId = 1, syncId = "q3", text = "辅食什么时候加肉", checked = false, createdAt = 220L, updatedAt = 220L,
                ),
            ),
            hasCheckupQuestionsSection = true,
        )

        val res = FamilySyncMerger.merge(local, remote, nowMillis = 500L)
        val mergedQs = res.merged.checkupQuestions
        assertEquals(listOf("q1", "q3"), mergedQs.map { it.syncId })
        val q1 = mergedQs.first { it.syncId == "q1" }
        assertEquals(true, q1.checked)
        assertEquals(100L, q1.createdAt) // 保留较早 createdAt，排序稳定
        assertEquals("g-link-1", res.merged.medical.single().linkedGrowthSyncId)

        // 混版云同步：若旧版 v4.8 修改了同一条儿保（updatedAt 更高）且不含 linkedGrowthSyncId (null)，不得覆盖已知关联
        val remoteOlderClientEdit = remote.copy(
            medical = listOf(
                MedicalRecord(
                    id = 9, childId = 1, day = 20500, kind = MedicalRecord.CHECKUP, title = "6月儿保（旧端补充备注）",
                    syncId = "m1", updatedAt = 450L, linkedGrowthSyncId = null,
                ),
            ),
        )
        val mixedRes = FamilySyncMerger.merge(local, remoteOlderClientEdit, nowMillis = 500L)
        assertEquals("6月儿保（旧端补充备注）", mixedRes.merged.medical.single().title)
        assertEquals("g-link-1", mixedRes.merged.medical.single().linkedGrowthSyncId)
    }

    @Test
    fun mergeDiaryVideos_handlesConcurrentAddDeleteAndMixedV49PeerPreservation() {
        val baby = Child(id = 1, name = "团团", gender = "F", birthDay = 20400, syncId = "c1", updatedAt = 100L)
        val diary = DiaryEntry(id = 1, childId = 1, time = 1_750_000_000_000L, title = "翻身", content = "加油", syncId = "d1", updatedAt = 200L)
        val v1 = com.family.babygrowth.data.db.DiaryVideo(
            id = 1, childId = 1, diarySyncId = "d1",
            videoPath = "videos/v1.mp4", posterPath = "videos/v1_poster.jpg",
            durationMs = 8000L, sizeBytes = 4_000_000L, syncId = "v1", updatedAt = 210L,
        )
        val v2 = com.family.babygrowth.data.db.DiaryVideo(
            id = 2, childId = 1, diarySyncId = "d1",
            videoPath = "videos/v2.mp4", posterPath = "videos/v2_poster.jpg",
            durationMs = 6000L, sizeBytes = 3_000_000L, syncId = "v2", updatedAt = 220L,
        )
        val local = emptyPayload(children = listOf(baby), diary = listOf(diary)).copy(
            diaryVideos = listOf(v1, v2),
            hasDiaryVideosSection = true,
        )
        // 1) 混版 v4.9 设备修改了同一篇日记正文（updatedAt 更高），但不知晓 diaryVideos 字段 -> 必须完整保留 v1、v2！
        val remoteV49 = emptyPayload(
            children = listOf(baby),
            diary = listOf(diary.copy(content = "旧版手机补充了文字", updatedAt = 300L)),
        ).copy(
            diaryVideos = emptyList(),
            hasDiaryVideosSection = false,
        )
        val mixed = FamilySyncMerger.merge(local, remoteV49, nowMillis = 400L)
        assertEquals("旧版手机补充了文字", mixed.merged.diary.single().content)
        assertEquals(listOf("v1", "v2"), mixed.merged.diaryVideos.map { it.syncId })

        // 2) 另一台 v5.0 设备删除了 v2（写入 DIARY_VIDEO tombstone）并新增了 v3
        val v3 = com.family.babygrowth.data.db.DiaryVideo(
            id = 3, childId = 1, diarySyncId = "d1",
            videoPath = "videos/v3.mp4", posterPath = "videos/v3_poster.jpg",
            durationMs = 5000L, sizeBytes = 2_000_000L, syncId = "v3", updatedAt = 350L,
        )
        val remoteV50 = emptyPayload(
            children = listOf(baby),
            diary = listOf(diary),
            tombstones = listOf(SyncTombstone(SyncTombstone.DIARY_VIDEO, "v2", 340L)),
        ).copy(
            diaryVideos = listOf(v1, v3),
            hasDiaryVideosSection = true,
        )
        val synced = FamilySyncMerger.merge(local, remoteV50, nowMillis = 400L)
        assertEquals(listOf("v1", "v3"), synced.merged.diaryVideos.map { it.syncId })

        // 3) 若父日记 d1 被删除（DIARY tombstone），挂在 d1 下的所有视频也自动过滤清理
        val remoteDeletedDiary = emptyPayload(
            children = listOf(baby),
            tombstones = listOf(SyncTombstone(SyncTombstone.DIARY, "d1", 500L)),
        ).copy(hasDiaryVideosSection = true)
        val afterParentDelete = FamilySyncMerger.merge(local, remoteDeletedDiary, nowMillis = 600L)
        assertTrue(afterParentDelete.merged.diary.isEmpty())
        assertTrue(afterParentDelete.merged.diaryVideos.isEmpty())

        // 4) 若旧版 v4.9 在 t=500 删除了 d1，但离线 v5.0 在 t=550 编辑了 d1 并添加新视频 v4 -> 日记与新视频均应存活
        val revivedDiary = diary.copy(content = "离线编辑并加视频", updatedAt = 550L)
        val v4 = v1.copy(id = 4, syncId = "v4", videoPath = "videos/v4.mp4", posterPath = "videos/v4_poster.jpg", updatedAt = 560L)
        val localRevived = emptyPayload(children = listOf(baby), diary = listOf(revivedDiary)).copy(
            diaryVideos = listOf(v4),
            hasDiaryVideosSection = true,
        )
        val afterRevive = FamilySyncMerger.merge(localRevived, remoteDeletedDiary, nowMillis = 600L)
        assertEquals(1, afterRevive.merged.diary.size)
        assertEquals(listOf("v4"), afterRevive.merged.diaryVideos.map { it.syncId })
    }

    private fun capturePayload(time: Long? = null, source: Int = 0, id: Long = 1, updated: Long = 10) =
        emptyPayload(
            children = listOf(Child(id = 1, name = "test", gender = "F", birthDay = 1, syncId = "c")),
            diary = listOf(DiaryEntry(id = id, childId = 1, time = 10, title = "test", syncId = "d", updatedAt = updated)),
            photos = listOf(Photo(1, Photo.DIARY, id, "photos/p.jpg", capturedAt = time, captureSource = source)),
        ).copy(
            diaryVideos = listOf(DiaryVideo(1, 1, "d", "v", "videos/v.mp4", updatedAt = updated,
                capturedAt = time, captureSource = source)),
            hasDiaryVideosSection = true,
        )

    @Test fun roundTrip() {
        for (payload in listOf(capturePayload(), capturePayload(123, 2))) {
            val dir = createTempDirectory().toFile()
            try {
                val media = dir.resolve("sample").apply { writeBytes(byteArrayOf(1, 2)) }
                val out = ByteArrayOutputStream()
                BackupCodec.writeZip(payload, { media }, out)
                val restored = BackupCodec.extractZipToStaging(out.toByteArray().inputStream(), dir).payload
                assertEquals(payload, restored.copy(photoChecksums = emptyMap()))
                val cloud = BackupCodec.decodePayloadGzip(BackupCodec.encodePayloadGzip(payload).inputStream())
                assertEquals(payload.photos, cloud.photos)
                assertEquals(payload.diaryVideos, cloud.diaryVideos)
                assertEquals(2, cloud.version)
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test fun missingField() {
        val known = capturePayload(123, 2)
        val old = capturePayload(id = 7, updated = 20)
        for ((a, b) in listOf(known to old, old to known)) {
            val merged = FamilySyncMerger.merge(a, b).merged
            assertEquals(123L, merged.photos.single().capturedAt)
            assertEquals(123L, merged.diaryVideos.single().capturedAt)
            assertEquals(20L, merged.diary.single().updatedAt)
            assertEquals(merged.diary.single().id, merged.photos.single().ownerId)
        }
        val unknown = capturePayload()
        for (one in listOf(unknown.copy(photos = known.photos), unknown.copy(diaryVideos = known.diaryVideos))) {
            assertTrue(one.hasV51FamilyData())
            val result = FamilySyncMerger.merge(one, unknown)
            assertTrue(result.remoteNeedsUpdate)
            assertFalse(result.localNeedsUpdate)
            assertTrue(FamilySyncMerger.merge(unknown, one).localNeedsUpdate)
        }
        assertFalse(unknown.hasV51FamilyData())
    }

    @Test fun invalidCaptureCannotOverrideKnownTime() {
        val known = capturePayload(100, 1)
        for (bad in listOf(capturePayload(0, 2), capturePayload(Long.MAX_VALUE, 2), capturePayload(1, 3))) {
            val result = FamilySyncMerger.merge(bad, known).merged
            assertEquals(known.photos, result.photos)
            assertEquals(known.diaryVideos, result.diaryVideos)
        }
    }

    @Test fun deleted() {
        val newer = capturePayload(updated = 20).copy(
            photos = emptyList(), diaryVideos = emptyList(),
            tombstones = listOf(SyncTombstone(SyncTombstone.DIARY_VIDEO, "v", 20)),
        )
        val merged = FamilySyncMerger.merge(capturePayload(123, 2), newer).merged
        assertTrue(merged.photos.isEmpty())
        assertTrue(merged.diaryVideos.isEmpty())
    }

    @Test fun duplicatePhotoPathsKeepCaptureOnSelfMerge() {
        val base = capturePayload(123, 2)
        val payload = base.copy(photos = base.photos + base.photos.single().copy(id = 2, sort = 1, capturedAt = 200L))
        val result = FamilySyncMerger.merge(payload, payload)
        assertEquals(payload.photos, result.merged.photos)
        assertTrue(result.merged.pendingDiary.captures.isEmpty())
        val keepSecond = payload.copy(
            diary = listOf(payload.diary.single().copy(updatedAt = 20)),
            photos = listOf(payload.photos.last().copy(sort = 0)),
        )
        assertEquals(200L, FamilySyncMerger.merge(keepSecond, payload).merged.photos.single().capturedAt)
        assertEquals(200L, FamilySyncMerger.merge(payload, keepSecond).merged.photos.single().capturedAt)
        assertFalse(result.localNeedsUpdate)
        assertFalse(result.remoteNeedsUpdate)
    }

    @Test fun threeHeads() {
        fun merge(a: BackupPayload, b: BackupPayload) = FamilySyncMerger.merge(a, b, 1000).merged
        val a = capturePayload(100, 1)
        val b = capturePayload(300, 2)
        val c = capturePayload(200, 2)
        val result = merge(merge(a, b), c)
        assertEquals(result, merge(a, merge(b, c)))
        assertEquals(result, merge(c, merge(b, a)))
        assertEquals(result, merge(result, result))
        assertEquals(c.photos, result.photos)
        assertEquals(c.diaryVideos, result.diaryVideos)
    }

    @Test fun intermediateRemovalCannotDeleteMediaReferencedByTheLastHead() {
        val local = capturePayload(123, 2)
        val removed = capturePayload(updated = 20).copy(photos = emptyList())
        val restored = capturePayload(updated = 30).copy(
            omittedPhotos = listOf("photos/p.jpg", "photos/missing.jpg"),
        )
        val partial = FamilySyncMerger.merge(local, removed.deferLocalDiaryDeletes(local)).merged
        assertEquals(123L, partial.photos.single().capturedAt)
        assertEquals(123L, FamilySyncMerger.merge(partial, restored).merged.photos.single().capturedAt)
        val heads = RemoteHeadMerge()
        heads.add(removed)
        heads.add(restored)
        val final = FamilySyncMerger.merge(local, requireNotNull(heads.state)).merged
        assertEquals(123L, final.photos.single().capturedAt)

        val candidates = setOf("photos/p.jpg", "videos/v.mp4", "photos/obsolete.jpg")
        fun deletions(p: BackupPayload) = BackupCodec.unreferencedMedia(
            candidates, p.photos, p.children, p.diaryVideos, p.familyMembers,
        )
        assertTrue("photos/p.jpg" in deletions(removed))
        assertEquals(setOf("photos/obsolete.jpg"), deletions(final))
        assertEquals(setOf("photos/p.jpg"), mediaToHeal(heads.omittedMedia, candidates))
    }

    @Test fun olderParentTombstoneCannotDiscardVideoOfSurvivingLocalDiary() {
        val latest = capturePayload(updated = 30).copy(diaryVideos = emptyList())
        val heads = RemoteHeadMerge()
        heads.add(capturePayload(updated = 10))
        heads.add(latest.copy(diary = emptyList(), photos = emptyList(),
            tombstones = listOf(SyncTombstone(SyncTombstone.DIARY, "d", 20))))
        assertEquals("v", FamilySyncMerger.merge(latest, requireNotNull(heads.state)).merged.diaryVideos.single().syncId)
    }

    @Test fun threeHeadsKeepIndependentVideoAndCommentInEveryOrder() {
        val initial = capturePayload(123, 2, updated = 10)
        val a = initial.copy(
            diary = listOf(initial.diary.single().copy(time = 7, createdAt = 7, createdAtUpdatedAt = 8,
                authorLabelSnapshot = "QA", authorUpdatedAt = 9)),
            diaryComments = listOf(DiaryComment(1, 1, "d", "comment", body = "hello", updatedAt = 10)),
        )
        val b = emptyPayload(children = a.children, tombstones = listOf(SyncTombstone(SyncTombstone.DIARY, "d", 20)))
        val c = capturePayload(updated = 30).copy(diaryVideos = emptyList())
        val partial = RemoteHeadMerge()
        partial.add(b)
        val partialState = requireNotNull(partial.state)
        val safe = partialState.deferLocalDiaryDeletes(a)
        val preserved = FamilySyncMerger.merge(a, safe).merged
        assertEquals("v", preserved.diaryVideos.single().syncId)
        val published = partial.forPublication(preserved, incomplete = true)
        assertTrue(published.diary.isEmpty())
        assertTrue(published.tombstones.containsAll(b.tombstones))
        assertEquals("comment", FamilySyncMerger.merge(preserved, c).merged.diaryComments.single().syncId)
        assertEquals(partialState, partialState.deferLocalDiaryDeletes(emptyPayload()))
        val hidden = FamilySyncMerger.merge(a, b).merged
        assertTrue(hidden.diaryVideos.isEmpty())
        assertTrue(hidden.diaryComments.isEmpty())
        val wire = BackupCodec.decodePayloadGzip(BackupCodec.encodePayloadGzip(hidden).inputStream())
        assertTrue(wire.pendingDiary.videos.isEmpty())
        assertTrue(wire.pendingDiary.comments.isEmpty())
        val explicitDeletes = b.copy(tombstones = b.tombstones + listOf(
            SyncTombstone(SyncTombstone.DIARY_VIDEO, "v", 20),
            SyncTombstone(SyncTombstone.DIARY_COMMENT, "comment", 20),
        ))
        val retained = FamilySyncMerger.merge(a, explicitDeletes.deferLocalDiaryDeletes(a)).merged
        assertEquals("v", retained.diaryVideos.single().syncId)
        assertEquals("comment", retained.diaryComments.single().syncId)
        for (order in listOf("abc", "acb", "bac", "bca", "cab", "cba")) {
            fun merged(deletion: BackupPayload): BackupPayload {
                val heads = RemoteHeadMerge()
                order.forEach { heads.add(when (it) { 'a' -> a; 'b' -> deletion; else -> c }) }
                return FamilySyncMerger.merge(emptyPayload(), requireNotNull(heads.state)).merged
            }
            val result = merged(b)
            assertEquals(order, 7L, result.diary.single().effectiveCreatedAt())
            assertEquals(order, "QA", result.diary.single().authorLabelSnapshot)
            assertEquals(order, 123L, result.diaryVideos.single().capturedAt)
            assertEquals(order, "comment", result.diaryComments.single().syncId)
            assertEquals(order, 123L, result.photos.single().capturedAt)
            val deleted = merged(explicitDeletes)
            assertTrue(order, deleted.diaryVideos.isEmpty())
            assertTrue(order, deleted.diaryComments.isEmpty())
        }
    }

    @Test fun applyChildAndCareDeletesOnlyAfterLatestLocalVersionParticipates() {
        val a = capturePayload()
        val child = a.children.single().copy(updatedAt = 10)
        val food = CareLog(id = 1, childId = 1, kind = CareKind.SOLID, start = 1, syncId = "meal", updatedAt = 10,
            solidDetails = SolidDetails(listOf(SolidFoodItem("QA", true)), SolidReaction.RASH, revisedAt = 15))
        val old = a.copy(children = listOf(child), careLogs = listOf(food))
        val deleted = emptyPayload(tombstones = listOf(
            SyncTombstone(SyncTombstone.CHILD, "c", 20), SyncTombstone(SyncTombstone.CARE, "meal", 20)))
        val latest = emptyPayload(children = listOf(child.copy(updatedAt = 30)),
            careLogs = listOf(food.copy(updatedAt = 30, solidDetails = food.solidDetails?.copy(revisedAt = 5))))
        val partial = FamilySyncMerger.merge(old, deleted.deferLocalDiaryDeletes(old)).merged
        assertEquals("d", partial.diary.single().syncId)
        assertEquals(15L, partial.careLogs.single().solidDetails?.revisedAt)
        for (order in listOf(listOf(old, deleted), listOf(deleted, old))) {
            val heads = RemoteHeadMerge()
            order.forEach(heads::add)
            val remote = requireNotNull(heads.state)
            val result = FamilySyncMerger.merge(latest, remote).merged
            assertEquals("d", result.diary.single().syncId)
            assertEquals(15L, result.careLogs.single().solidDetails?.revisedAt)
            assertTrue(FamilySyncMerger.merge(emptyPayload(), remote).merged.children.isEmpty())
        }
    }

    @Test fun newerLocalActivityAndAvatarSurviveStaleRemoteSnapshots() {
        val a = capturePayload()
        val child = a.children.single().copy(updatedAt = 10, avatarPath = "photos/old.jpg")
        val old = a.copy(children = listOf(child))
        val newer = emptyPayload(children = listOf(child.copy(updatedAt = 20, avatarPath = "photos/new.jpg", avatarUpdatedAt = 20)))
        val absent = emptyPayload(children = listOf(child.copy(updatedAt = 30, avatarPath = null)))
        val heads = RemoteHeadMerge()
        heads.add(old)
        heads.add(absent)
        val merged = FamilySyncMerger.merge(newer, requireNotNull(heads.state)).merged
        assertEquals("photos/new.jpg", merged.children.single().avatarPath)
        val firstRound = FamilySyncMerger.merge(old, absent).merged
        val restored = BackupCodec.decodePayloadGzip(BackupCodec.encodePayloadGzip(firstRound).inputStream())
        val legacy = emptyPayload(children = listOf(restored.children.single().copy(avatarUpdatedAt = null, avatarTimeEstimated = false)))
        val prior = emptyPayload(children = listOf(newer.children.single().copy(avatarUpdatedAt = null)))
        assertEquals("photos/new.jpg", FamilySyncMerger.merge(restored, prior).merged.children.single().avatarPath)
        assertEquals("C:c|test|F|1|photos/old.jpg|30\n", FamilySyncMerger.semanticSignature(legacy))
        assertTrue(newer.hasV51FamilyData())
        assertEquals("photos/new.jpg", FamilySyncMerger.merge(legacy, newer).merged.children.single().avatarPath)
        assertEquals("photos/new.jpg", FamilySyncMerger.merge(newer, legacy).merged.children.single().avatarPath)
        assertEquals(10L, restored.children.single().avatarUpdatedAt)
        assertEquals("photos/new.jpg", FamilySyncMerger.merge(restored, newer).merged.children.single().avatarPath)
        val deleted = emptyPayload(tombstones = listOf(SyncTombstone(SyncTombstone.CHILD, "c", 20)))
        val after = old.copy(diary = listOf(old.diary.single().copy(updatedAt = 30)))
        assertEquals("d", FamilySyncMerger.merge(after, deleted).merged.diary.single().syncId)
        assertTrue(FamilySyncMerger.merge(old, deleted).merged.children.isEmpty())
    }

    @Test fun interruptedTransferFlushesOnlyConfirmedFiles() {
        val batches = mutableListOf<List<String>>()
        assertThrows(IllegalStateException::class.java) {
            transferMedia((0..70).map(Int::toString), { batches.add(it.toList()) }) { path ->
                if (path == "68") error("interrupted")
                path != "4"
            }
        }
        assertEquals(listOf(64, 3), batches.map { it.size })
        assertEquals((0..67).filterNot { it == 4 }.map(Int::toString), batches.flatten())
    }

    @Test fun deletedInMiddleHeadKeepsOnlyCaptureForSurvivingMedia() {
        fun merge(a: BackupPayload, b: BackupPayload) = FamilySyncMerger.merge(a, b, 1000).merged
        val a = capturePayload(123, 2, updated = 10)
        val b = capturePayload(updated = 20).copy(photos = emptyList())
        val c = capturePayload(updated = 30)
        val ab = merge(a, b)
        assertTrue(ab.photos.isEmpty())
        val abc = merge(ab, c)
        assertEquals(123L, abc.photos.single().capturedAt)
        // 自增主键随本地分配，三方对比与实际同步相同的业务签名。
        val signature = FamilySyncMerger.semanticSignature(abc)
        assertEquals(signature, FamilySyncMerger.semanticSignature(merge(a, merge(b, c))))
        assertEquals(signature, FamilySyncMerger.semanticSignature(merge(c, ab)))
        val decoded = BackupCodec.decodePayloadGzip(BackupCodec.encodePayloadGzip(ab).inputStream())
        assertNull(merge(decoded, c).photos.single().capturedAt)
        val removedParent = b.copy(diary = emptyList(), diaryVideos = emptyList(),
            tombstones = listOf(SyncTombstone(SyncTombstone.DIARY, "d", 20)))
        val hidden = merge(a, removedParent)
        assertTrue(hidden.diaryVideos.isEmpty())
        val recovered = merge(hidden, c)
        assertEquals(123L, recovered.diaryVideos.single().capturedAt)
        assertEquals(123L, recovered.photos.single().capturedAt)
        val tomb = SyncTombstone(SyncTombstone.DIARY_VIDEO, "v", 20)
        assertTrue(merge(hidden.copy(tombstones = listOf(tomb)), c).diaryVideos.isEmpty())
    }
}
