package com.family.babygrowth.data

import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.data.db.VaccinationRecord
import com.family.babygrowth.data.growth.GrowthMetric
import com.family.babygrowth.data.growth.WhoLmsTable
import com.family.babygrowth.data.vaccine.DosePlan
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineCatalog
import com.family.babygrowth.data.vaccine.VaccineScheduler
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

@Serializable
data class CheckupQuestion(
    val id: String,
    val text: String,
    val checked: Boolean = false,
    val askedBySyncId: String? = null,
    val askedByLabel: String = "",
)

data class GrowthTrendSnapshot(
    val metric: GrowthMetric,
    val latestValue: Double?,
    val latestDay: Long?,
    val percentileLabel: String?,
    val deltaFromPrevText: String?,
)

data class CheckupSummaryData(
    val childName: String,
    val genderLabel: String,
    val birthDate: LocalDate,
    val generatedDate: LocalDate,
    val ageText: String,
    val daysOld: Long,
    val growthTrends: List<GrowthTrendSnapshot>,
    val vaccineDoneCount: Int,
    val vaccineActiveTotal: Int,
    val overdueDoses: List<DosePlan>,
    val dueSoonDoses: List<DosePlan>,
    val eruptedToothCount: Int,
    val latestToothText: String?,
    val solidTriedCount: Int,
    val solidReactionFoods: List<String>,
    val recentMedicalCount30d: Int,
    val recentFeverMaxTemp30d: Double?,
)

object CheckupSummaryBuilder {
    val QUICK_QUESTIONS = listOf(
        "奶量与辅食性状是否合适",
        "夜醒与作息睡眠规律",
        "维生素D / 铁剂等补剂",
        "大运动与精细动作发育",
        "出牙与口腔清洁护理",
        "大便性状与消化情况",
    )

    fun build(
        child: Child,
        growthRecords: List<GrowthRecord>,
        whoTables: Map<GrowthMetric, WhoLmsTable?>,
        vaccineCatalog: VaccineCatalog,
        vaccinationRecords: List<VaccinationRecord>,
        enabledVaccineOptions: Set<String>,
        teeth: List<ToothRecord>,
        solidLogs: List<CareLog>,
        medicalRecords: List<MedicalRecord>,
        today: LocalDate = LocalDate.now(),
    ): CheckupSummaryData {
        val birthDate = LocalDate.ofEpochDay(child.birthDay)
        val daysOld = ChronoUnit.DAYS.between(birthDate, today).coerceAtLeast(0L)
        val sortedGrowth = growthRecords.sortedWith(compareBy<GrowthRecord> { it.day }.thenBy { it.id })

        val growthTrends = listOf(GrowthMetric.WEIGHT, GrowthMetric.HEIGHT, GrowthMetric.HEAD).map { metric ->
            val points = sortedGrowth.mapNotNull { rec ->
                val v = when (metric) {
                    GrowthMetric.WEIGHT -> rec.weightKg
                    GrowthMetric.HEIGHT -> rec.heightCm
                    GrowthMetric.HEAD -> rec.headCm
                }?.takeIf { it.isFinite() && it > 0.0 }
                if (v != null) rec.day to v else null
            }
            val latest = points.lastOrNull()
            val prev = if (points.size >= 2) points[points.size - 2] else null
            val ageAtLatest = latest?.let { (it.first - child.birthDay).toInt().coerceAtLeast(0) }
            val pct = if (latest != null && ageAtLatest != null) {
                whoTables[metric]?.assess(child.gender, ageAtLatest, latest.second)?.shortLabel()
            } else null
            val deltaText = if (latest != null && prev != null) {
                val diff = latest.second - prev.second
                val sign = if (diff >= 0.0) "+" else ""
                val digits = if (metric == GrowthMetric.WEIGHT) "%.2f" else "%.1f"
                "较上次 $sign${String.format(Locale.US, digits, diff)} ${metric.unit}"
            } else null
            GrowthTrendSnapshot(
                metric = metric,
                latestValue = latest?.second,
                latestDay = latest?.first,
                percentileLabel = pct,
                deltaFromPrevText = deltaText,
            )
        }

        val plans = VaccineScheduler.planFor(
            child = child,
            catalog = vaccineCatalog,
            records = vaccinationRecords,
            enabledOptions = enabledVaccineOptions,
            today = today,
            soonDays = 14L,
        )
        val doneCount = plans.count { it.status == DoseStatus.DONE }
        val activeTotal = plans.count { it.status != DoseStatus.SKIPPED && it.status != DoseStatus.EXPIRED }
        val overdue = plans.filter { it.status == DoseStatus.OVERDUE }.sortedBy { it.plannedDate }
        val dueSoon = plans.filter { it.status == DoseStatus.DUE_SOON }.sortedBy { it.plannedDate }

        val validTeeth = teeth.filter { ToothCatalog.byKey(it.toothKey) != null }
        val latestTooth = validTeeth.maxWithOrNull(compareBy<ToothRecord> { it.eruptedDay }.thenBy { it.updatedAt })
        val latestToothText = latestTooth?.let { rec ->
            val def = ToothCatalog.byKey(rec.toothKey)
            if (def != null) "${def.fullName}（${Formatters.date(rec.eruptedDay)}）" else null
        }

        val ledger = SolidFoodLedger.build(solidLogs)
        val reactionFoods = ledger.foods.filter { it.hasAnyAdverseReaction }.map { it.displayName }

        val cutoff30d = today.minusDays(30).toEpochDay()
        val todayDay = today.toEpochDay()
        val recentMedical = medicalRecords.filter { it.day in cutoff30d..todayDay }
        val maxTemp30d = recentMedical
            .mapNotNull { it.illnessDetails?.tempC }
            .filter { it.isFinite() && it >= 34.0 }
            .maxOrNull()

        return CheckupSummaryData(
            childName = child.name,
            genderLabel = if (child.gender.equals("F", ignoreCase = true)) "女宝" else "男宝",
            birthDate = birthDate,
            generatedDate = today,
            ageText = Formatters.ageText(child.birthDay, today),
            daysOld = daysOld,
            growthTrends = growthTrends,
            vaccineDoneCount = doneCount,
            vaccineActiveTotal = activeTotal,
            overdueDoses = overdue,
            dueSoonDoses = dueSoon,
            eruptedToothCount = validTeeth.size,
            latestToothText = latestToothText,
            solidTriedCount = ledger.foods.size,
            solidReactionFoods = reactionFoods,
            recentMedicalCount30d = recentMedical.size,
            recentFeverMaxTemp30d = maxTemp30d,
        )
    }

