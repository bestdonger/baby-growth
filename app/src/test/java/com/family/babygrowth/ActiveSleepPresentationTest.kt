package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.ui.home.ActiveSleepPresentation
import com.family.babygrowth.ui.home.HomeSleepBannerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveSleepPresentationTest {

    @Test
    fun zeroOneAndMultipleTimersChooseCorrectAction() {
        val now = 10_000_000L

        val loading = ActiveSleepPresentation.resolve(childId(1), activeTimers = null)
        assertEquals(HomeSleepBannerMode.Loading, loading.mode)
        assertFalse(loading.canStartInstantSleep)

        val none = ActiveSleepPresentation.resolve(childId(1), activeTimers = emptyList())
        assertEquals(HomeSleepBannerMode.LastFeed, none.mode)
        assertTrue(none.canStartInstantSleep)

        val t1 = CareLog(id = 42L, childId = 1L, kind = CareKind.SLEEP, start = now - 1_800_000L, end = null)
        val single = ActiveSleepPresentation.resolve(childId(1), activeTimers = listOf(t1))
        assertFalse(single.canStartInstantSleep)
        val singleMode = single.mode as HomeSleepBannerMode.SingleActive
        assertEquals(42L, singleMode.timer.id)
        assertEquals(1_800_000L, ActiveSleepPresentation.elapsedMillis(singleMode.timer.start, now))

        val t2 = CareLog(id = 43L, childId = 1L, kind = CareKind.SLEEP, start = now - 600_000L, end = null)
        val multiple = ActiveSleepPresentation.resolve(childId(1), activeTimers = listOf(t1, t2))
        assertFalse(multiple.canStartInstantSleep)
        val multiMode = multiple.mode as HomeSleepBannerMode.MultipleActive
        assertEquals(2, multiMode.count)
    }

    @Test
    fun childSwitchRejectsStaleRowsAndIgnoresEndedRowsForSameChild() {
        val now = 10_000_000L
        val otherChildTimer = CareLog(id = 10L, childId = 2L, kind = CareKind.SLEEP, start = now - 300_000L, end = null)
        val staleEmission = ActiveSleepPresentation.resolve(
            expectedChildId = 1L,
            activeTimers = listOf(otherChildTimer),
        )
        assertEquals(HomeSleepBannerMode.Loading, staleEmission.mode)
        assertFalse(staleEmission.canStartInstantSleep)

        val endedTimer = CareLog(id = 11L, childId = 1L, kind = CareKind.SLEEP, start = now - 600_000L, end = now - 100_000L)
        val resolved = ActiveSleepPresentation.resolve(
            expectedChildId = 1L,
            activeTimers = listOf(endedTimer),
        )
        assertEquals(HomeSleepBannerMode.LastFeed, resolved.mode)
        assertTrue(resolved.canStartInstantSleep)
    }

    @Test
    fun overnightOver24hAndFutureStartUseSafeAbsoluteElapsedTime() {
        // 23:30 -> 次日 03:00（跨午夜 3.5 小时 = 210 分钟）
        val start2330 = 1_700_000_000_000L
        val now0300 = start2330 + 210L * 60_000L
        val overnight = CareLog(id = 1L, childId = 1L, kind = CareKind.SLEEP, start = start2330, end = null)
        val resOvernight = ActiveSleepPresentation.resolve(1L, listOf(overnight))
        val singleOvernight = resOvernight.mode as HomeSleepBannerMode.SingleActive
        assertEquals(210L * 60_000L, ActiveSleepPresentation.elapsedMillis(singleOvernight.timer.start, now0300))
        assertEquals("3小时30分", ActiveSleepPresentation.formatElapsedDuration(210L * 60_000L))

        // 超过 24 小时
        val over24h = 26L * 3_600_000L + 15L * 60_000L
        assertEquals(over24h, ActiveSleepPresentation.elapsedMillis(start2330, start2330 + over24h))
        assertEquals("26小时15分", ActiveSleepPresentation.formatElapsedDuration(over24h))

        // 未来时间戳钳位为 0
        val futureTimer = CareLog(id = 2L, childId = 1L, kind = CareKind.SLEEP, start = now0300 + 120_000L, end = null)
        val resFuture = ActiveSleepPresentation.resolve(1L, listOf(futureTimer))
        val singleFuture = resFuture.mode as HomeSleepBannerMode.SingleActive
        assertEquals(0L, ActiveSleepPresentation.elapsedMillis(singleFuture.timer.start, now0300))
    }

    private fun childId(id: Long): Long = id
}
