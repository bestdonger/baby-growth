package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.MediaUsageStatus
import com.family.babygrowth.data.UsedMediaMatcher
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.ReadableArchiveExporter
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.ui.diary.DIARY_MEDIA_MAX_PICK_COUNT
import com.family.babygrowth.ui.diary.DiaryGalleryHelper
import com.family.babygrowth.ui.diary.SlideSelectHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream

class DiaryTimeAndPhotoDedupeTest {

    @Test
    fun formattersAndGalleryCaption_showFullSecondsConsistentWithTimezone() {
        val shanghai = ZoneId.of("Asia/Shanghai")
        val utc = ZoneId.of("UTC")
        // 2026-12-07 00:05:09 +08:00 == 2026-12-06 16:05:09 UTC
        val instant = LocalDateTime.of(2026, 12, 7, 0, 5, 9).atZone(shanghai).toInstant()
        val epochMs = instant.toEpochMilli()

        assertEquals("00:05:09", Formatters.timeWithSeconds(epochMs, shanghai))
        assertEquals("2026-12-07 00:05:09", Formatters.dateTimeWithSeconds(epochMs, shanghai))
        assertEquals("16:05:09", Formatters.timeWithSeconds(epochMs, utc))
        assertEquals("2026-12-06 16:05:09", Formatters.dateTimeWithSeconds(epochMs, utc))

        val birthDay = LocalDate.of(2026, 12, 6).toEpochDay()
        val entry = DiaryEntry(id = 1L, childId = 1L, time = epochMs, title = "深夜记录")
        val photo = Photo(id = 1L, ownerType = Photo.DIARY, ownerId = 1L, path = "photos/a.webp", sort = 0)

        val shGallery = DiaryGalleryHelper.buildEntryGallery(entry, listOf(photo), birthDay, shanghai)
        val utcGallery = DiaryGalleryHelper.buildEntryGallery(entry, listOf(photo), birthDay, utc)
        assertEquals("2026-12-07 00:05:09 · 出生第1天 · 深夜记录", shGallery.first().caption)
        assertEquals("2026-12-06 16:05:09 · 今天出生 · 深夜记录", utcGallery.first().caption)
    }

    @Test
    fun resolveDiaryTimeMillis_preservesOriginalClockWhenEditingDate() {
        val zone = ZoneId.of("Asia/Shanghai")
        val originalMs = LocalDateTime.of(2026, 12, 7, 16, 25, 11, 345_000_000).atZone(zone).toInstant().toEpochMilli()
        val saveNow = LocalDateTime.of(2026, 12, 7, 21, 3, 4).atZone(zone).toInstant()

        // 1. 编辑未改日期：严格保留原始 epoch
        assertEquals(
            originalMs,
            Formatters.resolveDiaryTimeMillis(originalMs, LocalDate.of(2026, 12, 7), saveNow, zone),
        )

        // 2. 编辑改到前一天：保留原 16:25:11 钟点而非覆盖成 21:03:04
        val movedMs = Formatters.resolveDiaryTimeMillis(originalMs, LocalDate.of(2026, 12, 6), saveNow, zone)
        assertEquals("2026-12-06 16:25:11", Formatters.dateTimeWithSeconds(movedMs, zone))

        // 3. 新建今日日记：采用当前精确时刻
        val newTodayMs = Formatters.resolveDiaryTimeMillis(null, LocalDate.of(2026, 12, 7), saveNow, zone)
        assertEquals(saveNow.toEpochMilli(), newTodayMs)

        // 4. 新建补记历史日期：采用选中日期 + 当前钟点
        val newPastMs = Formatters.resolveDiaryTimeMillis(null, LocalDate.of(2026, 12, 5), saveNow, zone)
        assertEquals("2026-12-05 21:03:04", Formatters.dateTimeWithSeconds(newPastMs, zone))

        // 5. 夏令时春季跳时边界（纽约 2026-03-08 02:30 跳至 03:30）安全不崩溃
        val ny = ZoneId.of("America/New_York")
        val beforeDst = LocalDateTime.of(2026, 3, 7, 2, 30, 15).atZone(ny).toInstant().toEpochMilli()
        val dstMoved = Formatters.resolveDiaryTimeMillis(beforeDst, LocalDate.of(2026, 3, 8), Instant.now(), ny)
        assertEquals(LocalDate.of(2026, 3, 8), Instant.ofEpochMilli(dstMoved).atZone(ny).toLocalDate())

        // 6. 跨午夜夏令时缺口（America/Nuuk 2024-03-30 23:00 跳至 03-31 00:00）：严格保留所选日 2024-03-30
        val nuuk = ZoneId.of("America/Nuuk")
        val lateNight = LocalDateTime.of(2024, 3, 29, 23, 30, 0).atZone(nuuk).toInstant().toEpochMilli()
        val nuukMoved = Formatters.resolveDiaryTimeMillis(lateNight, LocalDate.of(2024, 3, 30), Instant.now(), nuuk)
        assertEquals(LocalDate.of(2024, 3, 30), Instant.ofEpochMilli(nuukMoved).atZone(nuuk).toLocalDate())
    }

