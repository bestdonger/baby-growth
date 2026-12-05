package com.family.babygrowth.data.sync

enum class SyncAttemptOutcome {
    NONE,
    VERIFIED_SUCCESS,
    PARTIAL_READ,
    FAILED,
}

enum class SyncFreshnessTone {
    UNCONFIGURED,
    SYNCING,
    PAUSED,
    ERROR,
    PENDING,
    FRESH,
    NEVER_SYNCED,
}

data class SyncFreshnessDisplay(
    val tone: SyncFreshnessTone,
    val label: String,
    val canTapRefresh: Boolean,
    val opensConfig: Boolean = false,
    val canTapPause: Boolean = false,
    val isPaused: Boolean = false,
)

data class SyncTargetToken(
    val targetId: String,
    val generation: Long,
)

data class SyncTargetStatus(
    val targetId: String = "",
    val generation: Long = 0L,
    val isConfigured: Boolean = false,
    val isSyncing: Boolean = false,
    val isPaused: Boolean = false,
    val lastAttemptOutcome: SyncAttemptOutcome = SyncAttemptOutcome.NONE,
    val lastAttemptMessage: String = "",
    val lastVerifiedSyncAt: Long = 0L,
    val lastVerifiedFingerprint: String = "",
)

/**
 * 首页「云同步新鲜度」状态解析与 target 隔离状态归约器（纯 Kotlin，可单测）。
 */
object SyncFreshnessPolicy {

    /**
     * 6 级展示优先级：
     * 1. 未配置同步
     * 2. 同步中…
     * 3. 同步失败 · 重试 / 同步未完成 · 重试
     * 4. 有本地更改待同步（已有已确认检查点且当前只读快照指纹不一致）
     * 5. 刚刚同步 / X 分钟前同步 / X 小时前同步 / X 天前同步（时钟回拨时显示 同步时间待确认）
     * 6. 尚未同步（尚无已确认检查点）
     */
    fun resolve(
        status: SyncTargetStatus,
        currentLocalFingerprint: String?,
        nowMillis: Long,
    ): SyncFreshnessDisplay {
        if (!status.isConfigured) {
            return SyncFreshnessDisplay(
                tone = SyncFreshnessTone.UNCONFIGURED,
                label = "未配置同步",
                canTapRefresh = false,
                opensConfig = true,
            )
        }
        if (status.isSyncing) {
            return SyncFreshnessDisplay(
                tone = SyncFreshnessTone.SYNCING,
                label = "同步中 · 暂停",
                canTapRefresh = false,
                canTapPause = true,
            )
        }
        if (status.isPaused) {
            return SyncFreshnessDisplay(
                tone = SyncFreshnessTone.PAUSED,
                label = "已暂停 · 继续同步",
                canTapRefresh = true,
                isPaused = true,
            )
        }
        when (status.lastAttemptOutcome) {
            SyncAttemptOutcome.FAILED -> return SyncFreshnessDisplay(
                tone = SyncFreshnessTone.ERROR,
                label = "同步失败 · 重试",
                canTapRefresh = true,
            )
            SyncAttemptOutcome.PARTIAL_READ -> return SyncFreshnessDisplay(
                tone = SyncFreshnessTone.ERROR,
                label = "同步未完成 · 重试",
                canTapRefresh = true,
            )
            SyncAttemptOutcome.NONE, SyncAttemptOutcome.VERIFIED_SUCCESS -> Unit
        }
        if (hasPendingLocalChanges(currentLocalFingerprint, status.lastVerifiedFingerprint)) {
            return SyncFreshnessDisplay(
                tone = SyncFreshnessTone.PENDING,
                label = "有本地更改待同步",
                canTapRefresh = true,
            )
        }
        if (status.lastVerifiedSyncAt > 0L) {
            return SyncFreshnessDisplay(
                tone = SyncFreshnessTone.FRESH,
                label = formatRelativeAge(status.lastVerifiedSyncAt, nowMillis),
                canTapRefresh = true,
            )
        }
        return SyncFreshnessDisplay(
            tone = SyncFreshnessTone.NEVER_SYNCED,
            label = "尚未同步",
            canTapRefresh = true,
        )
    }

    fun hasPendingLocalChanges(
        currentLocalFingerprint: String?,
        lastVerifiedFingerprint: String,
    ): Boolean = !currentLocalFingerprint.isNullOrBlank() &&
        lastVerifiedFingerprint.isNotBlank() &&
        currentLocalFingerprint != lastVerifiedFingerprint

