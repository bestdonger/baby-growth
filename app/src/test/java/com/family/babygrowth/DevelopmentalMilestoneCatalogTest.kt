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

    @Test
    fun timelineItems_sortedChronologicallyAndSupportsDomainAndUnachievedFilters() {
        val all = DevelopmentalMilestoneCatalog.timelineItems()
        assertEquals(DevelopmentalMilestoneCatalog.ITEMS.size, all.size)
        assertTrue(all.all { it.typicalSortMonth in 0.5..36.0 })
        assertTrue(all.all { it.compactWindowText.isNotBlank() && it.compactWindowText.length <= 10 })

        // 单调非降序排列
        for (i in 1 until all.size) {
            assertTrue(
                "Expected ${all[i - 1].id} (${all[i - 1].typicalSortMonth}) <= ${all[i].id} (${all[i].typicalSortMonth})",
                all[i - 1].typicalSortMonth <= all[i].typicalSortMonth,
            )
        }
        // 20 颗乳牙萌齐 (28.5m) 应排在 30-36 月 (33.0m) 之前
        val idxAllTeeth = all.indexOfFirst { it.id == "tooth_all_20_primary" }
        val idxConversation = all.indexOfFirst { it.id == "lang_conversation" }
        assertTrue(idxAllTeeth in 0 until idxConversation)

        // 领域筛选
        val teething = DevelopmentalMilestoneCatalog.timelineItems(domain = MilestoneDomain.TEETHING)
        assertEquals(3, teething.size)
        assertTrue(teething.all { it.domain == MilestoneDomain.TEETHING })

        // 待记录筛选
        val achieved = setOf("social_first_smile", "motor_roll_over")
        val unachieved = DevelopmentalMilestoneCatalog.timelineItems(onlyUnachieved = true, achievedIds = achieved)
        assertEquals(all.size - 2, unachieved.size)
        assertTrue(unachieved.none { it.id in achieved })
    }

    @Test
    fun currentAgeMarkerInsertionIndex_placesDividerAccurately() {
        val all = DevelopmentalMilestoneCatalog.timelineItems()
        assertEquals(0, DevelopmentalMilestoneCatalog.currentAgeMarkerInsertionIndex(all, 0.5))

        val idx55 = DevelopmentalMilestoneCatalog.currentAgeMarkerInsertionIndex(all, 5.5)
        assertTrue(all[idx55 - 1].typicalSortMonth < 5.5)
        assertTrue(all[idx55].typicalSortMonth >= 5.5)
        assertEquals("social_solid_food", all[idx55].id)

        val idx125 = DevelopmentalMilestoneCatalog.currentAgeMarkerInsertionIndex(all, 12.5)
        assertEquals(12.5, all[idx125].typicalSortMonth, 0.001)

        assertEquals(all.size, DevelopmentalMilestoneCatalog.currentAgeMarkerInsertionIndex(all, 35.0))

        // 回归验证：2025-01-01 出生 -> 2025-07-02 显示「6个月1天」，calendarAgeMonthsAt 应 >= 6.0，分隔线排在「6月」之后
        val birth = LocalDate.of(2025, 1, 1)
        val focus = LocalDate.of(2025, 7, 2)
        val calAge = DevelopmentalMilestoneCatalog.calendarAgeMonthsAt(birth.toEpochDay(), focus.toEpochDay())
        assertTrue("Expected calendarAgeMonthsAt >= 6.0, got $calAge", calAge >= 6.0)
        val idxAfter6m = DevelopmentalMilestoneCatalog.currentAgeMarkerInsertionIndex(all, calAge)
        assertTrue(all[idxAfter6m - 1].typicalSortMonth <= 6.0)
        assertTrue(all[idxAfter6m].typicalSortMonth > 6.0)
    }

    @Test
    fun timelineFormattingHelpers_formatTicksAndCompactAgesCleanly() {
        assertEquals("1.5月", DevelopmentalMilestoneCatalog.formatMonthTick(1.5))
        assertEquals("3月", DevelopmentalMilestoneCatalog.formatMonthTick(3.0))
        assertEquals("12.5月", DevelopmentalMilestoneCatalog.formatMonthTick(12.5))

        val birth = LocalDate.of(2025, 1, 1)
        assertEquals("出生前", DevelopmentalMilestoneCatalog.formatAgeAtEpochDay(birth.toEpochDay(), birth.minusDays(2).toEpochDay()))
        assertEquals("20天", DevelopmentalMilestoneCatalog.formatAgeAtEpochDay(birth.toEpochDay(), birth.plusDays(20).toEpochDay()))
        assertEquals("5个月18天", DevelopmentalMilestoneCatalog.formatAgeAtEpochDay(birth.toEpochDay(), birth.plusMonths(5).plusDays(18).toEpochDay()))
        assertEquals("1岁2个月", DevelopmentalMilestoneCatalog.formatAgeAtEpochDay(birth.toEpochDay(), birth.plusYears(1).plusMonths(2).toEpochDay()))

        val zone = ZoneId.of("Asia/Shanghai")
        val ms6m18d = birth.plusMonths(6).plusDays(18).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("6月18天", DevelopmentalMilestoneCatalog.formatCompactAchievedAge(birth.toEpochDay(), ms6m18d, zone))
        val ms1y2m = birth.plusYears(1).plusMonths(2).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("1岁2月", DevelopmentalMilestoneCatalog.formatCompactAchievedAge(birth.toEpochDay(), ms1y2m, zone))
    }
}
