package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodCodec
import com.family.babygrowth.data.SolidFoodItem
import com.family.babygrowth.data.SolidFoodLedger
import com.family.babygrowth.data.SolidLedgerFilter
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.db.CareLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SolidFoodLedgerTest {

    @Test
    fun legacyFreeTextLogsStayIntactAndSearchableWithoutFakeTagging() {
        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.SOLID, start = 1000L, end = 1000L, note = "强化铁米粉 20g"),
            CareLog(id = 2, childId = 1, kind = CareKind.SOLID, start = 2000L, end = 2000L, note = "蒸蛋黄 1/4 个"),
            CareLog(id = 3, childId = 1, kind = CareKind.MILK_UNUSED_FILTER_TEST, start = 3000L, end = 3000L, note = "非辅食"),
        )
        val snap = SolidFoodLedger.build(logs)
        assertEquals(2, snap.totalSolidMeals)
        assertTrue(snap.foods.isEmpty())
        assertEquals(2, snap.untaggedLegacyLogs.size)

        val searchEgg = SolidFoodLedger.filterAndSearch(snap, "蛋黄", SolidLedgerFilter.ALL)
        assertTrue(searchEgg.foods.isEmpty())
        assertEquals(1, searchEgg.untaggedLegacyLogs.size)
        assertEquals(2L, searchEgg.untaggedLegacyLogs.first().id)

        val searchMissing = SolidFoodLedger.filterAndSearch(snap, "芒果", SolidLedgerFilter.ALL)
        assertTrue(searchMissing.foods.isEmpty())
        assertTrue(searchMissing.untaggedLegacyLogs.isEmpty())
    }

    @Test
    fun reactionNullAndNoneAreDistinctAndNormalizationMergesEquivalentFoodNames() {
        val dNull = SolidDetails(items = listOf(SolidFoodItem("  Ａpple  ", true)), reaction = null, revisedAt = 10L)
        val dNone = SolidDetails(items = listOf(SolidFoodItem("apple", true)), reaction = SolidReaction.NONE, revisedAt = 10L)
        assertFalse(SolidFoodCodec.contentEquals(dNull, dNone))
        assertNotEquals(SolidFoodCodec.canonicalSignature(dNull), SolidFoodCodec.canonicalSignature(dNone))

        val encoded = SolidFoodCodec.encodeToJson(dNull)
        val decoded = SolidFoodCodec.decodeFromJson(encoded)
        assertEquals("Apple", decoded?.items?.first()?.name)
        assertNull(decoded?.reaction)

        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.SOLID, start = 1000L, end = 1000L, solidDetails = dNull),
            CareLog(id = 2, childId = 1, kind = CareKind.SOLID, start = 2000L, end = 2000L, solidDetails = dNone),
        )
        val snap = SolidFoodLedger.build(logs)
        assertEquals(1, snap.foods.size)
        val apple = snap.foods.first()
        assertEquals("Apple", apple.displayName)
        assertEquals(2, apple.mealCount)
        assertEquals(1000L, apple.firstTriedAt)
        assertEquals(2000L, apple.lastTriedAt)
        assertFalse(apple.hasAnyAdverseReaction)
    }

    @Test
    fun multiFoodMealReactionDoesNotBlameSingleFoodDirectly() {
        val logs = listOf(
            // 同餐吃南瓜 + 蛋黄，出现红疹 -> 两者都计入 sharedMealReactions，directReactions 为空
            CareLog(
                id = 1,
                childId = 1,
                kind = CareKind.SOLID,
                start = 1000L,
                end = 1000L,
                note = "晚饭后脸颊轻微发红",
                solidDetails = SolidDetails(
                    items = listOf(SolidFoodItem("南瓜", false), SolidFoodItem("蛋黄", true)),
                    reaction = SolidReaction.RASH,
                    revisedAt = 100L,
                ),
            ),
            // 单独吃蛋黄再次红疹 -> 蛋黄进入 directReactions，南瓜仍只在 sharedMealReactions
            CareLog(
                id = 2,
                childId = 1,
                kind = CareKind.SOLID,
                start = 2000L,
                end = 2000L,
                solidDetails = SolidDetails(
                    items = listOf(SolidFoodItem("蛋黄", false)),
                    reaction = SolidReaction.RASH,
                    revisedAt = 200L,
                ),
            ),
        )
        val snap = SolidFoodLedger.build(logs)
        assertEquals(2, snap.adverseMealCount) // 两餐各自记过红疹，按餐次去重而非按食材条数重复累计
        val pumpkin = snap.foods.first { it.displayName == "南瓜" }
        val yolk = snap.foods.first { it.displayName == "蛋黄" }

        assertEquals(1, pumpkin.mealCount)
        assertTrue(pumpkin.directReactions.isEmpty())
        assertEquals(1, pumpkin.sharedMealReactions.size)
        assertTrue(pumpkin.hasAnyAdverseReaction)

        assertEquals(2, yolk.mealCount)
        assertEquals(1, yolk.directReactions.size)
        assertEquals(1, yolk.sharedMealReactions.size)
    }

    @Test
    fun backfillEditDeleteRecalculatesFirstTriedAtAndHasTriedBefore() {
        val m1 = CareLog(
            id = 10,
            childId = 1,
            kind = CareKind.SOLID,
            start = 5000L,
            end = 5000L,
            solidDetails = SolidDetails(items = listOf(SolidFoodItem("胡萝卜", true)), revisedAt = 10L),
        )
        val mBackfill = CareLog(
            id = 11,
            childId = 1,
            kind = CareKind.SOLID,
            start = 2000L,
            end = 2000L,
            solidDetails = SolidDetails(items = listOf(SolidFoodItem("胡萝卜", false)), revisedAt = 20L),
        )
        val snapWithBackfill = SolidFoodLedger.build(listOf(m1, mBackfill))
        assertEquals(2000L, snapWithBackfill.foods.first().firstTriedAt)
        assertEquals(5000L, snapWithBackfill.foods.first().lastTriedAt)

        // 删除补录那条后，firstTriedAt 自动回落到 5000L
        val snapAfterDelete = SolidFoodLedger.build(listOf(m1))
        assertEquals(5000L, snapAfterDelete.foods.first().firstTriedAt)

        // hasTriedBefore 排除当前正在编辑的记录，并支持按选中餐次时间（beforeMillis）判断补录早于历史时的首次提示
        assertTrue(SolidFoodLedger.hasTriedBefore(listOf(m1), "胡萝卜"))
        assertFalse(SolidFoodLedger.hasTriedBefore(listOf(m1), "胡萝卜", excludeLogId = 10L))
        assertTrue(SolidFoodLedger.hasTriedBefore(listOf(m1, mBackfill), "胡萝卜", excludeLogId = 10L))
        assertFalse(SolidFoodLedger.hasTriedBefore(listOf(m1), "胡萝卜", beforeMillis = 2000L))
        assertTrue(SolidFoodLedger.hasTriedBefore(listOf(m1), "胡萝卜", beforeMillis = 6000L))
    }

    @Test
    fun reactionOnlyMealWithoutIngredientAppearsInReactionFilterAndNoneCountIsScoped() {
        val logs = listOf(
            CareLog(
                id = 1,
                childId = 1,
                kind = CareKind.SOLID,
                start = 1000L,
                end = 1000L,
                note = "",
                solidDetails = SolidDetails(items = emptyList(), reaction = SolidReaction.RASH, revisedAt = 10L),
            ),
            CareLog(
                id = 2,
                childId = 1,
                kind = CareKind.SOLID,
                start = 2000L,
                end = 2000L,
                solidDetails = SolidDetails(items = listOf(SolidFoodItem("南瓜", true)), reaction = SolidReaction.NONE, revisedAt = 20L),
            ),
            CareLog(
                id = 3,
                childId = 1,
                kind = CareKind.SOLID,
                start = 3000L,
                end = 3000L,
                solidDetails = SolidDetails(items = listOf(SolidFoodItem("南瓜", false)), reaction = null, revisedAt = 30L),
            ),
        )
        val snap = SolidFoodLedger.build(logs)
        assertEquals(1, snap.foods.single().explicitNoneMealCount)

        val reactionFiltered = SolidFoodLedger.filterAndSearch(snap, "", SolidLedgerFilter.WITH_REACTION)
        assertTrue(reactionFiltered.foods.isEmpty())
        assertEquals(1, reactionFiltered.untaggedLegacyLogs.size)
        assertEquals(1L, reactionFiltered.untaggedLegacyLogs.single().id)
    }

    @Test
    fun structuredFoodSearchMatchesOnlyFoodNameNotUnrelatedMealNotes() {
        val logs = listOf(
            CareLog(
                id = 1,
                childId = 1,
                kind = CareKind.SOLID,
                start = 1000L,
                end = 1000L,
                note = "原本想加蛋黄但没加",
                solidDetails = SolidDetails(items = listOf(SolidFoodItem("南瓜", true)), revisedAt = 10L),
            ),
            CareLog(
                id = 2,
                childId = 1,
                kind = CareKind.SOLID,
                start = 2000L,
                end = 2000L,
                note = "旧记录：尝试蛋黄 1/4 个",
                solidDetails = null,
            ),
        )
        val snap = SolidFoodLedger.build(logs)
        val res = SolidFoodLedger.filterAndSearch(snap, "蛋黄", SolidLedgerFilter.ALL)
        // 南瓜卡不应因备注里出现「蛋黄」而被误匹配；仅未标注旧备注命中
        assertTrue(res.foods.isEmpty())
        assertEquals(1, res.untaggedLegacyLogs.size)
        assertEquals(2L, res.untaggedLegacyLogs.single().id)
    }

    @Test
    fun latestTaggedMealItems_skipsUntaggedAndReturnsNewestMealFoods() {
        val olderTagged = CareLog(
            id = 1L,
            childId = 1L,
            kind = CareKind.SOLID,
            start = 1_000L,
            end = 1_000L,
            solidDetails = SolidDetails(items = listOf(SolidFoodItem("高铁米粉", true))),
        )
        val newestTagged = CareLog(
            id = 2L,
            childId = 1L,
            kind = CareKind.SOLID,
            start = 2_000L,
            end = 2_000L,
            solidDetails = SolidDetails(items = listOf(SolidFoodItem("高铁米粉", false), SolidFoodItem("南瓜", true))),
        )
        val newerUntagged = CareLog(
            id = 3L,
            childId = 1L,
            kind = CareKind.SOLID,
            start = 3_000L,
            end = 3_000L,
            note = "老版本未标注辅食",
        )
        val reused = SolidFoodLedger.latestTaggedMealItems(listOf(olderTagged, newerUntagged, newestTagged))
        assertEquals(listOf("高铁米粉", "南瓜"), reused.map { it.name })
    }

    private val CareKind.MILK_UNUSED_FILTER_TEST: String get() = CareKind.FORMULA
}
