package com.family.babygrowth

import com.family.babygrowth.data.DevelopmentalMilestoneCatalog
import com.family.babygrowth.data.MilestoneAgeStage
import com.family.babygrowth.data.MilestoneDomain
import com.family.babygrowth.data.db.DiaryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DevelopmentalMilestoneCatalogTest {

    @Test
    fun catalogIntegrity_hasUniqueIdsNonEmptyMetadataAndAllStagesCovered() {
        val items = DevelopmentalMilestoneCatalog.ITEMS
        assertTrue(items.size >= 25)
        assertEquals(items.size, items.map { it.id }.toSet().size)
        assertEquals("Every milestone must have a unique diaryTag", items.size, items.map { it.diaryTag }.toSet().size)
        assertTrue(items.all { it.title.isNotBlank() && it.diaryTag.isNotBlank() && it.sourceTag.isNotBlank() })
        MilestoneAgeStage.entries.forEach { stage ->
            assertTrue("Stage ${stage.id} should have items", DevelopmentalMilestoneCatalog.itemsForStage(stage).isNotEmpty())
        }
    }

    @Test
    fun recommendedStageForAge_mapsBoundaryAgesAccurately() {
        assertEquals(MilestoneAgeStage.M0_2, DevelopmentalMilestoneCatalog.recommendedStageForAge(0.5))
        assertEquals(MilestoneAgeStage.M3_4, DevelopmentalMilestoneCatalog.recommendedStageForAge(3.0))
        assertEquals(MilestoneAgeStage.M6, DevelopmentalMilestoneCatalog.recommendedStageForAge(6.0))
        assertEquals(MilestoneAgeStage.M8_9, DevelopmentalMilestoneCatalog.recommendedStageForAge(8.5))
        assertEquals(MilestoneAgeStage.M12, DevelopmentalMilestoneCatalog.recommendedStageForAge(12.0))
        assertEquals(MilestoneAgeStage.M15_18, DevelopmentalMilestoneCatalog.recommendedStageForAge(16.0))
        assertEquals(MilestoneAgeStage.M24, DevelopmentalMilestoneCatalog.recommendedStageForAge(24.0))
        assertEquals(MilestoneAgeStage.M30_36, DevelopmentalMilestoneCatalog.recommendedStageForAge(35.0))
        assertEquals(MilestoneAgeStage.M30_36, DevelopmentalMilestoneCatalog.recommendedStageForAge(48.0))
    }

    @Test
    fun matchAchievedEntry_matchesExactTagAndKeywordsAndReturnsEarliestEntry() {
        val zone = ZoneId.of("Asia/Shanghai")
        val birth = LocalDate.of(2025, 1, 1)
        val walkItem = DevelopmentalMilestoneCatalog.ITEMS.first { it.id == "motor_walk_alone" }
        val sitItem = DevelopmentalMilestoneCatalog.ITEMS.first { it.id == "motor_sit_alone" }

        val earlierWalk = DiaryEntry(
            id = 1L,
            childId = 1L,
            time = LocalDate.of(2026, 2, 10).atStartOfDay(zone).toInstant().toEpochMilli(),
            title = "迈出第一步",
            content = "自己走了三步",
            milestone = "第一次迈步",
        )
        val laterWalk = DiaryEntry(
            id = 2L,
            childId = 1L,
            time = LocalDate.of(2026, 3, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
            title = "走得很稳了",
            content = "满屋子走",
            milestone = "会走路啦",
        )

        val matchedWalk = DevelopmentalMilestoneCatalog.matchAchievedEntry(walkItem, listOf(laterWalk, earlierWalk))
        assertNotNull(matchedWalk)
        assertEquals(1L, matchedWalk!!.id)
        assertEquals("1岁1个月", DevelopmentalMilestoneCatalog.formatAchievedAge(birth.toEpochDay(), matchedWalk.time, zone))

        assertNull(DevelopmentalMilestoneCatalog.matchAchievedEntry(sitItem, listOf(earlierWalk)))

        val domainFiltered = DevelopmentalMilestoneCatalog.itemsForStage(MilestoneAgeStage.M15_18, MilestoneDomain.GROSS_MOTOR)
        assertTrue(domainFiltered.any { it.id == "motor_walk_alone" })
        assertTrue(domainFiltered.all { it.domain == MilestoneDomain.GROSS_MOTOR })

        // 反例防护：否定表述与歧义词不应误标为已达成
        val negativeSit = earlierWalk.copy(id = 10L, milestone = "还不会独坐")
        val assistedWalk = earlierWalk.copy(id = 11L, milestone = "扶着走路")
        val nightGrind = earlierWalk.copy(id = 12L, milestone = "夜里磨牙")
        val molarItem = DevelopmentalMilestoneCatalog.ITEMS.first { it.id == "tooth_first_molar" }
        assertNull(DevelopmentalMilestoneCatalog.matchAchievedEntry(sitItem, listOf(negativeSit)))
        assertNull(DevelopmentalMilestoneCatalog.matchAchievedEntry(walkItem, listOf(assistedWalk)))
        assertNull(DevelopmentalMilestoneCatalog.matchAchievedEntry(molarItem, listOf(nightGrind)))
    }
}
