package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.audio.BoundSleepTarget
import com.family.babygrowth.data.audio.WhiteNoisePauseReason
import com.family.babygrowth.data.audio.WhiteNoisePlaybackStatus
import com.family.babygrowth.data.audio.WhiteNoiseState
import com.family.babygrowth.data.audio.WhiteNoiseTimerMode
import com.family.babygrowth.data.audio.WhiteNoiseTimerPolicy
import com.family.babygrowth.data.db.CareLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhiteNoisePolicyTest {

    @Test
    fun fixedAndFollowSleepDeadlines_respectPresetsAndAbsoluteTwoHourHardCap() {
        val start = 100_000L
        val hardLimit = start + WhiteNoiseTimerPolicy.MAX_SESSION_DURATION_MS

        assertEquals(
            start + 30 * 60_000L,
            WhiteNoiseTimerPolicy.computeDeadlineElapsedMs(start, WhiteNoiseTimerMode.FIXED_MINUTES, 30, hardLimit),
        )
        // Invalid preset falls back to default 30 min
        assertEquals(
            start + 30 * 60_000L,
            WhiteNoiseTimerPolicy.computeDeadlineElapsedMs(start, WhiteNoiseTimerMode.FIXED_MINUTES, 999, hardLimit),
        )
        // At minute 110, reselecting FOLLOW_SLEEP or 60m MUST still clamp to original 120m hardLimit (NOT 230m or 170m!)
        val atMin110 = start + 110 * 60_000L
        assertEquals(
            hardLimit,
            WhiteNoiseTimerPolicy.computeDeadlineElapsedMs(atMin110, WhiteNoiseTimerMode.FOLLOW_SLEEP, 30, hardLimit),
        )
        assertEquals(
            hardLimit,
            WhiteNoiseTimerPolicy.computeDeadlineElapsedMs(atMin110, WhiteNoiseTimerMode.FIXED_MINUTES, 60, hardLimit),
        )
    }

    @Test
    fun extend15MinutesAndResume_neverBypassOriginalAbsoluteHardLimit() {
        val start = 50_000L
        val hardLimit = start + 120 * 60_000L

        // At minute 110 with deadline already at hardLimit: +15m MUST stay at hardLimit (120m, NOT 135m!)
        val atMin110 = start + 110 * 60_000L
        val (dlAtCap, remAtCap) = WhiteNoiseTimerPolicy.computeExtendedDeadlineMs(
            nowElapsedMs = atMin110,
            currentDeadlineElapsedMs = hardLimit,
            pausedRemainingMs = null,
            sessionHardLimitElapsedMs = hardLimit,
            isPausedByUser = false,
        )
        assertEquals(hardLimit, dlAtCap)
        assertNull(remAtCap)

        // Playing at minute 110 with deadline at minute 115: +15m clamps to hardLimit (minute 120)
        val (dlClamped, _) = WhiteNoiseTimerPolicy.computeExtendedDeadlineMs(
            nowElapsedMs = atMin110,
            currentDeadlineElapsedMs = start + 115 * 60_000L,
            pausedRemainingMs = null,
            sessionHardLimitElapsedMs = hardLimit,
            isPausedByUser = false,
        )
        assertEquals(hardLimit, dlClamped)

        // Paused at minute 110 with 45m saved remaining: resume clamps to remaining 10m before hardLimit
        val resumedDeadline = WhiteNoiseTimerPolicy.computeResumedDeadlineMs(
            nowElapsedMs = atMin110,
            savedRemainingMs = 45 * 60_000L,
            sessionHardLimitElapsedMs = hardLimit,
        )
        assertEquals(hardLimit, resumedDeadline)

        // Paused past hardLimit: resume returns null (expired)
        assertNull(
            WhiteNoiseTimerPolicy.computeResumedDeadlineMs(
                nowElapsedMs = hardLimit + 1_000L,
                savedRemainingMs = 30 * 60_000L,
                sessionHardLimitElapsedMs = hardLimit,
            ),
        )

        // Already at absolute hardLimit -> canExtend15Minutes is false
        val atCapState = WhiteNoiseState(
            sessionId = 1L,
            status = WhiteNoisePlaybackStatus.PLAYING,
            timerMode = WhiteNoiseTimerMode.FIXED_MINUTES,
            deadlineElapsedMs = hardLimit,
            sessionHardLimitElapsedMs = hardLimit,
        )
        assertFalse(atCapState.canExtend15Minutes(atMin110))

        // Follow-sleep mode does not expose fixed +15m extend
        val followState = atCapState.copy(
            timerMode = WhiteNoiseTimerMode.FOLLOW_SLEEP,
            deadlineElapsedMs = start + 30 * 60_000L,
        )
        assertFalse(followState.canExtend15Minutes(start))
    }

    @Test
    fun focusResumeGuard_rejectsStaleSessionExpiredTimerAndBecomingNoisy() {
        val now = 200_000L
        val transientPaused = WhiteNoiseState(
            sessionId = 7L,
            status = WhiteNoisePlaybackStatus.PAUSED_TRANSIENT,
            pauseReason = WhiteNoisePauseReason.AUDIO_FOCUS_TRANSIENT,
            deadlineElapsedMs = now + 60_000L,
            sessionHardLimitElapsedMs = now + 120 * 60_000L,
        )
        assertTrue(WhiteNoiseTimerPolicy.shouldResumeAfterFocusGain(transientPaused, callbackSessionId = 7L, nowElapsedMs = now))
        assertFalse(WhiteNoiseTimerPolicy.shouldResumeAfterFocusGain(transientPaused, callbackSessionId = 6L, nowElapsedMs = now))
        assertFalse(WhiteNoiseTimerPolicy.shouldResumeAfterFocusGain(transientPaused, callbackSessionId = 7L, nowElapsedMs = now + 60_001L))

        val noisyPaused = transientPaused.copy(
            status = WhiteNoisePlaybackStatus.PAUSED_BY_USER,
            pauseReason = WhiteNoisePauseReason.BECOMING_NOISY,
        )
        assertFalse(WhiteNoiseTimerPolicy.shouldResumeAfterFocusGain(noisyPaused, callbackSessionId = 7L, nowElapsedMs = now))
    }

    @Test
    fun boundSleepMatcher_tracksBySyncIdAndDetectsCompletionDeletionAndOtherChild() {
        val bound = BoundSleepTarget(childId = 1L, careLogId = 42L, careLogSyncId = "sync-sleep-abc", childName = "团团")

        val activeRestored = CareLog(id = 99L, childId = 1L, kind = CareKind.SLEEP, start = 1000L, end = null, syncId = "sync-sleep-abc")
        assertTrue(WhiteNoiseTimerPolicy.isBoundSleepStillActive(bound, listOf(activeRestored)))
        assertTrue(bound.isSameTarget(BoundSleepTarget(1L, 99L, "sync-sleep-abc", "团团")))
        assertFalse(bound.isSameTarget(BoundSleepTarget(2L, 99L, "sync-sleep-abc", "二宝")))

        val ended = activeRestored.copy(end = 5000L)
        assertFalse(WhiteNoiseTimerPolicy.isBoundSleepStillActive(bound, listOf(ended)))

        val otherChild = activeRestored.copy(childId = 2L)
        assertFalse(WhiteNoiseTimerPolicy.isBoundSleepStillActive(bound, listOf(otherChild)))
        assertFalse(WhiteNoiseTimerPolicy.isBoundSleepStillActive(bound, emptyList()))
    }

    @Test
    fun fadeOutDurationAndFormatter_finishBeforeDeadline() {
        val deadline = 10_000L
        assertEquals(1_000L, WhiteNoiseTimerPolicy.millisUntilFadeOutStart(5_000L, deadline))
        assertEquals(0L, WhiteNoiseTimerPolicy.millisUntilFadeOutStart(6_000L, deadline))
        assertEquals(0L, WhiteNoiseTimerPolicy.millisUntilFadeOutStart(12_000L, deadline))

        assertEquals(4.0f, WhiteNoiseTimerPolicy.resolveFadeOutSeconds(2_000L, deadline), 0.01f)
        assertEquals(1.5f, WhiteNoiseTimerPolicy.resolveFadeOutSeconds(8_500L, deadline), 0.01f)
        assertEquals(0f, WhiteNoiseTimerPolicy.resolveFadeOutSeconds(10_500L, deadline), 0.001f)

        assertEquals("30:00", WhiteNoiseTimerPolicy.formatRemainingCompact(30 * 60_000L))
        assertEquals("00:05", WhiteNoiseTimerPolicy.formatRemainingCompact(4_200L))
        assertEquals("1:30:00", WhiteNoiseTimerPolicy.formatRemainingCompact(90 * 60_000L))
    }
}
