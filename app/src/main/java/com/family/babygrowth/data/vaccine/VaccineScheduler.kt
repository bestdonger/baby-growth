package com.family.babygrowth.data.vaccine

import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.VaccinationRecord
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class DoseStatus {
    UPCOMING, // 未到期 (> soonDays)
    DUE_SOON, // 即将到期 (0..soonDays)
    OVERDUE,  // 待补种 (计划日 < 今天 且未超龄)
    EXPIRED,  // 超龄不可补种 (如五价轮状超过 32 周龄)
    DONE,     // 已接种
    SKIPPED,  // 已跳过
}

data class DosePlan(
    val key: String,
    val vaccine: VaccineDef,
    val dose: DoseDef,
    val totalDoses: Int,
    val plannedDate: LocalDate,
    val isManuallyScheduled: Boolean,
    val status: DoseStatus,
    val record: VaccinationRecord?,
    val daysUntilDue: Long, // 负数表示已超期天数
)

object VaccineScheduler {
    const val DEFAULT_SOON_DAYS = 7L

    fun planFor(
        child: Child,
        catalog: VaccineCatalog,
        records: List<VaccinationRecord>,
        enabledOptions: Set<String>,
        today: LocalDate = LocalDate.now(),
        soonDays: Long = DEFAULT_SOON_DAYS,
    ): List<DosePlan> {
        val birthDate = LocalDate.ofEpochDay(child.birthDay)
        val recordMap = records.associateBy { it.doseKey }
        // 跨疫苗前置剂次锚点表（如 IPV#2 -> bOPV#1）
        val anchorByDoseKey = mutableMapOf<String, LocalDate>()
        val results = mutableListOf<DosePlan>()

        for (v in catalog.vaccines) {
            val genderOk = v.gender == null || v.gender.equals(child.gender, ignoreCase = true)
            val optionOk = v.optionKey == null || v.optionKey in enabledOptions
            var prevAnchor: LocalDate? = null
            var seriesMissedStart = false

            for (d in v.doses) {
                val key = "${v.id}#${d.n}"
                val rec = recordMap[key]
                val isCompleted = rec?.status == VaccinationRecord.DONE
                val isReplaced = v.isReplaced(d.n, enabledOptions)

                // 已接种的历史剂次即使后续切换替代方案/取消选项也保持可见，避免丢失接种凭证
                val include = if (isCompleted) {
                    true
                } else {
                    genderOk && optionOk && !isReplaced
                }
                if (!include) continue

                val byAge = birthDate
                    .plusMonths(d.ageMonths.toLong())
                    .plusDays(d.ageDays.toLong())

                val predecessorAnchor = when {
                    d.afterDose != null -> anchorByDoseKey[d.afterDose] ?: recordMap[d.afterDose]?.doneDay?.let(LocalDate::ofEpochDay)
                    else -> prevAnchor
                }
                val byInterval = if (d.minIntervalDays > 0 && predecessorAnchor != null) {
                    predecessorAnchor.plusDays(d.minIntervalDays.toLong())
                } else {
                    null
                }

                val earliestValid = if (byInterval != null && byInterval.isAfter(byAge)) byInterval else byAge
                var autoPlanned = earliestValid
                if (d.seasonalMonth != null) {
                    autoPlanned = alignToSeasonMonth(autoPlanned, d.seasonalMonth)
                }

                val manualPlanned = rec?.plannedDay?.let(LocalDate::ofEpochDay)
                // 手动预约日期不得早于最小月龄与前序剂次最小间隔
                val planned = manualPlanned?.let { if (it.isBefore(earliestValid)) earliestValid else it } ?: autoPlanned

                val anchor = rec?.takeIf { it.status == VaccinationRecord.DONE }?.doneDay
                    ?.let(LocalDate::ofEpochDay)
                    ?: planned
                prevAnchor = anchor
                anchorByDoseKey[key] = anchor

                val daysUntil = ChronoUnit.DAYS.between(today, planned)
                val maxEligibleDate = d.maxAgeDays?.let { birthDate.plusDays(it.toLong()) }
                val pastAgeLimitToday = maxEligibleDate != null && today.isAfter(maxEligibleDate)
                val plannedAfterMaxAge = maxEligibleDate != null && planned.isAfter(maxEligibleDate)
                val isAgeExpired = seriesMissedStart || pastAgeLimitToday || plannedAfterMaxAge

                val status = when (rec?.status) {
                    VaccinationRecord.DONE -> DoseStatus.DONE
                    VaccinationRecord.SKIPPED -> DoseStatus.SKIPPED
                    else -> when {
                        isAgeExpired -> DoseStatus.EXPIRED
                        daysUntil < 0 -> DoseStatus.OVERDUE
                        daysUntil <= soonDays -> DoseStatus.DUE_SOON
                        else -> DoseStatus.UPCOMING
                    }
                }
                // 若有严格起始窗口的首剂/前序剂已超龄（含跳过或手动预约到超龄日期），后续剂次亦同步阻断
                if (rec?.status != VaccinationRecord.DONE && isAgeExpired) {
                    seriesMissedStart = true
                }

                results.add(
                    DosePlan(
                        key = key,
                        vaccine = v,
                        dose = d,
                        totalDoses = v.doses.size,
                        plannedDate = planned,
                        isManuallyScheduled = manualPlanned != null,
                        status = status,
                        record = rec,
                        daysUntilDue = daysUntil,
                    )
                )
            }
        }

        return results.sortedWith(
            compareBy<DosePlan>({ it.dose.ageMonths }, { it.dose.ageDays }, { it.plannedDate }, { !it.vaccine.free }, { it.vaccine.id })
        )
    }

    /** 按实际计划日期选出最早待接种的「下一针」（不受月龄展示分组顺序影响） */
    fun nextDue(plans: List<DosePlan>): DosePlan? =
        plans.filter {
            it.status == DoseStatus.OVERDUE || it.status == DoseStatus.DUE_SOON || it.status == DoseStatus.UPCOMING
        }.minWithOrNull(compareBy<DosePlan>({ it.plannedDate }, { it.dose.ageMonths }, { it.key }))

    private fun alignToSeasonMonth(earliest: LocalDate, targetMonth: Int): LocalDate {
        if (earliest.monthValue == targetMonth) return earliest
        val candidate = LocalDate.of(earliest.year, targetMonth, 1)
        return if (!candidate.isBefore(earliest)) candidate else LocalDate.of(earliest.year + 1, targetMonth, 1)
    }

    fun ageGroupLabel(ageMonths: Int): String = when {
        ageMonths == 0 -> "出生时"
        ageMonths < 12 -> "${ageMonths}月龄"
        ageMonths % 12 == 0 -> "${ageMonths / 12}周岁"
        else -> "${ageMonths}月龄（${ageMonths / 12}岁${ageMonths % 12}个月）"
    }
}
