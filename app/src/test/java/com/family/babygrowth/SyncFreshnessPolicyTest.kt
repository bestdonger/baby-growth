package com.family.babygrowth

import com.family.babygrowth.data.sync.SyncAttemptOutcome
import com.family.babygrowth.data.sync.SyncFreshnessPolicy
import com.family.babygrowth.data.sync.SyncFreshnessTone
import com.family.babygrowth.data.sync.SyncProvider
import com.family.babygrowth.data.sync.SyncTargetStatus
import com.family.babygrowth.data.sync.SyncTargetToken
import com.family.babygrowth.data.sync.WebDavConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncFreshnessPolicyTest {

    @Test
    fun statusUsesPriorityForCurrentTarget() {
        val now = 1_000_000_000L

        // 1. 未配置同步
        val unconfigured = SyncFreshnessPolicy.resolve(
            SyncTargetStatus(isConfigured = false, isSyncing = true, lastAttemptOutcome = SyncAttemptOutcome.FAILED),
            currentLocalFingerprint = "fp-2",
            nowMillis = now,
        )
        assertEquals(SyncFreshnessTone.UNCONFIGURED, unconfigured.tone)
        assertEquals("未配置同步", unconfigured.label)
        assertTrue(unconfigured.opensConfig)
        assertFalse(unconfigured.canTapRefresh)

        // 2. 同步中 · 暂停
        val syncing = SyncFreshnessPolicy.resolve(
            SyncTargetStatus(
                isConfigured = true,
                isSyncing = true,
                lastAttemptOutcome = SyncAttemptOutcome.FAILED,
                lastVerifiedSyncAt = now - 10_000L,
                lastVerifiedFingerprint = "fp-1",
            ),
            currentLocalFingerprint = "fp-2",
            nowMillis = now,
        )
        assertEquals(SyncFreshnessTone.SYNCING, syncing.tone)
        assertEquals("同步中 · 暂停", syncing.label)
        assertFalse(syncing.canTapRefresh)
        assertTrue(syncing.canTapPause)

        // 3a. 同步失败 · 重试
        val failed = SyncFreshnessPolicy.resolve(
            SyncTargetStatus(
                isConfigured = true,
                lastAttemptOutcome = SyncAttemptOutcome.FAILED,
                lastVerifiedSyncAt = now - 60_000L,
                lastVerifiedFingerprint = "fp-1",
            ),
            currentLocalFingerprint = "fp-2",
            nowMillis = now,
        )
        assertEquals(SyncFreshnessTone.ERROR, failed.tone)
        assertEquals("同步失败 · 重试", failed.label)
        assertTrue(failed.canTapRefresh)

        // 3b. 同步未完成 · 重试（部分读取降级）
        val partial = SyncFreshnessPolicy.resolve(
            SyncTargetStatus(
                isConfigured = true,
                lastAttemptOutcome = SyncAttemptOutcome.PARTIAL_READ,
                lastVerifiedSyncAt = now - 60_000L,
                lastVerifiedFingerprint = "fp-1",
            ),
            currentLocalFingerprint = "fp-1",
            nowMillis = now,
        )
        assertEquals(SyncFreshnessTone.ERROR, partial.tone)
        assertEquals("同步未完成 · 重试", partial.label)
        assertTrue(partial.canTapRefresh)

        // 4. 有本地更改待同步
        val pending = SyncFreshnessPolicy.resolve(
            SyncTargetStatus(
                isConfigured = true,
                lastAttemptOutcome = SyncAttemptOutcome.VERIFIED_SUCCESS,
                lastVerifiedSyncAt = now - 120_000L,
                lastVerifiedFingerprint = "fp-1",
            ),
            currentLocalFingerprint = "fp-2",
            nowMillis = now,
        )
        assertEquals(SyncFreshnessTone.PENDING, pending.tone)
        assertEquals("有本地更改待同步", pending.label)
        assertTrue(pending.canTapRefresh)

        // 5. 刚刚同步 / N 分钟前同步
        val fresh = SyncFreshnessPolicy.resolve(
            SyncTargetStatus(
                isConfigured = true,
                lastAttemptOutcome = SyncAttemptOutcome.VERIFIED_SUCCESS,
                lastVerifiedSyncAt = now - 12 * 60_000L,
                lastVerifiedFingerprint = "fp-1",
            ),
            currentLocalFingerprint = "fp-1",
            nowMillis = now,
        )
        assertEquals(SyncFreshnessTone.FRESH, fresh.tone)
        assertEquals("12 分钟前同步", fresh.label)
        assertTrue(fresh.canTapRefresh)

        // 6. 尚未同步（尚无已确认检查点）
        val never = SyncFreshnessPolicy.resolve(
            SyncTargetStatus(isConfigured = true),
            currentLocalFingerprint = "fp-local-only",
            nowMillis = now,
        )
        assertEquals(SyncFreshnessTone.NEVER_SYNCED, never.tone)
        assertEquals("尚未同步", never.label)
        assertTrue(never.canTapRefresh)
    }

    @Test
    fun relativeAgeHandlesBoundariesAndFutureClock() {
        val now = 1_700_000_000_000L
        assertEquals("刚刚同步", SyncFreshnessPolicy.formatRelativeAge(now, now))
        assertEquals("刚刚同步", SyncFreshnessPolicy.formatRelativeAge(now - 59_000L, now))
        assertEquals("1 分钟前同步", SyncFreshnessPolicy.formatRelativeAge(now - 60_000L, now))
        assertEquals("59 分钟前同步", SyncFreshnessPolicy.formatRelativeAge(now - 59 * 60_000L, now))
        assertEquals("1 小时前同步", SyncFreshnessPolicy.formatRelativeAge(now - 3_600_000L, now))
        assertEquals("23 小时前同步", SyncFreshnessPolicy.formatRelativeAge(now - 23 * 3_600_000L, now))
        assertEquals("1 天前同步", SyncFreshnessPolicy.formatRelativeAge(now - 86_400_000L, now))
        assertEquals("同步时间待确认", SyncFreshnessPolicy.formatRelativeAge(now + 10_000L, now))
        assertEquals("尚未同步", SyncFreshnessPolicy.formatRelativeAge(0L, now))
    }

    @Test
    fun editAfterCapturedSnapshotRemainsPendingEvenAfterSyncCompletes() {
        val token = SyncTargetToken("target-a", 1L)
        val initial = SyncTargetStatus(targetId = "target-a", generation = 1L, isConfigured = true)
        val started = SyncFreshnessPolicy.onSyncStarted(initial, token)
        val synced = SyncFreshnessPolicy.onVerifiedSuccess(
            current = started,
            token = token,
            verifiedAt = 2_000_000L,
            verifiedFingerprint = "sent-snapshot-fp",
            message = "ok",
        )
        // 用户在上传过程中新记了一笔，本地只读快照指纹已变成 newer-local-fp
        val display = SyncFreshnessPolicy.resolve(
            status = synced,
            currentLocalFingerprint = "newer-local-fp",
            nowMillis = 2_005_000L,
        )
        assertEquals(SyncFreshnessTone.PENDING, display.tone)
        assertEquals("有本地更改待同步", display.label)
    }

    @Test
    fun partialReadSkipAndCancellationKeepVerifiedCheckpoint() {
        val token = SyncTargetToken("target-a", 1L)
        val verified = SyncTargetStatus(
            targetId = "target-a",
            generation = 1L,
            isConfigured = true,
            lastAttemptOutcome = SyncAttemptOutcome.VERIFIED_SUCCESS,
            lastVerifiedSyncAt = 500_000L,
            lastVerifiedFingerprint = "fp-ok",
        )

        val partial = SyncFreshnessPolicy.onPartialRead(
            SyncFreshnessPolicy.onSyncStarted(verified, token),
            token,
            "部分数据不可读",
        )
        assertEquals(500_000L, partial.lastVerifiedSyncAt)
        assertEquals("fp-ok", partial.lastVerifiedFingerprint)
        assertEquals(SyncAttemptOutcome.PARTIAL_READ, partial.lastAttemptOutcome)

        val afterSkip = SyncFreshnessPolicy.onSkippedOrCancelled(
            SyncFreshnessPolicy.onSyncStarted(partial, token),
            token,
        )
        assertFalse(afterSkip.isSyncing)
        assertEquals(500_000L, afterSkip.lastVerifiedSyncAt)
        assertEquals(SyncAttemptOutcome.PARTIAL_READ, afterSkip.lastAttemptOutcome)

        val afterVerified = SyncFreshnessPolicy.onVerifiedSuccess(
            SyncFreshnessPolicy.onSyncStarted(afterSkip, token),
            token,
            verifiedAt = 600_000L,
            verifiedFingerprint = "fp-ok",
            message = "已是最新",
        )
        assertEquals(600_000L, afterVerified.lastVerifiedSyncAt)
        assertEquals(SyncAttemptOutcome.VERIFIED_SUCCESS, afterVerified.lastAttemptOutcome)
    }

    @Test
    fun targetSwitchAndABASwitchRejectLateOutcomeAndPreserveSameTargetSave() {
        val tokA1 = SyncTargetToken("A", 1L)
        val statusA1 = SyncTargetStatus(
            targetId = "A",
            generation = 1L,
            isConfigured = true,
            lastAttemptOutcome = SyncAttemptOutcome.VERIFIED_SUCCESS,
            lastVerifiedSyncAt = 100_000L,
            lastVerifiedFingerprint = "fp-a",
        )
        // 同 target 保存设置（如调整间隔）保留已有检查点
        val sameTargetSaved = SyncFreshnessPolicy.onConfigSaved(statusA1, "A", true, nextGeneration = 1L)
        assertEquals(100_000L, sameTargetSaved.lastVerifiedSyncAt)
        assertEquals("fp-a", sameTargetSaved.lastVerifiedFingerprint)

        // 切到 B 再切回 A（A -> B -> A），代数递增至 3
        val statusB = SyncFreshnessPolicy.onConfigSaved(sameTargetSaved, "B", true, nextGeneration = 2L)
        assertEquals(0L, statusB.lastVerifiedSyncAt)
        assertEquals("", statusB.lastVerifiedFingerprint)

        val statusA3 = SyncFreshnessPolicy.onConfigSaved(statusB, "A", true, nextGeneration = 3L)
        assertEquals(3L, statusA3.generation)

        // 旧的 tokA1（generation=1）延迟返回，必须被彻底忽略
        val afterLateSuccess = SyncFreshnessPolicy.onVerifiedSuccess(statusA3, tokA1, 999_999L, "stale-fp", "stale")
        assertEquals(0L, afterLateSuccess.lastVerifiedSyncAt)
        assertEquals("", afterLateSuccess.lastVerifiedFingerprint)
        assertEquals(SyncAttemptOutcome.NONE, afterLateSuccess.lastAttemptOutcome)
    }

    @Test
    fun webDavTargetIdentityIncludesUsernameForAccountChanges() {
        val acc1 = WebDavConfig(provider = SyncProvider.WEBDAV, serverUrl = "https://dav.example.com/dav/", username = "mom@example.com")
        val acc2 = WebDavConfig(provider = SyncProvider.WEBDAV, serverUrl = "https://dav.example.com/dav/", username = "dad@example.com")
        assertTrue(acc1.targetIdentity() != acc2.targetIdentity())
    }
}
