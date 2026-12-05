package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CareQuickHelper
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.VideoTranscodePolicy
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.sync.S3SigV4
import com.family.babygrowth.data.sync.SyncFreshnessPolicy
import com.family.babygrowth.data.sync.SyncFreshnessTone
import com.family.babygrowth.data.sync.SyncTargetStatus
import com.family.babygrowth.data.sync.SyncTargetToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V58SyncMediaSleepTest {

    @Test
    fun nextHomeCareTickDelayMs_handlesUnionRollover40sPlus20sAndMidnight() {
        val dayStart = 1_700_000_000_000L
        val dayEnd = dayStart + 86_400_000L
        // Completed 40s nap earlier today + active sleep just started at now
        val nap = CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = dayStart + 3_600_000L, end = dayStart + 3_640_000L)
        val activeStart = dayStart + 7_200_000L
        val active = CareLog(id = 2, childId = 1, kind = CareKind.SLEEP, start = activeStart, end = null)

        // At activeStart + 5s: total sleep = 45s -> union hits 60s in 15s (NOT 55s!)
        val delayMs = CareQuickHelper.nextHomeCareTickDelayMs(
            todaySleepLogs = listOf(nap, active),
            activeSleeps = listOf(active),
            latestCompletedSleep = nap,
            latestMilk = null,
            latestDiaper = null,
            dayStart = dayStart,
            dayEnd = dayEnd,
            nowMillis = activeStart + 5_000L,
        )
        assertEquals(15_000L, delayMs)

        // Near midnight (10s left) -> wakes right past midnight (+50ms buffer so nowMillis >= dayEnd)
        val nearMidnightDelay = CareQuickHelper.nextHomeCareTickDelayMs(
            todaySleepLogs = emptyList(),
            activeSleeps = emptyList(),
            latestCompletedSleep = null,
            latestMilk = null,
            latestDiaper = null,
            dayStart = dayStart,
            dayEnd = dayEnd,
            nowMillis = dayEnd - 10_000L,
        )
        assertEquals(10_050L, nearMidnightDelay)
    }

    @Test
    fun syncFreshnessPolicy_supportsPauseAndResumePreservingCheckpoint() {
        val token = SyncTargetToken("s3:bucket", 1L)
        val initial = SyncTargetStatus(
            targetId = "s3:bucket",
            generation = 1L,
            isConfigured = true,
            lastVerifiedSyncAt = 1_700_000_000_000L,
            lastVerifiedFingerprint = "fp1",
        )
        val syncing = SyncFreshnessPolicy.onSyncStarted(initial, token)
        val syncingDisplay = SyncFreshnessPolicy.resolve(syncing, "fp1", 1_700_000_010_000L)
        assertEquals(SyncFreshnessTone.SYNCING, syncingDisplay.tone)
        assertTrue(syncingDisplay.canTapPause)

        val paused = SyncFreshnessPolicy.onPaused(syncing, token)
        assertEquals(1_700_000_000_000L, paused.lastVerifiedSyncAt)
        val pausedDisplay = SyncFreshnessPolicy.resolve(paused, "fp1", 1_700_000_020_000L)
        assertEquals(SyncFreshnessTone.PAUSED, pausedDisplay.tone)
        assertTrue(pausedDisplay.isPaused)
        assertTrue(pausedDisplay.canTapRefresh)

        val resumed = SyncFreshnessPolicy.onResumed(paused, token)
        assertFalse(resumed.isPaused)
        val freshDisplay = SyncFreshnessPolicy.resolve(resumed, "fp1", 1_700_000_030_000L)
        assertEquals(SyncFreshnessTone.FRESH, freshDisplay.tone)
    }

    @Test
    fun s3SigV4_signsExtraMetaSha256AndParsesObjectSize() {
        val sha = "a".repeat(64)
        val headers = S3SigV4.signHeaders(
            method = "PUT",
            url = "https://s3.cn-east-1.qiniucs.com/bucket/photos/p1.jpg",
            region = "cn-east-1",
            accessKey = "AK",
            secretKey = "SK",
            payloadSha256Hex = sha,
            extraSignedHeaders = mapOf("x-amz-meta-sha256" to sha),
        )
        assertEquals(sha, headers["x-amz-meta-sha256"])
        assertTrue(headers["Authorization"]!!.contains("SignedHeaders=host;x-amz-content-sha256;x-amz-date;x-amz-meta-sha256"))

        val xml = """
            <ListBucketResult>
              <IsTruncated>false</IsTruncated>
              <Contents>
                <Key>photos/a.jpg</Key>
                <ETag>"abc123"</ETag>
                <Size>524288</Size>
                <LastModified>2026-12-05T10:00:00Z</LastModified>
              </Contents>
            </ListBucketResult>
        """.trimIndent()
        val page = S3SigV4.parseListObjectsV2(xml)
        assertEquals(1, page.entries.size)
        assertEquals(524_288L, page.entries.first().size)
    }

    @Test
    fun videoTranscodePolicy_dimensionsRotationBitrateAndPassthrough() {
        // 4K portrait video (3840x2160 with 90° rotation -> upright 1072x1920 aligned to 16)
        val (w, h) = VideoTranscodePolicy.computeTargetDimensions(3840, 2160, 90)
        assertEquals(1072, w)
        assertEquals(1920, h)
        assertEquals(0, w % 16)
        assertEquals(0, h % 16)

        // Small 720p video must NOT be upscaled
        val (sw, sh) = VideoTranscodePolicy.computeTargetDimensions(1280, 720, 0)
        assertEquals(1280, sw)
        assertEquals(720, sh)

        // Short 10s video caps at 6 Mbps; 15-minute video scales down to stay within 72 MiB
        assertEquals(VideoTranscodePolicy.DEFAULT_MAX_VIDEO_BITRATE, VideoTranscodePolicy.computeTargetVideoBitrate(10_000L))
        val longBps = VideoTranscodePolicy.computeTargetVideoBitrate(15L * 60_000L)
        assertTrue("Long video bitrate should scale below 1 Mbps (got $longBps)", longBps < 1_000_000)

        // Passthrough only for <=15 MiB <=1080p MP4
        assertTrue(VideoTranscodePolicy.shouldPassthrough(10L * 1024L * 1024L, 1920, 1080, "video/mp4"))
        assertFalse(VideoTranscodePolicy.shouldPassthrough(25L * 1024L * 1024L, 1920, 1080, "video/mp4"))
        assertFalse(VideoTranscodePolicy.shouldPassthrough(10L * 1024L * 1024L, 3840, 2160, "video/mp4"))

        // Photo 4K / 12MP compact perceptual spec constants (v5.10)
        assertEquals(4096, PhotoStore.MAX_IMPORT_EDGE_PX)
        assertEquals(4096, PhotoStore.MAX_PASSTHROUGH_EDGE_PX)
    }

    @Test
    fun mergeEditedPhotoPaths_preservesConcurrentlySyncedPhotosDoesNotResurrectRemoteDeletes() {
        // Editor opened with [P1, P2]; meanwhile sync removed P2 and added Q; user only added R and explicitly removed P1
        val merged = com.family.babygrowth.data.BabyRepository.mergeEditedPhotoPaths(
            currentDbPaths = listOf("photos/p1.jpg", "photos/q_synced.jpg"),
            addedPhotoPaths = listOf("photos/r_added.jpg"),
            removedPhotoPaths = setOf("photos/p1.jpg"),
        )
        assertEquals(listOf("photos/q_synced.jpg", "photos/r_added.jpg"), merged)
    }

    @Test
    fun restoreJournal_corruptOrTruncatedMarkerPreservesStagingAndOldBackupDirs() {
        val root = java.nio.file.Files.createTempDirectory("restore_journal_corrupt_test").toFile()
        try {
            val staged = java.io.File(root, "${com.family.babygrowth.data.backup.RestorePhotoSwapJournal.STAGED_PREFIX}123").apply { mkdirs() }
            java.io.File(staged, "keep.jpg").writeText("precious")
            val oldBak = java.io.File(root, "${com.family.babygrowth.data.backup.RestorePhotoSwapJournal.OLD_PHOTOS_PREFIX}123").apply { mkdirs() }
            java.io.File(oldBak, "old.jpg").writeText("old")
            // Simulate V4 marker truncated mid-signature (missing #MARKER_END sentinel)
            com.family.babygrowth.data.backup.RestorePhotoSwapJournal.markerFile(root).writeText(
                "${com.family.babygrowth.data.backup.RestorePhotoSwapJournal.MARKER_V4_COMMITTED_HEADER}\n" +
                    "${staged.name}\n${oldBak.name}\nTRUNCATED_SIG"
            )

            assertTrue(com.family.babygrowth.data.backup.RestorePhotoSwapJournal.hasUnreadableMarker(root))
            val recovered = com.family.babygrowth.data.backup.RestorePhotoSwapJournal.recoverPendingIfNeeded(
                rootDir = root,
                currentDbSignatureProvider = { "sig" },
            )
            assertFalse(recovered)
            assertTrue("Staged dir must be preserved when marker is truncated/corrupt", staged.exists())
            assertTrue("Old backup dir must be preserved when marker is truncated/corrupt", oldBak.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