    fun formatPlainText(
        summary: CheckupSummaryData,
        questions: List<CheckupQuestion>,
    ): String = buildString {
        appendLine("【${summary.childName} · 儿保体检一页总览】")
        appendLine("基本信息：${summary.genderLabel} · ${summary.ageText}（第 ${summary.daysOld} 天） · 出生 ${summary.birthDate} · 整理于 ${summary.generatedDate}")
        appendLine()
        appendLine("一、体格发育（WHO 参考）")
        summary.growthTrends.forEach { item ->
            val valueStr = if (item.latestValue != null) {
                val fmt = if (item.metric == GrowthMetric.WEIGHT) "%.2f" else "%.1f"
                val base = "${String.format(Locale.US, fmt, item.latestValue)} ${item.metric.unit}"
                val extras = listOfNotNull(
                    item.percentileLabel,
                    item.deltaFromPrevText,
                    item.latestDay?.let { Formatters.date(it) },
                )
                if (extras.isEmpty()) base else "$base（${extras.joinToString("，")}）"
            } else {
                "暂无记录"
            }
            appendLine("- ${item.metric.label}：$valueStr")
        }
        appendLine()
        appendLine("二、疫苗接种进度")
        appendLine("- 已接种：${summary.vaccineDoneCount} / ${summary.vaccineActiveTotal} 剂")
        if (summary.overdueDoses.isNotEmpty()) {
            val names = summary.overdueDoses.take(5).joinToString("、") { "${it.vaccine.name}第${it.dose.n}剂" }
            appendLine("- 待补种：${summary.overdueDoses.size} 剂（$names）")
        }
        if (summary.dueSoonDoses.isNotEmpty()) {
            val names = summary.dueSoonDoses.take(5).joinToString("、") { "${it.vaccine.name}第${it.dose.n}剂(${it.plannedDate})" }
            appendLine("- 14 天内应种：${summary.dueSoonDoses.size} 剂（$names）")
        }
        appendLine()
        appendLine("三、乳牙与辅食")
        val toothTail = summary.latestToothText?.let { "，最近一颗：$it" } ?: ""
        appendLine("- 已萌出乳牙：${summary.eruptedToothCount} / ${ToothCatalog.ALL.size} 颗$toothTail")
        val reactionTail = if (summary.solidReactionFoods.isEmpty()) {
            "暂无标记疑似反应食材"
        } else {
            "曾标记疑似反应：${summary.solidReactionFoods.joinToString("、")}"
        }
        appendLine("- 辅食已尝食材：${summary.solidTriedCount} 种（$reactionTail）")
        appendLine()
        appendLine("四、近 30 天就医与发热")
        val feverTail = summary.recentFeverMaxTemp30d?.let {
            "，最高记录体温 ${String.format(Locale.US, "%.1f", it)}℃"
        } ?: ""
        appendLine("- 就医/病程记录：${summary.recentMedicalCount30d} 条$feverTail")

        val pendingQuestions = questions.filter { !it.checked && it.text.isNotBlank() }
        if (pendingQuestions.isNotEmpty()) {
            appendLine()
            appendLine("五、本次待问医生清单")
            pendingQuestions.forEachIndexed { idx, q ->
                val askerSuffix = if (q.askedByLabel.isNotBlank()) "（${q.askedByLabel}问）" else ""
                appendLine("${idx + 1}. ${q.text.trim()}$askerSuffix")
            }
        }
    }.trimEnd()
}
