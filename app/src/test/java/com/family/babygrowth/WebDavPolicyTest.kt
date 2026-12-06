package com.family.babygrowth

import com.family.babygrowth.data.sync.WebDavSyncMeta
import com.family.babygrowth.data.sync.WebDavSyncPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavPolicyTest {

    @Test
    fun conflictDetectedOnlyWhenOtherDeviceIsNewer() {
        val remoteNewer = WebDavSyncMeta(updatedAt = 2000L, deviceId = "phone-b", summary = "更新")
        val sameDeviceNewer = WebDavSyncMeta(updatedAt = 2000L, deviceId = "phone-a", summary = "本机")
        val remoteOlder = WebDavSyncMeta(updatedAt = 900L, deviceId = "phone-b", summary = "旧版")

        assertTrue(WebDavSyncPolicy.shouldWarnConflict("phone-a", 1000L, remoteNewer, forceOverwrite = false))
        assertFalse(WebDavSyncPolicy.shouldWarnConflict("phone-a", 1000L, remoteNewer, forceOverwrite = true))
        assertFalse(WebDavSyncPolicy.shouldWarnConflict("phone-a", 1000L, sameDeviceNewer, forceOverwrite = false))
        assertFalse(WebDavSyncPolicy.shouldWarnConflict("phone-a", 1000L, remoteOlder, forceOverwrite = false))
        assertFalse(WebDavSyncPolicy.shouldWarnConflict("phone-a", 1000L, null, forceOverwrite = false))
    }

    @Test
    fun urlValidationEnforcesHttpsUnlessLanHttpEnabled() {
        assertTrue(WebDavSyncPolicy.validateUrl("https://dav.jianguoyun.com/dav/BabyGrowth", allowLanHttp = false).isSuccess)
        // 默认禁止任何 HTTP
        assertTrue(WebDavSyncPolicy.validateUrl("http://192.168.1.10:5005/baby", allowLanHttp = false).isFailure)
        // 勾选局域网 HTTP 后允许内网 IP，但依然拒绝公网明文 HTTP
        assertTrue(WebDavSyncPolicy.validateUrl("http://192.168.1.10:5005/baby", allowLanHttp = true).isSuccess)
        assertTrue(WebDavSyncPolicy.validateUrl("http://nas.local:5005/baby", allowLanHttp = true).isSuccess)
        assertTrue(WebDavSyncPolicy.validateUrl("http://example.com/dav", allowLanHttp = true).isFailure)
    }

    @Test
    fun splitSyncShortCircuitAndStatePathValidation() {
        assertTrue(WebDavSyncPolicy.isSafeRemoteStatePath("states/rev-1234.json.gz"))
        assertFalse(WebDavSyncPolicy.isSafeRemoteStatePath("states/../evil.json.gz"))
        assertFalse(WebDavSyncPolicy.isSafeRemoteStatePath("revisions/rev-1.zip"))

        val etags = mapOf("heads-v2/a.json" to "etag-1", "heads-v2/b.json" to "etag-2")
        assertTrue(
            WebDavSyncPolicy.canShortCircuitHeadList(
                remoteHeadEtags = etags,
                knownHeadEtags = etags,
                localFingerprint = "fp-1",
                lastSyncedLocalFingerprint = "fp-1",
                hasMissingLocalPhotos = false,
                hasUnuploadedLocalPhotos = false,
                needsLegacyCheck = false,
            )
        )
        // 远端任一设备 ETag 变更 -> 不能短路
        assertFalse(
            WebDavSyncPolicy.canShortCircuitHeadList(
                remoteHeadEtags = etags + ("heads-v2/b.json" to "etag-3"),
                knownHeadEtags = etags,
                localFingerprint = "fp-1",
                lastSyncedLocalFingerprint = "fp-1",
                hasMissingLocalPhotos = false,
                hasUnuploadedLocalPhotos = false,
                needsLegacyCheck = false,
            )
        )
        // 本机缺图或有未上传新图 -> 不能短路
        assertFalse(
            WebDavSyncPolicy.canShortCircuitHeadList(
                remoteHeadEtags = etags,
                knownHeadEtags = etags,
                localFingerprint = "fp-1",
                lastSyncedLocalFingerprint = "fp-1",
                hasMissingLocalPhotos = true,
                hasUnuploadedLocalPhotos = false,
                needsLegacyCheck = false,
            )
        )
        assertFalse(
            WebDavSyncPolicy.canShortCircuitHeadList(
                remoteHeadEtags = etags,
                knownHeadEtags = etags,
                localFingerprint = "fp-1",
                lastSyncedLocalFingerprint = "fp-1",
                hasMissingLocalPhotos = false,
                hasUnuploadedLocalPhotos = true,
                needsLegacyCheck = false,
            )
        )
    }

    @Test
    fun pendingLocalUploadAndResumePolicy_flushDirtyDataImmediatelyAndRespectPause() {
        // 未确认脏数据：即使刚同步过 10 秒，切回前台也必须立刻补传
        assertTrue(
            WebDavSyncPolicy.hasPendingLocalUpload(
                isConfigured = true,
                autoSyncEnabled = true,
                isPaused = false,
                localMutationGen = 5L,
                verifiedMutationGen = 4L,
            ),
        )
        assertTrue(
            WebDavSyncPolicy.hasPendingLocalUpload(
                isConfigured = true,
                autoSyncEnabled = true,
                isPaused = false,
                localMutationGen = 1L,
                verifiedMutationGen = -1L,
            ),
        )
        // 已全部校验同步或暂停/关闭自动同步 -> 无需补传
        assertFalse(
            WebDavSyncPolicy.hasPendingLocalUpload(
                isConfigured = true,
                autoSyncEnabled = true,
                isPaused = false,
                localMutationGen = 5L,
                verifiedMutationGen = 5L,
            ),
        )
        assertFalse(
            WebDavSyncPolicy.hasPendingLocalUpload(
                isConfigured = true,
                autoSyncEnabled = true,
                isPaused = true,
                localMutationGen = 5L,
                verifiedMutationGen = 4L,
            ),
        )

        assertTrue(
            WebDavSyncPolicy.shouldAutoSyncOnResume(
                isConfigured = true,
                autoSyncEnabled = true,
                isPaused = false,
                elapsedSinceLastSyncMs = 10_000L,
                hasPendingLocalUpload = true,
            ),
        )
        assertFalse(
            WebDavSyncPolicy.shouldAutoSyncOnResume(
                isConfigured = true,
                autoSyncEnabled = true,
                isPaused = false,
                elapsedSinceLastSyncMs = 10_000L,
                hasPendingLocalUpload = false,
            ),
        )
        assertTrue(
            WebDavSyncPolicy.shouldAutoSyncOnResume(
                isConfigured = true,
                autoSyncEnabled = true,
                isPaused = false,
                elapsedSinceLastSyncMs = WebDavSyncPolicy.RESUME_SYNC_MIN_ELAPSED_MS,
                hasPendingLocalUpload = false,
            ),
        )
        assertFalse(
            WebDavSyncPolicy.shouldAutoSyncOnResume(
                isConfigured = true,
                autoSyncEnabled = true,
                isPaused = true,
                elapsedSinceLastSyncMs = WebDavSyncPolicy.RESUME_SYNC_MIN_ELAPSED_MS * 2,
                hasPendingLocalUpload = true,
            ),
        )
    }
}