    @Test
    fun readableArchiveExporter_includesSecondsForDiaryAndCommentsOnly() {
        val zone = ZoneId.of("Asia/Shanghai")
        val diaryTime = LocalDateTime.of(2026, 12, 7, 16, 25, 11).atZone(zone).toInstant().toEpochMilli()
        val commentTime = LocalDateTime.of(2026, 12, 7, 16, 28, 42).atZone(zone).toInstant().toEpochMilli()
        val child = Child(id = 1L, name = "翘翘", gender = "F", birthDay = LocalDate.of(2026, 7, 25).toEpochDay())
        val careTime = LocalDateTime.of(2026, 12, 7, 16, 20, 55).atZone(zone).toInstant().toEpochMilli()
        val payload = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = commentTime,
            children = listOf(child),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = listOf(DiaryEntry(id = 10L, childId = 1L, time = diaryTime, content = "笑出声", syncId = "d-10")),
            careLogs = listOf(CareLog(id = 1L, childId = 1L, kind = CareKind.FORMULA, start = careTime, end = careTime, amountMl = 120)),
            medical = emptyList(),
            photos = emptyList(),
            diaryComments = listOf(
                DiaryComment(
                    id = 1L,
                    childId = 1L,
                    diarySyncId = "d-10",
                    syncId = "c-1",
                    authorLabelSnapshot = "妈妈",
                    body = "真可爱",
                    createdAt = commentTime,
                    updatedAt = commentTime,
                )
            ),
        )
        val out = ByteArrayOutputStream()
        ReadableArchiveExporter.exportToStream(
            payload = payload,
            vaccineCatalog = null,
            photoReader = { null },
            output = out,
            zoneId = zone,
        )