    fun formatRelativeAge(verifiedAtMillis: Long, nowMillis: Long): String {
        if (verifiedAtMillis <= 0L) return "尚未同步"
        if (verifiedAtMillis > nowMillis) return "同步时间待确认"
        val deltaSec = (nowMillis - verifiedAtMillis) / 1000L
        return when {
            deltaSec < 60L -> "刚刚同步"
            deltaSec < 3600L -> "${deltaSec / 60L} 分钟前同步"
            deltaSec < 86_400L -> "${deltaSec / 3600L} 小时前同步"
            else -> "${deltaSec / 86_400L} 天前同步"
        }
    }

    /** 配置变更归约：同 target 且同代数保存保留新鲜度检查点，换 target 或代数递增则清空检查点 */
    fun onConfigSaved(
        current: SyncTargetStatus,
        newTargetId: String,
        newIsConfigured: Boolean,
        nextGeneration: Long,
    ): SyncTargetStatus {
        val targetChanged = newTargetId != current.targetId || nextGeneration != current.generation
        if (!targetChanged) {
            return current.copy(isConfigured = newIsConfigured)
        }
        return SyncTargetStatus(
            targetId = newTargetId,
            generation = nextGeneration,
            isConfigured = newIsConfigured,
            isSyncing = false,
            isPaused = false,
            lastAttemptOutcome = SyncAttemptOutcome.NONE,
            lastAttemptMessage = "",
            lastVerifiedSyncAt = 0L,
            lastVerifiedFingerprint = "",
        )
    }

    /** 开始同步（仅当 token 仍匹配当前 target 与代数时生效） */
    fun onSyncStarted(current: SyncTargetStatus, token: SyncTargetToken): SyncTargetStatus {
        if (!matches(current, token)) return current
        return current.copy(isSyncing = true, isPaused = false)
    }

    /** 用户主动暂停同步：保留上一个已确认检查点与失败/成功记录，不标为失败 */
    fun onPaused(current: SyncTargetStatus, token: SyncTargetToken): SyncTargetStatus {
        if (!matches(current, token)) return current
        return current.copy(isSyncing = false, isPaused = true)
    }

    /** 恢复同步（清除暂停标记） */
    fun onResumed(current: SyncTargetStatus, token: SyncTargetToken): SyncTargetStatus {
        if (!matches(current, token)) return current
        return current.copy(isPaused = false)
    }

    /** 完整校验成功：推进已确认检查点与指纹 */
    fun onVerifiedSuccess(
        current: SyncTargetStatus,
        token: SyncTargetToken,
        verifiedAt: Long,
        verifiedFingerprint: String,
        message: String,
    ): SyncTargetStatus {
        if (!matches(current, token)) return current
        return current.copy(
            isSyncing = false,
            lastAttemptOutcome = SyncAttemptOutcome.VERIFIED_SUCCESS,
            lastAttemptMessage = message,
            lastVerifiedSyncAt = verifiedAt,
            lastVerifiedFingerprint = verifiedFingerprint,
        )
    }

    /** 部分读取降级：保留上一个已确认检查点，但标记本次为未完成 */
    fun onPartialRead(
        current: SyncTargetStatus,
        token: SyncTargetToken,
        message: String,
    ): SyncTargetStatus {
        if (!matches(current, token)) return current
        return current.copy(
            isSyncing = false,
            lastAttemptOutcome = SyncAttemptOutcome.PARTIAL_READ,
            lastAttemptMessage = message,
        )
    }

    /** 失败：保留上一个已确认检查点，标记本次失败 */
    fun onFailed(
        current: SyncTargetStatus,
        token: SyncTargetToken,
        message: String,
    ): SyncTargetStatus {
        if (!matches(current, token)) return current
        return current.copy(
            isSyncing = false,
            lastAttemptOutcome = SyncAttemptOutcome.FAILED,
            lastAttemptMessage = message,
        )
    }

    /** 跳过或取消：仅结束同步中状态，完整保留上次结果与已确认检查点 */
    fun onSkippedOrCancelled(
        current: SyncTargetStatus,
        token: SyncTargetToken,
    ): SyncTargetStatus {
        if (!matches(current, token)) return current
        return current.copy(isSyncing = false)
    }

    private fun matches(current: SyncTargetStatus, token: SyncTargetToken): Boolean =
        current.targetId == token.targetId && current.generation == token.generation
}
