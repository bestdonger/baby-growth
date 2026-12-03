package com.family.babygrowth

import com.family.babygrowth.data.IllnessCodec
import com.family.babygrowth.data.IllnessDetails
import com.family.babygrowth.data.IllnessHelper
import com.family.babygrowth.data.MeasureSite
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.MedicalRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class IllnessTimelineTest {

    @Test
    fun temperatureParserAndCodecValidateBoundsAndRoundTrip() {
        assertEquals(38.6, IllnessCodec.parseTempInput("38.6")!!, 0.001)
        assertEquals(38.6, IllnessCodec.parseTempInput(" 38，62 ")!!, 0.001)
        assertNull(IllnessCodec.parseTempInput("33.9"))
        assertNull(IllnessCodec.parseTempInput("43.1"))
        assertNull(IllnessCodec.parseTempInput("abc"))

        val raw = IllnessDetails(
            eventTime = 1_700_000_000_000L,
            tempC = 38.56,
            measureSite = "ear",
            medName = "  布洛芬 ",
            medDose = " 2.5ml ",
            symptoms = listOf("咳嗽", "咳嗽", " 流涕鼻塞 ", ""),
            revisedAt = 12345L,
        )
        val encoded = IllnessCodec.encodeToJson(raw)
        assertNotNull(encoded)
        val decoded = IllnessCodec.decodeFromJson(encoded)
        assertNotNull(decoded)
        assertEquals(38.6, decoded!!.tempC!!, 0.001)
        assertEquals(MeasureSite.EAR, decoded.measureSite)
        assertEquals("布洛芬", decoded.medName)
        assertEquals("2.5ml", decoded.medDose)
        assertEquals(listOf("咳嗽", "流涕鼻塞"), decoded.symptoms)
        assertEquals(12345L, decoded.revisedAt)
    }

    @Test
    fun handoverSummaryRespects24HourWindowAndHidesOnHealthyReadings() {
        val now = 1_750_000_000_000L
        val hour = 3_600_000L

        // 健康体温且无用药 -> 首页交接条不出现
        val healthyRec = MedicalRecord(
            id = 1,
            childId = 1,
            day = 20000,
            kind = MedicalRecord.ILLNESS,
            illnessDetails = IllnessDetails(eventTime = now - 2 * hour, tempC = 36.7, measureSite = MeasureSite.EAR),
        )
        assertNull(IllnessHelper.activeHandoverSummary(listOf(healthyRec), now))

        // 超过 24 小时前的高热 -> 自动隐藏
        val staleFever = MedicalRecord(
            id = 2,
            childId = 1,
            day = 19999,
            kind = MedicalRecord.ILLNESS,
            illnessDetails = IllnessDetails(eventTime = now - 24 * hour - 60_000L, tempC = 39.0, medName = "布洛芬", medDose = "2.5ml"),
        )
        assertNull(IllnessHelper.activeHandoverSummary(listOf(staleFever), now))

        // 未来 30 秒事件绝不进入交接条或曲线
        val futureFever = MedicalRecord(
            id = 5,
            childId = 1,
            day = 20000,
            kind = MedicalRecord.ILLNESS,
            illnessDetails = IllnessDetails(eventTime = now + 30_000L, tempC = 39.2, medName = "布洛芬"),
        )
        assertNull(IllnessHelper.activeHandoverSummary(listOf(futureFever), now))
        assertTrue(IllnessHelper.temperatureSeries(listOf(futureFever), now, 24).isEmpty())

        // 23h59m 前的高热 + 4h12m 前用药 -> 首页展示准确耗时
        val feverRec = MedicalRecord(
            id = 3,
            childId = 1,
            day = 20000,
            kind = MedicalRecord.ILLNESS,
            illnessDetails = IllnessDetails(eventTime = now - 45 * 60_000L, tempC = 38.4, measureSite = MeasureSite.FOREHEAD),
        )
        val medRec = MedicalRecord(
            id = 4,
            childId = 1,
            day = 20000,
            kind = MedicalRecord.ILLNESS,
            illnessDetails = IllnessDetails(eventTime = now - (4 * 60 + 12) * 60_000L, medName = "布洛芬", medDose = "2.5ml"),
        )
        val summary = IllnessHelper.activeHandoverSummary(listOf(staleFever, feverRec, medRec), now)
        assertNotNull(summary)
        assertEquals(38.4, summary!!.latestTempC!!, 0.001)
        assertEquals(45L, summary.elapsedTempMinutes(now))
        assertEquals("布洛芬", summary.latestMedName)
        assertEquals("2.5ml", summary.latestMedDose)
        assertEquals(252L, summary.elapsedMedMinutes(now))
        assertEquals(2, summary.eventCount24h)
    }

    @Test
    fun doctorVisitSummaryAndLegacyTitleContainKeyFactualFields() {
        val zone = ZoneId.of("Asia/Shanghai")
        val nowDate = LocalDate.of(2026, 12, 3)
        val now = nowDate.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val child = Child(id = 1, name = "团子", gender = "F", birthDay = LocalDate.of(2026, 4, 3).toEpochDay())

        val d1 = IllnessDetails(
            eventTime = now - 6 * 3_600_000L,
            tempC = 38.9,
            measureSite = MeasureSite.EAR,
            medName = "布洛芬",
            medDose = "2.5ml",
            symptoms = listOf("精神尚可", "流涕鼻塞"),
        )
        val d2 = IllnessDetails(
            eventTime = now - 2 * 3_600_000L,
            tempC = 37.6,
            measureSite = MeasureSite.EAR,
        )
        assertEquals("体温 38.9℃（耳温） · 用药 布洛芬 2.5ml", IllnessHelper.buildLegacyReadableTitle(d1))

        val recs = listOf(
            MedicalRecord(id = 2, childId = 1, day = nowDate.toEpochDay(), kind = MedicalRecord.ILLNESS, illnessDetails = d2),
            MedicalRecord(id = 1, childId = 1, day = nowDate.toEpochDay(), kind = MedicalRecord.ILLNESS, note = "温水擦浴", illnessDetails = d1),
        )
        val series = IllnessHelper.temperatureSeries(recs, now, rangeHours = 24)
        assertEquals(listOf(38.9, 37.6), series.map { it.tempC })

        val summary = IllnessHelper.buildDoctorVisitSummary(
            child = child,
            latestWeightKg = 8.45,
            records = recs,
            nowMillis = now,
            rangeHours = 72,
            zone = zone,
        )
        assertTrue(summary.contains("团子"))
        assertTrue(summary.contains("8.45 kg"))
        assertTrue(summary.contains("最高体温：38.9℃"))
        assertTrue(summary.contains("布洛芬 2.5ml"))
        assertTrue(summary.contains("温水擦浴"))
        assertTrue(summary.contains("供就医沟通参考"))
    }
}
