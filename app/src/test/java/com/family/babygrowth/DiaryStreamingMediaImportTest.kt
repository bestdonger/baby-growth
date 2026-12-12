package com.family.babygrowth

import com.family.babygrowth.data.ImportedMediaSourceStore
import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.UsedMediaMatcher
import com.family.babygrowth.data.sync.WebDavSyncManager
import com.family.babygrowth.ui.diary.DiaryMediaImportHelper
import com.family.babygrowth.ui.diary.DiaryImportDeduper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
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
    fun failedBackfillRetriesOnlyOnNextPickAndRemainsAvailableForSave() = runBlocking {
        val pending = mutableMapOf("photo" to "snapshot")
        val drafts = mutableMapOf("photo" to MediaSourceMeta())
        var reads = 0
        suspend fun pickBatch() {
            val failed = mutableSetOf<String>()
            repeat(20) {
                DiaryMediaImportHelper.backfillDrafts(MediaSourceMeta.KIND_IMAGE, pending, drafts, failed) {
                    if (++reads == 1) null else "a".repeat(64)
                }
            }
        }
        pickBatch()
        assertEquals(1, reads)
        assertEquals("snapshot", pending["photo"])
        assertNull(drafts.getValue("photo").verifiedContentKey())
        pickBatch()
        assertEquals(2, reads)
        assertTrue(pending.isEmpty())
        assertEquals("a".repeat(64), drafts.getValue("photo").contentSha256)
    }

    @Test(timeout = 5000)
    fun overlappingPickerBatchesReadEachSourceOnceAndKeepOneCopy() = runBlocking {
        val deduper = DiaryImportDeduper()
        val committed = mutableListOf<MediaSourceMeta>()
        val reads = IntArray(20)
        val ready = CompletableDeferred<Unit>()
        val tasks = reads.indices.map { index ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    val meta = deduper.resolve(
                        fastRow = null,
                        crossPicker = true,
                        readHashedMeta = {
                            reads[index]++
                            ready.await()
                            MediaSourceMeta(contentSha256 = (index % 19).toString().padStart(64, '0'))
                        },
                        backfillDrafts = {},
                        alreadyUsed = { it in committed },
                    ) ?: return@launch
                    yield()
                    committed.add(meta)
                } finally {
                    deduper.release(coroutineContext.job)
                }
            }
        }
        ready.complete(Unit)
        tasks.joinAll()
        assertEquals(List(20) { 1 }, reads.toList())
        assertEquals(19, committed.size)
        assertEquals(19, committed.distinct().size)
        assertFalse(deduper.hasReservations)
    }

    @Test(timeout = 5000)
    fun cancellingContentOwnerLetsAnotherPickerFinishWithoutReadingAgain() = runBlocking {
        val deduper = DiaryImportDeduper()
        val committed = mutableListOf<Boolean>()
        var reads = 0
        val blocked = CompletableDeferred<Unit>()
        fun pick(system: Boolean) = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                deduper.resolve(
                    fastRow = null,
                    crossPicker = system,
                    readHashedMeta = { reads++; MediaSourceMeta(contentSha256 = "a".repeat(64)) },
                    backfillDrafts = {},
                    alreadyUsed = { committed.isNotEmpty() },
                ) ?: return@launch
                if (system) blocked.await()
                committed.add(system)
            } finally {
                deduper.release(coroutineContext.job)
            }
        }
        val first = pick(true)
        val second = pick(false)
        assertTrue(second.isActive)
        first.cancelAndJoin()
        second.join()
        assertEquals(listOf(false), committed)
        assertEquals(2, reads)
        assertFalse(deduper.hasReservations)
    }

    @Test(timeout = 5000)
    fun systemPicksWaitForEarlierRowAndShareOneDraftBackfill() = runBlocking {
        val deduper = DiaryImportDeduper()
        val row = MediaSourceMeta(mediaRowId = 42)
        val original = MediaSourceMeta(contentSha256 = "b".repeat(64))
        val finish = CompletableDeferred<Unit>()
        var pending = false
        var reads = 0
        val committed = mutableListOf<MediaSourceMeta>()
        val fast = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                assertEquals(row, deduper.resolve(row, false, { error("不要预读") }, {}, { false }))
                finish.await()
                pending = true
            } finally {
                deduper.release(coroutineContext.job)
            }
        }
        val picks = listOf(original, original.copy(mediaKind = MediaSourceMeta.KIND_VIDEO), original).map { item ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    val result = deduper.resolve(null, true, { item }, { kind ->
                        if (kind == row.mediaKind && pending) {
                            reads++
                            yield()
                            committed.add(original)
                            pending = false
                        }
                    }, { it in committed })
                    if (result != null) committed.add(result)
                } finally {
                    deduper.release(coroutineContext.job)
                }
            }
        }
        assertTrue(picks[1].isCompleted)
        assertTrue(picks.first().isActive)
        finish.complete(Unit)
        fast.join()
        picks.joinAll()
        assertEquals(1, reads)
        assertEquals(listOf(MediaSourceMeta.KIND_VIDEO, MediaSourceMeta.KIND_IMAGE), committed.map { it.mediaKind })
    }

    @Test
    fun editorGridCountsPendingAndCommittedMediaTogether() {
        for ((count, columns) in listOf(0 to 0, 1 to 1, 2 to 2, 3 to 3, 9 to 3, 10 to 4, 20 to 4, 21 to 4)) {
            assertEquals("media count $count", columns, DiaryMediaImportHelper.editorColumns(count))
        }
    }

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
