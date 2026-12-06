package com.family.babygrowth.data.audio

import com.family.babygrowth.data.db.CareLog

enum class WhiteNoisePlaybackStatus {
    STOPPED,
    STARTING,
    PLAYING,
    PAUSED_BY_USER,
    PAUSED_TRANSIENT,
    FADING_OUT;

    val isActiveOutput: Boolean
        get() = this == STARTING || this == PLAYING || this == FADING_OUT

    val shouldShowMiniBar: Boolean
        get() = this != STOPPED
}

enum class WhiteNoiseTimerMode {
    FIXED_MINUTES,
    FOLLOW_SLEEP,
}

enum class WhiteNoisePauseReason {
    NONE,
    USER,
    AUDIO_FOCUS_TRANSIENT,
    BECOMING_NOISY,
}

data class BoundSleepTarget(
    val childId: Long,
    val careLogId: Long,
    val careLogSyncId: String,
    val childName: String = "",
) {
    fun matches(log: CareLog): Boolean {
        if (log.childId != childId || log.end != null) return false
        if (careLogSyncId.isNotBlank() && log.syncId.isNotBlank()) {
            return log.syncId == careLogSyncId
        }
        return careLogId > 0L && log.id == careLogId
    }

    fun isSameTarget(other: BoundSleepTarget?): Boolean {
        if (other == null || childId != other.childId) return false
        if (careLogSyncId.isNotBlank() && other.careLogSyncId.isNotBlank()) {
            return careLogSyncId == other.careLogSyncId
        }
        return careLogId > 0L && careLogId == other.careLogId
    }
}

data class WhiteNoiseState(
    val sessionId: Long = 0L,
    val status: WhiteNoisePlaybackStatus = WhiteNoisePlaybackStatus.STOPPED,
    val sound: WhiteNoiseSound = WhiteNoiseSound.PINK,
    val volume: Float = WhiteNoiseSynthesizer.DEFAULT_VOLUME,
    val timerMode: WhiteNoiseTimerMode = WhiteNoiseTimerMode.FIXED_MINUTES,
    val selectedFixedMinutes: Int = WhiteNoiseTimerPolicy.DEFAULT_TIMER_MINUTES,
    val deadlineElapsedMs: Long? = null,
    val pausedRemainingMs: Long? = null,
    val sessionHardLimitElapsedMs: Long? = null,
    val boundSleep: BoundSleepTarget? = null,
    val pauseReason: WhiteNoisePauseReason = WhiteNoisePauseReason.NONE,
    val lastError: String? = null,
) {
    val isPlayingOrFading: Boolean get() = status.isActiveOutput

    fun remainingMillisAt(nowElapsedMs: Long): Long? = when (status) {
        WhiteNoisePlaybackStatus.STOPPED -> null
        WhiteNoisePlaybackStatus.PAUSED_BY_USER -> {
            val hardRem = sessionHardLimitElapsedMs?.let { (it - nowElapsedMs).coerceAtLeast(0L) }
            val pausedRem = pausedRemainingMs?.coerceAtLeast(0L)
            when {
                pausedRem != null && hardRem != null -> minOf(pausedRem, hardRem)
                else -> pausedRem ?: hardRem
            }
        }
        else -> {
            val effectiveDeadline = when {
                deadlineElapsedMs != null && sessionHardLimitElapsedMs != null ->
                    minOf(deadlineElapsedMs, sessionHardLimitElapsedMs)
                else -> deadlineElapsedMs ?: sessionHardLimitElapsedMs
            }
            effectiveDeadline?.let { (it - nowElapsedMs).coerceAtLeast(0L) }
        }
    }

    fun canExtend15Minutes(nowElapsedMs: Long): Boolean {
        if (status == WhiteNoisePlaybackStatus.STOPPED || status == WhiteNoisePlaybackStatus.FADING_OUT) return false
        if (timerMode != WhiteNoiseTimerMode.FIXED_MINUTES) return false
        val hardCap = sessionHardLimitElapsedMs ?: (nowElapsedMs + WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS)
        val maxRemaining = (hardCap - nowElapsedMs).coerceAtLeast(0L)
        val remaining = remainingMillisAt(nowElapsedMs) ?: return false
        return remaining + 1_000L < maxRemaining
    }
}

/**
 * 纯 Kotlin 白噪声定时、绝对 2 小时上限与睡眠绑定策略：
 * - 单次会话建立绝对硬上限 sessionHardLimitElapsedMs = start + 2h，贯穿切换定时、+15分延长、暂停与恢复，绝不突破 2 小时；
 * - 固定时长仅允许 15 / 30 / 45 / 60 分钟；随睡眠结束按 syncId 严格绑定单一宝宝睡眠记录。
 */
object WhiteNoiseTimerPolicy {
    val FIXED_PRESET_MINUTES: List<Int> = listOf(15, 30, 45, 60)
    const val DEFAULT_TIMER_MINUTES: Int = 30
    const val EXTEND_STEP_MINUTES: Int = 15
    const val MAX_SESSION_MINUTES: Int = 120
    const val MAX_SESSION_DURATION_MS: Long = MAX_SESSION_MINUTES * 60_000L
    const val FADE_OUT_WINDOW_MS: Long = 4_000L

    fun sanitizeFixedMinutes(minutes: Int): Int =
        if (minutes in FIXED_PRESET_MINUTES) minutes else DEFAULT_TIMER_MINUTES

