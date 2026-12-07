package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.audio.WhiteNoiseSound
import com.family.babygrowth.data.audio.WhiteNoiseSynthesizer
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.ReadableArchiveExporter
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.VaccinationRecord
import com.family.babygrowth.data.sync.FamilySyncMerger
import com.family.babygrowth.ui.care.CareAnalytics
import com.family.babygrowth.ui.diary.DiaryGalleryHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlin.math.abs

class AuditRegressionTest {

    @Test
    fun familySyncMerger_equalUpdatedAtTieBreaking_isStrictlyCommutative() {
        val childA = Child(id = 1, name = "小宝A", gender = "M", birthDay = 20000, avatarPath = "photos/a.webp", syncId = "c1", updatedAt = 1000L)
        val childB = Child(id = 1, name = "小宝B", gender = "M", birthDay = 20000, avatarPath = "photos/b.webp", syncId = "c1", updatedAt = 1000L)

        val vacA = VaccinationRecord(id = 1, childId = 1, doseKey = "HepB#1", status = VaccinationRecord.DONE, doneDay = 20010, note = "A", syncId = "v1", updatedAt = 2000L)
        val vacB = VaccinationRecord(id = 1, childId = 1, doseKey = "HepB#1", status = VaccinationRecord.DONE, doneDay = 20011, note = "B", syncId = "v1", updatedAt = 2000L)

        val diaryA = DiaryEntry(id = 1, childId = 1, time = 5000L, createdAt = 5000L, title = "标题A", content = "正文A", syncId = "d1", updatedAt = 3000L)
        val diaryB = DiaryEntry(id = 1, childId = 1, time = 5000L, createdAt = 5000L, title = "标题B", content = "正文B", syncId = "d1", updatedAt = 3000L)

        val pA = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = 9000L,
            children = listOf(childA),
            growth = emptyList(),
            vaccinations = listOf(vacA),
            vaccineOptions = emptyList(),
            diary = listOf(diaryA),
            careLogs = emptyList(),
            medical = emptyList(),
            photos = listOf(
                Photo(id = 1, ownerType = Photo.VACCINE, ownerId = 1, path = "photos/va.jpg", sort = 0),
                Photo(id = 2, ownerType = Photo.DIARY, ownerId = 1, path = "photos/da.jpg", sort = 0),
            ),
        )
        val pB = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = 9000L,
            children = listOf(childB),
            growth = emptyList(),
            vaccinations = listOf(vacB),
            vaccineOptions = emptyList(),
            diary = listOf(diaryB),
            careLogs = emptyList(),
            medical = emptyList(),
            photos = listOf(
                Photo(id = 1, ownerType = Photo.VACCINE, ownerId = 1, path = "photos/vb.jpg", sort = 0),
                Photo(id = 2, ownerType = Photo.DIARY, ownerId = 1, path = "photos/db.jpg", sort = 0),
            ),
        )

        val ab = FamilySyncMerger.merge(pA, pB, nowMillis = 9999L).merged
        val ba = FamilySyncMerger.merge(pB, pA, nowMillis = 9999L).merged
        assertEquals(FamilySyncMerger.semanticSignature(ab), FamilySyncMerger.semanticSignature(ba))
    }

    @Test
    fun familySyncMerger_threeWayDiaryCreatedAtAndPipeChars_isAssociativeAndCommutative() {
        val baseChild = Child(id = 1, name = "小宝", gender = "M", birthDay = 20000, syncId = "c1", updatedAt = 1000L)
        val dA = DiaryEntry(
            id = 1, childId = 1, time = 1700000001000L, createdAt = 1700000001000L,
            createdAtUpdatedAt = 1700000003000L, title = "a|b", content = "c", syncId = "d1", updatedAt = 5000L,
        )
        val dB = DiaryEntry(
            id = 1, childId = 1, time = 1700000002000L, createdAt = 1700000002000L,
            createdAtUpdatedAt = 1700000001000L, title = "a", content = "b|c", syncId = "d1", updatedAt = 5000L,
        )
        val dC = DiaryEntry(
            id = 1, childId = 1, time = 1700000001500L, createdAt = 1700000001500L,
            createdAtUpdatedAt = 1700000002000L, title = "C", content = "正文C", syncId = "d1", updatedAt = 5000L,
        )
        fun wrap(d: DiaryEntry) = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = 9000L,
            children = listOf(baseChild),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = listOf(d),
            careLogs = emptyList(),
            medical = emptyList(),
            photos = emptyList(),
        )
        val pA = wrap(dA)
        val pB = wrap(dB)
        val pC = wrap(dC)

        val ab = FamilySyncMerger.merge(pA, pB, nowMillis = 9999L).merged
        val ba = FamilySyncMerger.merge(pB, pA, nowMillis = 9999L).merged
        assertEquals(FamilySyncMerger.semanticSignature(ab), FamilySyncMerger.semanticSignature(ba))

        val abThenC = FamilySyncMerger.merge(ab, pC, nowMillis = 9999L).merged
        val bc = FamilySyncMerger.merge(pB, pC, nowMillis = 9999L).merged
        val aThenBc = FamilySyncMerger.merge(pA, bc, nowMillis = 9999L).merged
        assertEquals(FamilySyncMerger.semanticSignature(abThenC), FamilySyncMerger.semanticSignature(aThenBc))
        assertEquals(1700000001000L, abThenC.diary.single().createdAt)
    }

    @Test
    fun readableArchiveExporter_includesDiaryTitleLegacyBottleAndCommentCount() {
        val zone = ZoneId.of("Asia/Shanghai")
        val dayMs = LocalDate.of(2026, 6, 1).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val payload = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = dayMs,
            children = listOf(Child(id = 1, name = "团团", gender = "F", birthDay = LocalDate.of(2026, 1, 1).toEpochDay(), syncId = "c1")),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = listOf(DiaryEntry(id = 1, childId = 1, time = dayMs, createdAt = dayMs, title = "第一次翻身啦", content = "今天很棒", syncId = "d1")),
            careLogs = listOf(CareLog(id = 1, childId = 1, kind = CareKind.BOTTLE, start = dayMs, end = dayMs, amountMl = 120, syncId = "k1")),
            medical = emptyList(),
            photos = emptyList(),
            diaryComments = listOf(DiaryComment(id = 1, childId = 1, diarySyncId = "d1", syncId = "cm1", body = "真厉害", createdAt = dayMs)),
            hasDiaryCommentsSection = true,
        )

        val out = ByteArrayOutputStream()
        val report = ReadableArchiveExporter.exportToStream(
            payload = payload,
            vaccineCatalog = null,
            photoReader = { null },
            output = out,
            zoneId = zone,
        )
        assertEquals(3, report.totalRecords) // 1 care + 1 diary + 1 comment

        val files = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                files[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                e = zis.nextEntry
            }
        }
        val diaryCsv = files.getValue("csv/diary_entries.csv")
        assertTrue(diaryCsv.contains("\"标题\""))
        assertTrue(diaryCsv.contains("\"第一次翻身啦\""))
        val careCsv = files.getValue("csv/care_logs.csv")
        assertTrue(careCsv.contains("\"瓶喂\""))
        assertFalse(careCsv.contains("\"BOTTLE\""))
    }

    @Test
    fun diaryAgeFormatting_matchesChapterBoundaryOnMonthEndAndLeapYearBirthdays() {
        val jan31 = LocalDate.of(2026, 1, 31)
        val feb28 = LocalDate.of(2026, 2, 28)
        assertEquals(1, DiaryGalleryHelper.resolveAgeMonthIndex(jan31, feb28))
        assertEquals("1个月", DiaryGalleryHelper.formatAgeConsistentWithChapter(jan31.toEpochDay(), feb28))

        val leapBirth = LocalDate.of(2024, 2, 29)
        val nextFeb28 = LocalDate.of(2025, 2, 28)
        assertEquals(12, DiaryGalleryHelper.resolveAgeMonthIndex(leapBirth, nextFeb28))
        assertEquals("1岁", DiaryGalleryHelper.formatAgeConsistentWithChapter(leapBirth.toEpochDay(), nextFeb28))
    }

    @Test
    fun buildDayRhythm_ignoresFutureRecords() {
        val zone = ZoneId.of("Asia/Shanghai")
        val date = LocalDate.of(2026, 6, 1)
        val nowMs = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val pastMs = date.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val futureMs = date.atTime(14, 0).atZone(zone).toInstant().toEpochMilli()

        val logs = listOf(
            CareLog(id = 1, childId = 1, kind = CareKind.FORMULA, start = pastMs, end = pastMs, amountMl = 100),
            CareLog(id = 2, childId = 1, kind = CareKind.FORMULA, start = futureMs, end = futureMs, amountMl = 200),
        )
        val rhythm = CareAnalytics.buildDayRhythm(logs, date, nowMillis = nowMs, zone = zone)
        assertEquals(1, rhythm.milkCount)
        assertEquals(100, rhythm.milkMl)
    }

    @Test
    fun whiteNoisePinkFilter_remainsStableAcross44k48kAnd96kSampleRates() {
        for (rate in listOf(44_100, 48_000, 96_000)) {
            for (sound in WhiteNoiseSound.entries) {
                val synth = WhiteNoiseSynthesizer(
                    sampleRate = rate,
                    initialSound = sound,
                    initialVolume = 0.6f,
                    seedBase = 42L,
                )
                synth.startFadeIn(durationSeconds = 0.01f)
                val buf = ShortArray(rate / 4) // 250ms across all sample rates
                synth.renderPcm16(buf, buf.size)
                val peak = buf.maxOf { abs(it.toInt()) }
                assertTrue("Expected audible non-clipping output for $sound at $rate Hz, peak=$peak", peak in 50..32767)
            }
        }
    }
}
