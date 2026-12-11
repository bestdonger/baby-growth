package com.family.babygrowth

import com.family.babygrowth.data.ImportedMediaSourceStore
import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.UsedMediaMatcher
import com.family.babygrowth.data.sync.WebDavSyncManager
import com.family.babygrowth.ui.diary.DiaryMediaImportHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流式并发媒体导入、自动保存状态机与 HEIC 同步 MIME 纯 JVM 单测。
 */
class DiaryStreamingMediaImportTest {

    @Test
    fun formatImportingStatus_coversPhotosVideosMixedAndProgress() {
        assertEquals(
            "",
            DiaryMediaImportHelper.formatImportingStatus(0, 0, 0f),
        )
        assertTrue(
            DiaryMediaImportHelper.formatImportingStatus(3, 0, 0f).contains("3 张照片"),
        )
        assertTrue(
            DiaryMediaImportHelper.formatImportingStatus(0, 1, 0f).contains("正在准备 1 段视频"),
        )
        assertTrue(
            DiaryMediaImportHelper.formatImportingStatus(0, 2, 0.45f).contains("45%"),
        )
        val mixed = DiaryMediaImportHelper.formatImportingStatus(4, 1, 0.3f)
        assertTrue(mixed.contains("4 张照片") && mixed.contains("1 段视频"))
    }

    @Test
    fun formatImportNotice_handlesFailuresAutoSavePauseDuplicatesAndCap() {
        assertNull(
            DiaryMediaImportHelper.formatImportNotice(
                addedCount = 5,
                failedPhotoCount = 0,
                failedVideoCount = 0,
                skippedDuplicateCount = 0,
                skippedExtraCount = 0,
                maxPerBatch = 20,
            ),
        )

        val videoFailPaused = DiaryMediaImportHelper.formatImportNotice(
            addedCount = 3,
            failedPhotoCount = 0,
            failedVideoCount = 1,
            skippedDuplicateCount = 0,
            skippedExtraCount = 0,
            maxPerBatch = 20,
            autoSavePausedByFailure = true,
        )
        assertTrue(videoFailPaused != null && videoFailPaused.contains("已添加 3 项") && videoFailPaused.contains("已暂停自动保存"))

        val bothFail = DiaryMediaImportHelper.formatImportNotice(
            addedCount = 1,
            failedPhotoCount = 2,
            failedVideoCount = 1,
            skippedDuplicateCount = 1,
            skippedExtraCount = 3,
            maxPerBatch = 20,
            autoSavePausedByFailure = true,
        )
        assertTrue(
            bothFail != null &&
                bothFail.contains("2 张照片与 1 段视频导入失败") &&
                bothFail.contains("已跳过 1 项") &&
                bothFail.contains("多余 3 项") &&
                bothFail.contains("已暂停自动保存"),
        )
    }

    @Test
    fun shouldTriggerAutoSave_enforcesAllGuards() {
        assertTrue(
            DiaryMediaImportHelper.shouldTriggerAutoSave(
                pendingAutoSave = true,
                activeImportCount = 0,
                isSaving = false,
                isEnsuringAuthor = false,
                hasAnyCommittedContent = true,
            ),
        )
        assertFalse(
            DiaryMediaImportHelper.shouldTriggerAutoSave(
                pendingAutoSave = false,
                activeImportCount = 0,
                isSaving = false,
                isEnsuringAuthor = false,
                hasAnyCommittedContent = true,
            ),
        )
        assertFalse(
            DiaryMediaImportHelper.shouldTriggerAutoSave(
                pendingAutoSave = true,
                activeImportCount = 1,
                isSaving = false,
                isEnsuringAuthor = false,
                hasAnyCommittedContent = true,
            ),
        )
        assertFalse(
            DiaryMediaImportHelper.shouldTriggerAutoSave(
                pendingAutoSave = true,
                activeImportCount = 0,
                isSaving = true,
                isEnsuringAuthor = false,
                hasAnyCommittedContent = true,
            ),
        )
        assertFalse(
            DiaryMediaImportHelper.shouldTriggerAutoSave(
                pendingAutoSave = true,
                activeImportCount = 0,
                isSaving = false,
                isEnsuringAuthor = true,
                hasAnyCommittedContent = true,
            ),
        )
        assertFalse(
            DiaryMediaImportHelper.shouldTriggerAutoSave(
                pendingAutoSave = true,
                activeImportCount = 0,
                isSaving = false,
                isEnsuringAuthor = false,
                hasAnyCommittedContent = false,
            ),
        )
    }

