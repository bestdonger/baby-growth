package com.family.babygrowth

import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.growth.GrowthMetric
import com.family.babygrowth.ui.growth.GrowthChartHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GrowthChartHelperTest {

    @Test
    fun buildPoints_sortsByAgeThenId_andComputesDeltaFromPrev() {
        val birthDay = 20_000L
        val records = listOf(
            GrowthRecord(id = 3, childId = 1, day = birthDay + 60, weightKg = 5.45, heightCm = 58.2, headCm = null),
            GrowthRecord(id = 1, childId = 1, day = birthDay + 30, weightKg = 4.20, heightCm = 54.0, headCm = null),
            GrowthRecord(id = 2, childId = 1, day = birthDay + 30, weightKg = 4.35, heightCm = null, headCm = null),
            // 出生前异常日期应被忽略
            GrowthRecord(id = 4, childId = 1, day = birthDay - 1, weightKg = 3.00, heightCm = 50.0, headCm = null),
        )

        val weightPts = GrowthChartHelper.buildPoints(records, birthDay, GrowthMetric.WEIGHT)
        assertEquals(3, weightPts.size)
        assertEquals(30, weightPts[0].ageDays)
        assertEquals(4.20, weightPts[0].value, 1e-6)
        assertNull(weightPts[0].deltaFromPrev)

        assertEquals(30, weightPts[1].ageDays)
        assertEquals(4.35, weightPts[1].value, 1e-6)
        assertEquals(0.15, weightPts[1].deltaFromPrev!!, 1e-6)

        assertEquals(60, weightPts[2].ageDays)
        assertEquals(5.45, weightPts[2].value, 1e-6)
        assertEquals(1.10, weightPts[2].deltaFromPrev!!, 1e-6)

        val heightPts = GrowthChartHelper.buildPoints(records, birthDay, GrowthMetric.HEIGHT)
        assertEquals(2, heightPts.size)
        assertEquals(4.2, heightPts[1].deltaFromPrev!!, 1e-6)
        assertEquals("较上次 +4.2 cm", GrowthChartHelper.formatDelta(GrowthMetric.HEIGHT, heightPts[1].deltaFromPrev!!))
        assertEquals("较上次 +1.10 kg", GrowthChartHelper.formatDelta(GrowthMetric.WEIGHT, weightPts[2].deltaFromPrev!!))
    }

    @Test
    fun nearestPointIndex_hitsClosestWithinThreshold_andReturnsNullWhenOutside() {
        val coords = listOf(
            100f to 200f,
            200f to 180f,
            300f to 120f,
        )

        assertEquals(0, GrowthChartHelper.nearestPointIndex(105f, 198f, coords, maxDistancePx = 40f))
        assertEquals(1, GrowthChartHelper.nearestPointIndex(180f, 180f, coords, maxDistancePx = 40f))
        assertEquals(2, GrowthChartHelper.nearestPointIndex(300f, 159f, coords, maxDistancePx = 40f))
        assertNull(GrowthChartHelper.nearestPointIndex(300f, 165f, coords, maxDistancePx = 40f))
        assertNull(GrowthChartHelper.nearestPointIndex(100f, 200f, emptyList(), maxDistancePx = 40f))
    }
}