    fun computeDeadlineElapsedMs(
        nowElapsedMs: Long,
        timerMode: WhiteNoiseTimerMode,
        fixedMinutes: Int,
        sessionHardLimitElapsedMs: Long? = null,
    ): Long {
        val hardLimit = sessionHardLimitElapsedMs ?: (nowElapsedMs + MAX_SESSION_DURATION_MS)
        val desired = when (timerMode) {
            WhiteNoiseTimerMode.FIXED_MINUTES -> {
                nowElapsedMs + (sanitizeFixedMinutes(fixedMinutes) * 60_000L).coerceIn(60_000L, MAX_SESSION_DURATION_MS)
            }
            WhiteNoiseTimerMode.FOLLOW_SLEEP -> hardLimit
        }
        return minOf(desired, hardLimit).coerceAtLeast(nowElapsedMs)
    }

    /**
     * 在当前截止点或暂停剩余时长基础上延长 15 分钟，并严格截断在原始会话绝对 2 小时硬上限内。
     */
    fun computeExtendedDeadlineMs(
        nowElapsedMs: Long,
        currentDeadlineElapsedMs: Long?,
        pausedRemainingMs: Long?,
        sessionHardLimitElapsedMs: Long?,
        isPausedByUser: Boolean,
    ): Pair<Long?, Long?> {
        val stepMs = EXTEND_STEP_MINUTES * 60_000L
        val hardLimit = sessionHardLimitElapsedMs ?: (nowElapsedMs + MAX_SESSION_DURATION_MS)
        val maxRemaining = (hardLimit - nowElapsedMs).coerceAtLeast(0L)
        return if (isPausedByUser) {
            val baseRem = (pausedRemainingMs ?: 0L).coerceIn(0L, maxRemaining)
            val nextRem = (baseRem + stepMs).coerceAtMost(maxRemaining)
            null to nextRem
        } else {
            val baseDeadline = minOf(currentDeadlineElapsedMs ?: nowElapsedMs, hardLimit).coerceAtLeast(nowElapsedMs)
            val nextDeadline = (baseDeadline + stepMs).coerceAtMost(hardLimit)
            nextDeadline to null
        }
    }

    /**
     * 恢复暂停播放时，按保留的剩余时长重建截止时间，且严格受原会话绝对硬上限约束。
     */
    fun computeResumedDeadlineMs(
        nowElapsedMs: Long,
        savedRemainingMs: Long,
        sessionHardLimitElapsedMs: Long?,
    ): Long? {
        val hardLimit = sessionHardLimitElapsedMs ?: (nowElapsedMs + MAX_SESSION_DURATION_MS)
        val maxRem = (hardLimit - nowElapsedMs).coerceAtLeast(0L)
        val effectiveRem = savedRemainingMs.coerceIn(0L, maxRem)
        if (effectiveRem <= 1_000L) return null
        return nowElapsedMs + effectiveRem
    }

    /**
     * 计算渐出持续秒数：正常 4.0 秒；若距截止点不足 4 秒则按剩余时长缩短，确保渐出严格在截止点前结束。
     */
    fun resolveFadeOutSeconds(nowElapsedMs: Long, deadlineElapsedMs: Long?): Float {
        val defaultSec = WhiteNoiseSynthesizer.FADE_OUT_SECONDS
        val deadline = deadlineElapsedMs ?: return defaultSec
        val remainingMs = (deadline - nowElapsedMs).coerceAtLeast(0L)
        if (remainingMs <= 80L) return 0f
        return (remainingMs / 1000f).coerceIn(0.08f, defaultSec)
    }

    fun millisUntilFadeOutStart(
        nowElapsedMs: Long,
        deadlineElapsedMs: Long?,
    ): Long? {
        val deadline = deadlineElapsedMs ?: return null
        val fadeStart = deadline - FADE_OUT_WINDOW_MS
        return (fadeStart - nowElapsedMs).coerceAtLeast(0L)
    }

    fun isExpired(nowElapsedMs: Long, deadlineElapsedMs: Long?): Boolean {
        val deadline = deadlineElapsedMs ?: return false
        return nowElapsedMs >= deadline
    }

    fun shouldResumeAfterFocusGain(
        state: WhiteNoiseState,
        callbackSessionId: Long,
        nowElapsedMs: Long,
    ): Boolean {
        if (state.sessionId != callbackSessionId || callbackSessionId <= 0L) return false
        if (state.status != WhiteNoisePlaybackStatus.PAUSED_TRANSIENT) return false
        if (state.pauseReason != WhiteNoisePauseReason.AUDIO_FOCUS_TRANSIENT) return false
        val effectiveLimit = when {
            state.deadlineElapsedMs != null && state.sessionHardLimitElapsedMs != null ->
                minOf(state.deadlineElapsedMs, state.sessionHardLimitElapsedMs)
            else -> state.deadlineElapsedMs ?: state.sessionHardLimitElapsedMs
        }
        if (isExpired(nowElapsedMs, effectiveLimit)) return false
        return true
    }

    fun isBoundSleepStillActive(
        bound: BoundSleepTarget,
        activeLogsForChild: List<CareLog>,
    ): Boolean = activeLogsForChild.any { bound.matches(it) }

    fun formatRemainingCompact(remainingMs: Long?): String {
        val ms = remainingMs ?: return ""
        val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            hours > 0L -> "%d:%02d:%02d".format(hours, mins, secs)
            else -> "%02d:%02d".format(mins, secs)
        }
    }
}
