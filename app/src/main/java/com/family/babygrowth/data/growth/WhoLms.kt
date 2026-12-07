package com.family.babygrowth.data.growth

import android.content.Context
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

enum class GrowthMetric(val label: String, val unit: String, val assetFile: String) {
    WEIGHT("体重", "kg", "who/wfa.tsv"),
    HEIGHT("身长/身高", "cm", "who/lhfa.tsv"),
    HEAD("头围", "cm", "who/hcfa.tsv"),
}

data class LmsRow(val ageDays: Int, val l: Double, val m: Double, val s: Double)

data class GrowthAssessment(
    val zScore: Double,
    val percentile: Double, // 0..100
) {
    fun shortLabel(): String = "P${percentile.toInt().coerceIn(1, 99)}"
}

class WhoLmsTable(
    private val boys: List<LmsRow>,
    private val girls: List<LmsRow>,
) {
    fun maxAgeDays(): Int = minOf(boys.lastOrNull()?.ageDays ?: 0, girls.lastOrNull()?.ageDays ?: 0)

    fun lmsAt(gender: String, ageDays: Int): LmsRow? {
        val list = if (gender.equals("F", ignoreCase = true)) girls else boys
        if (list.isEmpty() || ageDays < 0 || ageDays > list.last().ageDays) return null
        val idx = list.binarySearch { it.ageDays.compareTo(ageDays) }
        if (idx >= 0) return list[idx]
        val insert = -idx - 1
        if (insert <= 0) return list.first()
        if (insert >= list.size) return list.last()
        val a = list[insert - 1]
        val b = list[insert]
        val t = (ageDays - a.ageDays).toDouble() / (b.ageDays - a.ageDays).toDouble()
        return LmsRow(
            ageDays = ageDays,
            l = a.l + (b.l - a.l) * t,
            m = a.m + (b.m - a.m) * t,
            s = a.s + (b.s - a.s) * t,
        )
    }

    fun valueForZ(gender: String, ageDays: Int, z: Double): Double? {
        val row = lmsAt(gender, ageDays) ?: return null
        return if (abs(row.l) < 1e-6) {
            row.m * exp(row.s * z)
        } else {
            val base = 1.0 + row.l * row.s * z
            if (base <= 0.0) null else row.m * base.pow(1.0 / row.l)
        }
    }

    fun assess(gender: String, ageDays: Int, value: Double): GrowthAssessment? {
        if (value <= 0.0) return null
        val row = lmsAt(gender, ageDays) ?: return null
        val z = if (abs(row.l) < 1e-6) {
            ln(value / row.m) / row.s
        } else {
            ((value / row.m).pow(row.l) - 1.0) / (row.l * row.s)
        }
        return GrowthAssessment(zScore = z, percentile = normalCdf(z) * 100.0)
    }

    companion object {
        // 标准正态 CDF，Abramowitz & Stegun 7.1.26，最大误差 < 1.5e-7
        fun normalCdf(z: Double): Double {
            val x = z / sqrt(2.0)
            val sign = if (x < 0) -1.0 else 1.0
            val ax = abs(x)
            val t = 1.0 / (1.0 + 0.3275911 * ax)
            val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * exp(-ax * ax)
            return 0.5 * (1.0 + sign * y)
        }

        // 对应 P3, P15, P50, P85, P97 的 Z 值
        val PERCENTILE_Z = listOf(
            "P3" to -1.88079,
            "P15" to -1.03643,
            "P50" to 0.0,
            "P85" to 1.03643,
            "P97" to 1.88079,
        )

        fun parse(stream: InputStream): WhoLmsTable {
            val boys = ArrayList<LmsRow>(1900)
            val girls = ArrayList<LmsRow>(1900)
            stream.bufferedReader().useLines { lines ->
                lines.drop(1).forEach { line ->
                    if (line.isBlank()) return@forEach
                    val p = line.split('\t')
                    if (p.size < 5) return@forEach
                    val row = LmsRow(p[1].toInt(), p[2].toDouble(), p[3].toDouble(), p[4].toDouble())
                    if (p[0] == "1") boys.add(row) else girls.add(row)
                }
            }
            return WhoLmsTable(boys, girls)
        }
    }
}

class WhoLmsRepository(private val context: Context) {
    private val cache = java.util.concurrent.ConcurrentHashMap<GrowthMetric, WhoLmsTable>()
    private val loadLock = Any()

    fun table(metric: GrowthMetric): WhoLmsTable {
        cache[metric]?.let { return it }
        return synchronized(loadLock) {
            cache[metric] ?: context.assets.open(metric.assetFile).use { WhoLmsTable.parse(it) }.also {
                cache[metric] = it
            }
        }
    }
}
