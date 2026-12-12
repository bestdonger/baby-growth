package com.family.babygrowth

import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CheckupGrowthLinkMode
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.ui.care.sleepDurationMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CareMedicalDraftTest {
    @Test
    fun unchangedMinutesPreserveExactSleepDuration() {
        assertEquals(119_123L, sleepDurationMillis(119_123L, 1L))
        assertEquals(15_000L, sleepDurationMillis(15_000L, 1L))
        assertEquals(120_000L, sleepDurationMillis(119_123L, 2L))
        assertNull(sleepDurationMillis(null, null))
    }

    @Test
    fun staleSleepEditCannotReopenFinishedTimer() {
        val active = CareLog(id = 1, childId = 1, kind = CareKind.SLEEP, start = 1, syncId = "sleep", updatedAt = 10)
        val draft = active.copy(note = "修改备注")
        val finished = active.copy(end = 20, updatedAt = 21)
        assertTrue(BabyRepository.careEditConflicts(finished, draft, true, null))
        assertFalse(BabyRepository.careEditConflicts(active, draft, true, null))
        assertTrue(BabyRepository.careEditConflicts(active.copy(syncId = "other"), draft, true, null))
    }

    @Test
    fun solidDetailsOnlyCanStillMergeOverNewerBaseFields() {
        val meal = CareLog(id = 1, childId = 1, kind = CareKind.SOLID, start = 1, updatedAt = 10)
        val stored = meal.copy(note = "已同步", updatedAt = 20)
        assertFalse(BabyRepository.careEditConflicts(stored, meal, false, 10))
        assertTrue(BabyRepository.careEditConflicts(stored, meal, true, 10))
    }

    @Test
    fun checkupRejectsStaleRecordOrPhotosAndSurvivesClockRollback() {
        val stored = MedicalRecord(id = 1, childId = 1, day = 2, syncId = "visit", updatedAt = 20)
        val draft = stored.copy(title = "修改标题")
        val report = Photo(ownerType = Photo.MEDICAL, ownerId = 1, path = "report.jpg")
        assertNull(BabyRepository.checkupWriteTime(draft, stored.copy(updatedAt = 21), emptyList(), emptyList(), 30))
        assertNull(BabyRepository.checkupWriteTime(draft, stored.copy(syncId = "other"), emptyList(), emptyList(), 30))
        assertNull(BabyRepository.checkupWriteTime(draft, stored, listOf(report), emptyList(), 30))
        assertEquals(21L, BabyRepository.checkupWriteTime(draft, stored, listOf(report), listOf(report.path), 5))
    }

    @Test
    fun linkedCheckupMergesIndependentGrowthEditsAndRejectsConflictingWeight() {
        val original = GrowthRecord(childId = 1, day = 2, weightKg = 7.0, heightCm = 66.0, syncId = "growth")
        val stored = original.copy(weightKg = 7.2, updatedAt = 20)
        val mode = CheckupGrowthLinkMode.UpdateExisting(original.syncId, original = original)
        assertEquals(stored.copy(heightCm = 67.0), mode.merge(stored, 7.0, 67.0, null))
        assertNull(mode.merge(stored, 7.1, 66.0, null))
        assertEquals(stored, mode.merge(stored, 7.2, 66.0, null))
    }
}
