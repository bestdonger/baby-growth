package com.family.babygrowth

import com.family.babygrowth.data.growth.WhoLmsTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WhoLmsTest {

    private fun load(name: String): WhoLmsTable =
        File("src/main/assets/who/$name").inputStream().use { WhoLmsTable.parse(it) }

    @Test
    fun girlSixMonthWeightNearP50() {
        val wfa = load("wfa.tsv")
        val assess = wfa.assess("F", 183, 7.3)
        assertNotNull(assess)
        // WHO 女宝6月龄中位数约 7.3 kg，应在 P45~P55 之间
        assertTrue("Expected ~P50, got ${assess!!.percentile}", assess.percentile in 45.0..55.0)
    }

    @Test
    fun boyBirthMetricsNearP50() {
        val wfa = load("wfa.tsv")
        val lhfa = load("lhfa.tsv")
        val hcfa = load("hcfa.tsv")

        val w = wfa.assess("M", 0, 3.35)!!
        val h = lhfa.assess("M", 0, 49.9)!!
        val hc = hcfa.assess("M", 0, 34.5)!!

        assertTrue("weight P=${w.percentile}", w.percentile in 45.0..55.0)
        assertTrue("height P=${h.percentile}", h.percentile in 45.0..55.0)
        assertTrue("head P=${hc.percentile}", hc.percentile in 45.0..55.0)
    }

    @Test
    fun valueAndZScoreRoundTrip() {
        val wfa = load("wfa.tsv")
        for (z in listOf(-1.88, -1.0, 0.0, 1.0, 1.88)) {
            val v = wfa.valueForZ("F", 365, z)!!
            val back = wfa.assess("F", 365, v)!!
            assertEquals(z, back.zScore, 1e-4)
        }
    }
}
