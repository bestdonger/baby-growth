package com.family.babygrowth

import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.VaccinationRecord
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineCatalog
import com.family.babygrowth.data.vaccine.VaccineCatalogLoader
import com.family.babygrowth.data.vaccine.VaccineScheduler
import com.family.babygrowth.work.VaccineReminderPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

class VaccineSchedulerTest {
    private lateinit var catalog: VaccineCatalog

    @Before
    fun setup() {
        val assetFile = File("src/main/assets/vaccines.json")
        catalog = VaccineCatalogLoader.fromJson(assetFile.readText())
    }

    @Test
    fun catalogHas2026DtApAndGirlHpv() {
        val girl = Child(id = 1, name = "小花", gender = "F", birthDay = LocalDate.of(2026, 1, 31).toEpochDay())
        val boy = Child(id = 2, name = "小明", gender = "M", birthDay = LocalDate.of(2026, 1, 31).toEpochDay())

        val girlPlans = VaccineScheduler.planFor(girl, catalog, emptyList(), emptySet(), LocalDate.of(2026, 2, 1))
        val boyPlans = VaccineScheduler.planFor(boy, catalog, emptyList(), emptySet(), LocalDate.of(2026, 2, 1))

        val dtapAges = girlPlans.filter { it.vaccine.id == "DTaP" }.map { it.dose.ageMonths }
        assertEquals(listOf(2, 4, 6, 18, 72), dtapAges)

        val hepb2 = girlPlans.first { it.key == "HepB#2" }
        assertEquals(LocalDate.of(2026, 2, 28), hepb2.plannedDate)

        assertTrue(girlPlans.any { it.vaccine.id == "HPV2" })
        assertFalse(boyPlans.any { it.vaccine.id == "HPV2" })
    }

    @Test
    fun delayedDoseShiftsNextDoseByMinInterval() {
        val birth = LocalDate.of(2026, 1, 1)
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())

        val doneDay = LocalDate.of(2026, 4, 15).toEpochDay()
        val rec = VaccinationRecord(childId = 1, doseKey = "DTaP#1", status = VaccinationRecord.DONE, doneDay = doneDay)
        val plans = VaccineScheduler.planFor(child, catalog, listOf(rec), emptySet(), LocalDate.of(2026, 4, 20))