    @Test
    fun syncMediaTypeForPhoto_supportsHeicAndHeif() {
        assertTrue(PhotoStore.isValidRelativePath("photos/abc.heic"))
        assertEquals("image/heic", WebDavSyncManager.resolveMediaType("photos/abc.heic").toString())
        assertEquals("image/heic", WebDavSyncManager.resolveMediaType("photos/abc.HEIF").toString())
        assertEquals("image/webp", WebDavSyncManager.resolveMediaType("photos/abc.webp").toString())
        assertEquals("video/mp4", WebDavSyncManager.resolveMediaType("videos/abc.mp4").toString())
    }

    @Test
    fun insertPreservingSelectionOrder_keepsInitialAndUserPickOrderUnderConcurrentCompletion() {
        val orders = mutableMapOf<String, Long>()
        var list = listOf("photos/existing_0.jpg", "photos/existing_1.jpg")
        // 小图 B（第 2 个选，order=20）比大图 A（第 1 个选，order=10）先完成
        list = DiaryMediaImportHelper.insertPreservingSelectionOrder(list, orders, "photos/new_b.heic", 20L)
        orders["photos/new_b.heic"] = 20L
        list = DiaryMediaImportHelper.insertPreservingSelectionOrder(list, orders, "photos/new_a.heic", 10L)
        orders["photos/new_a.heic"] = 10L
        list = DiaryMediaImportHelper.insertPreservingSelectionOrder(list, orders, "photos/new_c.heic", 30L)
        orders["photos/new_c.heic"] = 30L

        assertEquals(
            listOf(
                "photos/existing_0.jpg",
                "photos/existing_1.jpg",
                "photos/new_a.heic",
                "photos/new_b.heic",
                "photos/new_c.heic",
            ),
            list,
        )
    }

    @Test
    fun usedMediaMatcher_detectsHashOnlyEntriesForCrossPickerDedup() {
        val vols = mapOf("external_primary" to "v1")
        val rowMeta = MediaSourceMeta(
            volumeName = "external_primary",
            mediaKind = MediaSourceMeta.KIND_IMAGE,
            mediaRowId = 101L,
            mediaStoreVersion = "v1",
            sizeBytes = 100_000L,
            contentSha256 = "0123456789abcdef0123456789abcdef",
        )
        val hashOnlyMeta = MediaSourceMeta(
            mediaKind = MediaSourceMeta.KIND_IMAGE,
            contentSha256 = "fedcba9876543210fedcba9876543210",
        )
        val onlyRowMatcher = UsedMediaMatcher.build(emptyList(), listOf(rowMeta), vols)
        assertFalse(onlyRowMatcher.hasHashOnlyEntries)

        val mixedMatcher = UsedMediaMatcher.build(emptyList(), listOf(rowMeta, hashOnlyMeta), vols)
        assertTrue(mixedMatcher.hasHashOnlyEntries)
    }

    @Test
    fun backfillSnapshotGuard_rejectsModifiedOrUnmeasurableSources() {
        assertTrue(
            ImportedMediaSourceStore.matchesBackfillSnapshot(
                expectedSizeBytes = 500_000L,
                expectedDateModifiedSec = 1_700_000_000L,
                actualSizeBytes = 500_000L,
                actualDateModifiedSec = 1_700_000_000L,
            ),
        )
        assertFalse(
            ImportedMediaSourceStore.matchesBackfillSnapshot(
                expectedSizeBytes = 500_000L,
                expectedDateModifiedSec = 1_700_000_000L,
                actualSizeBytes = 500_001L,
                actualDateModifiedSec = 1_700_000_000L,
            ),
        )
        assertFalse(
            ImportedMediaSourceStore.matchesBackfillSnapshot(
                expectedSizeBytes = 500_000L,
                expectedDateModifiedSec = 1_700_000_000L,
                actualSizeBytes = 500_000L,
                actualDateModifiedSec = 1_700_000_005L,
            ),
        )
        assertFalse(
            ImportedMediaSourceStore.matchesBackfillSnapshot(
                expectedSizeBytes = 500_000L,
                expectedDateModifiedSec = -1L,
                actualSizeBytes = 500_000L,
                actualDateModifiedSec = -1L,
            ),
        )
        assertFalse(
            ImportedMediaSourceStore.matchesBackfillSnapshot(
                expectedSizeBytes = -1L,
                expectedDateModifiedSec = -1L,
                actualSizeBytes = -1L,
                actualDateModifiedSec = -1L,
            ),
        )
    }
}