        val files = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name.endsWith(".csv")) {
                    files[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                }
                entry = zis.nextEntry
            }
        }
        val diaryCsv = files.getValue("csv/diary_entries.csv")
        val commentsCsv = files.getValue("csv/diary_comments.csv")
        val careCsv = files.getValue("csv/care_logs.csv")
        assertTrue(diaryCsv.contains("2026-12-07 16:25:11"))
        assertTrue(commentsCsv.contains("2026-12-07 16:28:42"))
        // 照护 CSV 保持 yyyy-MM-dd HH:mm，不加秒
        assertTrue(careCsv.contains("2026-12-07 16:20"))
        assertFalse(careCsv.contains("2026-12-07 16:20:55"))
    }

    @Test
    fun mediaSourceMetaAndMatcher_requireVerifiedRowOrContentHashAndNeverBlockDistinctMedia() {
        val versionsV1 = mapOf("external_primary" to "v1", "sdcard_1" to "sd_v1")
        val versionsSdChanged = mapOf("external_primary" to "v1", "sdcard_1" to "sd_v2")
        val shaA = "a".repeat(64)
        val shaB = "b".repeat(64)
        val imgA = MediaSourceMeta(
            volumeName = "external_primary",
            mediaKind = MediaSourceMeta.KIND_IMAGE,
            mediaRowId = 1001L,
            mediaStoreVersion = "v1",
            displayName = "IMG_001.JPG",
            sizeBytes = 204800L,
            dateTakenMs = 1_765_000_000_000L,
            contentSha256 = shaA,
        )
        val sdCardImg = MediaSourceMeta(
            volumeName = "sdcard_1",
            mediaKind = MediaSourceMeta.KIND_IMAGE,
            mediaRowId = 55L,
            mediaStoreVersion = "sd_v1",
            displayName = "SD_001.JPG",
            sizeBytes = 300_000L,
            dateTakenMs = 1_765_000_001_000L,
        )
        val docOnlyWithoutHash = MediaSourceMeta(
            volumeName = "",
            mediaKind = MediaSourceMeta.KIND_IMAGE,
            mediaRowId = null,
            displayName = "IMG_001.JPG",
            sizeBytes = 204800L,
            dateTakenMs = 0L,
            contentSha256 = "",
        )
        val docWithHash = docOnlyWithoutHash.copy(contentSha256 = shaA)

        // 1. 按卷校验 MediaStore 版本 + 字节数防复用保护：仅变更的 sdcard_1 行键失效，external_primary 仍有效
        assertEquals("external_primary|IMG|1001|204800", imgA.reliableRowKey(versionsV1))
        assertEquals("sdcard_1|IMG|55|300000", sdCardImg.reliableRowKey(versionsV1))
        assertEquals("external_primary|IMG|1001|204800", imgA.reliableRowKey(versionsSdChanged))
        assertNull(sdCardImg.reliableRowKey(versionsSdChanged))
        // 即使旧版 Android 同卷同 rowId 被新照片复用，不同字节数也会生成不同行键，绝不误锁新照片
        val reusedRowDifferentFile = imgA.copy(sizeBytes = 999_999L, dateTakenMs = 1_765_999_000_000L, contentSha256 = shaB)
        assertFalse(imgA.reliableRowKey(versionsV1) == reusedRowDifferentFile.reliableRowKey(versionsV1))
        // 空版本映射时行键不可验证，自动失效防误锁；但已验证内容哈希依然可靠
        assertNull(imgA.reliableRowKey(emptyMap()))
        assertEquals("IMG|$shaA", imgA.verifiedContentKey())
        assertFalse(docOnlyWithoutHash.hasReliableIdentity(versionsV1))
        assertTrue(docWithHash.hasReliableIdentity(versionsV1))

        // 2. 草稿优先于历史已发过
        val matcher = UsedMediaMatcher.build(
            draftMetas = listOf(imgA),
            savedMetas = listOf(imgA),
            volumeVersions = versionsV1,
        )
        assertEquals(MediaUsageStatus.IN_CURRENT_DRAFT, matcher.match(imgA))

        // 3. 系统相册 / ACTION_OPEN_DOCUMENT（无 MediaStore 行、甚至无拍摄时间）：凭内容 SHA-256 精确去重
        val savedOnlyMatcher = UsedMediaMatcher.build(
            draftMetas = emptyList(),
            savedMetas = listOf(imgA),
            volumeVersions = versionsV1,
        )
        val pickerSameContent = MediaSourceMeta(
            volumeName = "",
            mediaKind = MediaSourceMeta.KIND_IMAGE,
            mediaRowId = null,
            displayName = "1000012345.jpg",
            sizeBytes = 204800L,
            dateTakenMs = 0L,
            contentSha256 = shaA,
        )
        assertEquals(MediaUsageStatus.IN_SAVED_DIARY, savedOnlyMatcher.match(pickerSameContent))
        assertNull(savedOnlyMatcher.match(docOnlyWithoutHash))

        // 4. 关键回归：系统选择器导入的视频 A 与另一段大小+时长完全相同但内容不同的视频 B，绝不互相误拦！
        val pickerVideoA = MediaSourceMeta(
            volumeName = "",
            mediaKind = MediaSourceMeta.KIND_VIDEO,
            mediaRowId = null,
            displayName = "100001.mp4",
            sizeBytes = 5_000_000L,
            durationMs = 12_000L,
            contentSha256 = shaA,
        )
        val galleryVideoBSameSizeAndDuration = MediaSourceMeta(
            volumeName = "external_primary",
            mediaKind = MediaSourceMeta.KIND_VIDEO,
            mediaRowId = 202L,
            mediaStoreVersion = "v1",
            displayName = "CLIP_B.MP4",
            sizeBytes = 5_000_000L,
            durationMs = 12_000L,
            contentSha256 = "", // 图库网格滚动态仅持有行键
        )
        val pickerVideoBSameSizeAndDuration = pickerVideoA.copy(
            displayName = "100002.mp4",
            contentSha256 = shaB,
        )
        val vidMatcher = UsedMediaMatcher.build(
            draftMetas = emptyList(),
            savedMetas = listOf(pickerVideoA),
            volumeVersions = versionsV1,
        )
        assertEquals(MediaUsageStatus.IN_SAVED_DIARY, vidMatcher.match(pickerVideoA))
        assertNull(vidMatcher.match(galleryVideoBSameSizeAndDuration))
        assertNull(vidMatcher.match(pickerVideoBSameSizeAndDuration))

        // 5. 移除/删除后不再在集合中，立即解锁
        val unlockedMatcher = UsedMediaMatcher.build(emptyList(), emptyList(), versionsV1)
        assertNull(unlockedMatcher.match(imgA))
    }

    @Test
    fun slideSelectHelper_skipsDisabledItemsInTapForwardRetractAndDeselect() {
        val allIds = listOf(1L, 2L, 3L, 4L) // A=1, 禁用 B=2, C=3, D=4
        val disabled = setOf(2L)

        // 1. 单点禁用格被拒绝
        assertEquals(emptyList<Long>(), SlideSelectHelper.toggleSingle(emptyList(), 2L, maxSelection = 9, disabledIds = disabled))
        assertEquals(listOf(1L), SlideSelectHelper.toggleSingle(emptyList(), 1L, maxSelection = 9, disabledIds = disabled))

        // 2. 起手在禁用格上不选中任何项
        assertEquals(
            listOf(3L),
            SlideSelectHelper.applyDragRange(
                baseSelection = listOf(3L),
                allIds = allIds,
                anchorIndex = 1, // B (disabled)
                currentIndex = 3,
                selectMode = true,
                maxSelection = 9,
                disabledIds = disabled,
            ),
        )

        // 3. 正向从 A 划到 D，上限 2：跳过 B，不占名额，选中 [A, C]
        val forward = SlideSelectHelper.applyDragRange(
            baseSelection = emptyList(),
            allIds = allIds,
            anchorIndex = 0,
            currentIndex = 3,
            selectMode = true,
            maxSelection = 2,
            disabledIds = disabled,
        )
        assertEquals(listOf(1L, 3L), forward)

        // 4. 回滑停在禁用格 B：仅剩 [A]
        val retracted = SlideSelectHelper.applyDragRange(
            baseSelection = emptyList(),
            allIds = allIds,
            anchorIndex = 0,
            currentIndex = 1,
            selectMode = true,
            maxSelection = 2,
            disabledIds = disabled,
        )
        assertEquals(listOf(1L), retracted)

        // 5. 取消模式：原已选 [A, C, D]，从 A 划到 D 取消三项，回滑到 B 恢复 C、D
        val baseSelected = listOf(1L, 3L, 4L)
        val deselectAll = SlideSelectHelper.applyDragRange(
            baseSelection = baseSelected,
            allIds = allIds,
            anchorIndex = 0,
            currentIndex = 3,
            selectMode = false,
            maxSelection = 9,
            disabledIds = disabled,
        )
        assertEquals(emptyList<Long>(), deselectAll)

        val deselectRetracted = SlideSelectHelper.applyDragRange(
            baseSelection = baseSelected,
            allIds = allIds,
            anchorIndex = 0,
            currentIndex = 1,
            selectMode = false,
            maxSelection = 9,
            disabledIds = disabled,
        )
        assertEquals(listOf(3L, 4L), deselectRetracted)
    }

    @Test
    fun diaryMediaMaxPickCountIsTwentyAndSlideSelectRespectsIt() {
        assertEquals(20, DIARY_MEDIA_MAX_PICK_COUNT)

        val allIds = (1L..25L).toList()
        val picked = SlideSelectHelper.applyDragRange(
            baseSelection = emptyList(),
            allIds = allIds,
            anchorIndex = 0,
            currentIndex = 24,
            selectMode = true,
            maxSelection = DIARY_MEDIA_MAX_PICK_COUNT,
        )
        assertEquals((1L..20L).toList(), picked)

        val extraAttempt = SlideSelectHelper.toggleSingle(
            current = picked,
            id = 21L,
            maxSelection = DIARY_MEDIA_MAX_PICK_COUNT,
        )
        assertEquals(picked, extraAttempt)
    }
}
