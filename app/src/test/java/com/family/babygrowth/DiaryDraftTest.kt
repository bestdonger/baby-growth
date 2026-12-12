package com.family.babygrowth

import com.family.babygrowth.data.BabyRepository
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.diaryPhotos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiaryDraftTest {
    private val base = DiaryEntry(id = 7, childId = 1, time = 100, title = " 初稿 ", content = "正文")

    @Test fun preservesSyncedTextWhenEditingAnotherField() {
        val latest = base.copy(title = "新标题", milestone = "第一次")
        val draft = base.copy(title = "初稿", content = "补充")
        assertEquals(latest.copy(content = "补充"), BabyRepository.mergeDiaryText(base, draft, latest))
    }

    @Test fun complementaryDeletionsRequireSurvivingMedia() {
        val merged = requireNotNull(BabyRepository.mergeDiaryText(base, base.copy(title = ""), base.copy(content = "")))
        assertEquals(false, BabyRepository.hasDiaryText(merged))
        assertEquals(true, BabyRepository.hasDiaryText(merged.copy(milestone = "第一步")))
    }

    @Test fun historicalRepeatedPathsRetainTheirDatesWhenAddingAnotherPhoto() {
        val existing = listOf("a", "a")
        val paths = BabyRepository.mergeEditedPhotoPaths(existing, listOf("b", "b"), emptySet())
        val old = listOf(100L, 200L).map { Photo(id = it, ownerType = Photo.DIARY, ownerId = 7, path = "a", capturedAt = it) }
        assertEquals(listOf(100L, 200L, null), diaryPhotos(7, paths, old, emptyMap()).map { it.capturedAt })
        val mixed = listOf(old.first(), old.first().copy(id = 3, path = "b"), old.last())
        val retained = requireNotNull(BabyRepository.retainDiaryPhotos(mixed, setOf(old.first())))
        assertEquals(listOf("b", "a"), retained.map { it.path })
        assertEquals(200L, diaryPhotos(7, retained.map { it.path }, retained, emptyMap()).last().capturedAt)
        assertEquals(retained, BabyRepository.retainDiaryPhotos(mixed, setOf(old.first().copy(capturedAt = null))))
        assertNull(BabyRepository.retainDiaryPhotos(mixed, setOf(old.first().copy(id = 99))))
    }

    @Test fun rejectsDivergentTextButAcceptsIdenticalEdits() {
        val latest = base.copy(content = "甲")
        assertNull(BabyRepository.mergeDiaryText(base, base.copy(content = "乙"), latest))
        assertEquals(latest, BabyRepository.mergeDiaryText(base, latest, latest))
    }
}