        val d2 = plans.first { it.key == "DTaP#2" }
        assertEquals(LocalDate.of(2026, 5, 13), d2.plannedDate)
    }

    @Test
    fun crossVaccinePolioIntervalAppliesFromIpv2ToBopv1() {
        val birth = LocalDate.of(2026, 1, 1)
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())
        // IPV#2 在 4 月龄前一天（4月30日）才接种，bOPV#1 必须顺延至 4月30日 + 28天 = 5月28日
        val ipv2Done = LocalDate.of(2026, 4, 30)
        val rec = VaccinationRecord(childId = 1, doseKey = "IPV#2", status = VaccinationRecord.DONE, doneDay = ipv2Done.toEpochDay())
        val plans = VaccineScheduler.planFor(child, catalog, listOf(rec), emptySet(), LocalDate.of(2026, 5, 1))

        val bopv1 = plans.first { it.key == "bOPV#1" }
        assertEquals(ipv2Done.plusDays(28), bopv1.plannedDate)
    }

    @Test
    fun pentavalentReplacesPendingDosesButKeepsCompletedHistory() {
        val birth = LocalDate.of(2026, 1, 1)
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())
        val completedDtap1 = VaccinationRecord(
            childId = 1,
            doseKey = "DTaP#1",
            status = VaccinationRecord.DONE,
            doneDay = LocalDate.of(2026, 3, 2).toEpochDay(),
            location = "社区医院",
            batchNo = "B001",
        )
        val plans = VaccineScheduler.planFor(child, catalog, listOf(completedDtap1), setOf("PENTA", "HIB"), LocalDate.of(2026, 3, 10))

        assertEquals(4, plans.count { it.vaccine.id == "PENTA" })
        assertFalse(plans.any { it.vaccine.id == "IPV" })
        assertFalse(plans.any { it.vaccine.id == "bOPV" })
        assertFalse(plans.any { it.vaccine.id == "HIB" })
        // 已完成的 DTaP#1 必须保留可见，加上 6 岁的 DTaP#5
        val dtapDoses = plans.filter { it.vaccine.id == "DTaP" }.map { it.dose.n }
        assertEquals(listOf(1, 5), dtapDoses)
        assertEquals(DoseStatus.DONE, plans.first { it.key == "DTaP#1" }.status)
    }

    @Test
    fun expiredRota5ForOneYearOldIsNotOverdueAndExcludedFromReminders() {
        val birth = LocalDate.of(2025, 1, 1)
        val today = LocalDate.of(2026, 1, 15) // 1 岁多，已超过 32 周龄上限
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())

        val plans = VaccineScheduler.planFor(child, catalog, emptyList(), setOf("ROTA5"), today)
        val rotaPlans = plans.filter { it.vaccine.id == "ROTA5" }
        assertEquals(3, rotaPlans.size)
        assertTrue(rotaPlans.all { it.status == DoseStatus.EXPIRED })

        // 超龄剂次不应出现在补种提醒中
        val alerts = VaccineReminderPlanner.planNotifications(child, rotaPlans, 3, today, emptySet())
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun nextDueChoosesEarliestPlannedDateRegardlessOfAgeGroupOrder() {
        val birth = LocalDate.of(2026, 1, 1)
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())
        val records = listOf(
            VaccinationRecord(childId = 1, doseKey = "HepB#1", status = VaccinationRecord.DONE, doneDay = birth.toEpochDay()),
            // 出生卡介苗手动延后到 3 月龄（4月1日）
            VaccinationRecord(childId = 1, doseKey = "BCG#1", status = VaccinationRecord.PLANNED, plannedDay = birth.plusMonths(3).toEpochDay()),
        )
        val plans = VaccineScheduler.planFor(child, catalog, records, emptySet(), birth)
        val next = VaccineScheduler.nextDue(plans)
        assertNotNull(next)
        // 下一针应是 1 月龄的 HepB#2（2月1日），而不是排在最前面分组的 BCG#1（4月1日）
        assertEquals("HepB#2", next!!.key)
    }

    @Test
    fun fluFollowUpsAlignToAutumnSeason() {
        val birth = LocalDate.of(2026, 1, 15)
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())
        val plans = VaccineScheduler.planFor(child, catalog, emptyList(), setOf("FLU"), LocalDate.of(2026, 2, 1))
        val fluFollowUps = plans.filter { it.vaccine.id == "FLU" && it.dose.n >= 3 }
        assertTrue(fluFollowUps.isNotEmpty())
        assertTrue(fluFollowUps.all { it.plannedDate.monthValue == 10 })
    }

    @Test
    fun missedRotaFirstDoseExpiresSubsequentDosesToo() {
        val birth = LocalDate.of(2026, 1, 1)
        val today = LocalDate.of(2026, 4, 2) // 91天，超过 ROTA5#1 的 84 天上限，但未到 ROTA5#2 的 196 天上限
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())

        val plans = VaccineScheduler.planFor(child, catalog, emptyList(), setOf("ROTA5"), today)
        val rotaPlans = plans.filter { it.vaccine.id == "ROTA5" }
        assertEquals(3, rotaPlans.size)
        // 首剂未种且已超窗，后续第2、3剂也不应提示逾期/待补种
        assertTrue(rotaPlans.all { it.status == DoseStatus.EXPIRED })
    }

    @Test
    fun fluFollowUpsAlignToFirstEligibleAutumn() {
        // 2026-08-01 出生 -> 首剂 2027-02-01，第2剂 2027-03-01，间隔180天为 2027-08-28 -> 第3剂应落在 2027-10-01（而非跳过整年到 2028-10）
        val birth = LocalDate.of(2026, 8, 1)
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())
        val plans = VaccineScheduler.planFor(child, catalog, emptyList(), setOf("FLU"), LocalDate.of(2026, 9, 1))
        val flu3 = plans.first { it.key == "FLU#3" }
        assertEquals(LocalDate.of(2027, 10, 1), flu3.plannedDate)
    }

    @Test
    fun lateDailyReminderStillDeliversAndDeduplicates() {
        val birth = LocalDate.of(2026, 1, 1)
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())
        val records = listOf(
            VaccinationRecord(childId = 1, doseKey = "BCG#1", status = VaccinationRecord.DONE, doneDay = birth.toEpochDay()),
            VaccinationRecord(childId = 1, doseKey = "HepB#1", status = VaccinationRecord.DONE, doneDay = birth.toEpochDay()),
        )
        // 提前提醒 3 天，但 WorkManager 延迟一天在距离 2 月 1 日还有 2 天（1月30日）才运行
        val lateToday = LocalDate.of(2026, 1, 30)
        val plans = VaccineScheduler.planFor(child, catalog, records, emptySet(), lateToday, soonDays = 3)
        val firstRun = VaccineReminderPlanner.planNotifications(child, plans, daysBefore = 3, today = lateToday, alreadySentKeys = emptySet())
        assertEquals(1, firstRun.size)
        assertTrue(firstRun.first().content.contains("乙肝疫苗"))

        // 次日（仍有 1 天）带已发送键再跑，不应重复发送提前提醒
        val sent = firstRun.flatMap { it.dedupeKeys }.toSet()
        val secondRun = VaccineReminderPlanner.planNotifications(child, plans, daysBefore = 3, today = LocalDate.of(2026, 1, 31), alreadySentKeys = sent)
        assertTrue(secondRun.isEmpty())
    }
}
