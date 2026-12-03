package com.family.babygrowth

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.CheckupQuestion
import com.family.babygrowth.data.CheckupSummaryBuilder
import com.family.babygrowth.data.IllnessDetails
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodItem
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.ReadableArchiveExporter
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.data.db.VaccinationRecord
import com.family.babygrowth.data.vaccine.DoseDef
import com.family.babygrowth.data.vaccine.VaccineCatalog
import com.family.babygrowth.data.vaccine.VaccineDef
import com.family.babygrowth.ui.share.YearbookMonthSlotPicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class V40FeaturesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun sampleCatalog() = VaccineCatalog(
        version = "test",
        options = emptyList(),
        vaccines = listOf(
            VaccineDef(
                id = "hepb",
                name = "乙肝疫苗",
                free = true,
                doses = listOf(
                    DoseDef(n = 1, ageMonths = 0),
                    DoseDef(n = 2, ageMonths = 1),
                    DoseDef(n = 3, ageMonths = 6),
                ),
            )
        ),
    )

    @Test
    fun checkupSummary_aggregatesGrowthVaccinesTeethSolidAndExcludesFutureVisits() {
        val birth = LocalDate.of(2025, 1, 1)
        val today = LocalDate.of(2025, 10, 1)
        val child = Child(id = 1L, name = "小宝", gender = "M", birthDay = birth.toEpochDay())

        val growth = listOf(
            GrowthRecord(id = 1, childId = 1, day = LocalDate.of(2025, 7, 1).toEpochDay(), weightKg = 7.8, heightCm = 68.0),
            GrowthRecord(id = 2, childId = 1, day = LocalDate.of(2025, 9, 25).toEpochDay(), weightKg = 8.9, heightCm = 72.5, headCm = 44.2),
        )
        val vacs = listOf(
            VaccinationRecord(id = 1, childId = 1, doseKey = "hepb#1", status = VaccinationRecord.DONE, doneDay = birth.toEpochDay()),
            VaccinationRecord(id = 2, childId = 1, doseKey = "hepb#2", status = VaccinationRecord.DONE, doneDay = birth.plusMonths(1).toEpochDay()),
        )
        val teeth = listOf(
            ToothRecord(id = 1, childId = 1, toothKey = "81", eruptedDay = LocalDate.of(2025, 8, 10).toEpochDay()),
            ToothRecord(id = 2, childId = 1, toothKey = "71", eruptedDay = LocalDate.of(2025, 9, 5).toEpochDay()),
        )
        val solids = listOf(
            CareLog(
                id = 10,
                childId = 1,
                kind = CareKind.SOLID,
                start = 1_755_000_000_000L,
                solidDetails = SolidDetails(
                    items = listOf(SolidFoodItem("蛋黄", firstTry = true)),
                    reaction = SolidReaction.RASH,
                ),
            ),
            CareLog(
                id = 11,
                childId = 1,
                kind = CareKind.SOLID,
                start = 1_756_000_000_000L,
                solidDetails = SolidDetails(
                    items = listOf(SolidFoodItem("南瓜", firstTry = true)),
                ),
            ),
        )
        val medical = listOf(
            // 30 天内：应计入
            MedicalRecord(
                id = 1,
                childId = 1,
                day = LocalDate.of(2025, 9, 20).toEpochDay(),
                kind = MedicalRecord.ILLNESS,
                illnessDetails = IllnessDetails(eventTime = 1_758_326_400_000L, tempC = 38.6),
            ),
            // 恰好 30 天前：应计入
            MedicalRecord(
                id = 2,
                childId = 1,
                day = today.minusDays(30).toEpochDay(),
                kind = MedicalRecord.CHECKUP,
            ),
            // 未来预约日期：不应计入「近 30 天」
            MedicalRecord(
                id = 3,
                childId = 1,
                day = today.plusDays(1).toEpochDay(),
                kind = MedicalRecord.CHECKUP,
            ),
        )

        val summary = CheckupSummaryBuilder.build(
            child = child,
            growthRecords = growth,
            whoTables = emptyMap(),
            vaccineCatalog = sampleCatalog(),
            vaccinationRecords = vacs,
            enabledVaccineOptions = emptySet(),
            teeth = teeth,
            solidLogs = solids,
            medicalRecords = medical,
            today = today,
        )

        assertEquals(2, summary.vaccineDoneCount)
        assertEquals(1, summary.overdueDoses.size)
        assertEquals(2, summary.eruptedToothCount)
        assertTrue(summary.latestToothText!!.contains("左下乳中切牙"))
        assertEquals(2, summary.solidTriedCount)
        assertEquals(listOf("蛋黄"), summary.solidReactionFoods)
        assertEquals(2, summary.recentMedicalCount30d)
        assertEquals(38.6, summary.recentFeverMaxTemp30d!!, 0.01)

        val text = CheckupSummaryBuilder.formatPlainText(
            summary = summary,
            questions = listOf(
                CheckupQuestion("1", "夜醒频次", checked = false),
                CheckupQuestion("2", "已问过的问题", checked = true),
            ),
        )
        assertTrue(text.contains("8.90 kg"))
        assertTrue(text.contains("较上次 +1.10 kg"))
        assertTrue(text.contains("曾标记疑似反应：蛋黄"))
        assertTrue(text.contains("38.6℃"))
        assertTrue(text.contains("1. 夜醒频次"))
        assertFalse(text.contains("已问过的问题"))
    }

    @Test
    fun yearbookSlotPicker_handlesMonthEndAndPrefersMilestones() {
        val zone = ZoneId.of("UTC")
        val birth = LocalDate.of(2025, 1, 31)
        val feb28 = LocalDate.of(2025, 2, 28)

        val m1Plain = DiaryEntry(
            id = 1,
            childId = 1,
            time = LocalDate.of(2025, 2, 5).atStartOfDay(zone).toInstant().toEpochMilli(),
            milestone = "",
            content = "普通记录",
        )
        val m1Milestone = DiaryEntry(
            id = 2,
            childId = 1,
            time = LocalDate.of(2025, 2, 15).atStartOfDay(zone).toInstant().toEpochMilli(),
            milestone = "第一次微笑",
            content = "笑啦",
        )
        val feb28Entry = DiaryEntry(
            id = 3,
            childId = 1,
            time = feb28.atStartOfDay(zone).toInstant().toEpochMilli(),
            milestone = "满月照",
            content = "刚好满月",
        )
        val slots = YearbookMonthSlotPicker.buildSlots(
            birthDate = birth,
            today = feb28,
            diaryWithPhotos = listOf(
                m1Plain to listOf(Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/plain.jpg")),
                m1Milestone to listOf(Photo(id = 2, ownerType = Photo.DIARY, ownerId = 2, path = "photos/smile.jpg")),
                feb28Entry to listOf(Photo(id = 3, ownerType = Photo.DIARY, ownerId = 3, path = "photos/m2.jpg")),
            ),
            zoneId = zone,
        )

        // 1月31日出生在2月28日已跨入第2月边界，确保2月28日照片不丢槽
        assertEquals(2, slots.size)
        assertEquals("photos/smile.jpg", slots[0].photoPath)
        assertEquals("第一次微笑", slots[0].milestoneHint)
        assertEquals("photos/m2.jpg", slots[1].photoPath)

        val yearSlots = YearbookMonthSlotPicker.buildSlots(
            birthDate = birth,
            today = LocalDate.of(2026, 6, 1),
            diaryWithPhotos = emptyList(),
            zoneId = zone,
        )
        assertEquals(12, yearSlots.size)
        assertEquals("周岁 · 第12月", yearSlots.last().label)
    }

    @Test
    fun backupZip_verifiesPhotoSha256_rejectsTampering_andOmitsFieldOnCloudV2Wire() {
        val photosDir = File(tmp.root, "src_photos").apply { mkdirs() }
        val photoFile = File(photosDir, "p1.jpg").apply { writeBytes("fake-jpeg-bytes-12345".toByteArray()) }

        val payload = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = 1_750_000_000_000L,
            children = listOf(Child(id = 1, name = "小宝", gender = "M", birthDay = 20000L)),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = listOf(DiaryEntry(id = 1, childId = 1, time = 1_750_000_000_000L, content = "hi")),
            careLogs = emptyList(),
            medical = emptyList(),
            photos = listOf(Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/p1.jpg")),
        )

        // 云同步 v2 gzip 线上 JSON 必须彻底省略空的 photoChecksums 字段
        val cloudBytes = BackupCodec.encodePayloadGzip(payload.copy(photoChecksums = mapOf("photos/p1.jpg" to "abc")))
        val wireJson = GZIPInputStream(ByteArrayInputStream(cloudBytes)).use { it.readBytes().toString(Charsets.UTF_8) }
        assertFalse("v2 cloud gzip should omit photoChecksums", wireJson.contains("photoChecksums"))
        val cloudRoundTrip = BackupCodec.decodePayloadGzip(ByteArrayInputStream(cloudBytes))
        assertTrue(cloudRoundTrip.photoChecksums.isEmpty())

        // 正常完整 ZIP 导出并验证 SHA-256
        val zipBytes = ByteArrayOutputStream()
        BackupCodec.writeZip(
            payload = payload,
            photoReader = { if (it == "photos/p1.jpg") photoFile else null },
            output = zipBytes,
            includePhotos = true,
        )

        val stageOk = File(tmp.root, "stage_ok")
        val stagedOk = BackupCodec.extractZipToStaging(ByteArrayInputStream(zipBytes.toByteArray()), stageOk)
        assertEquals(1, stagedOk.verifiedPhotoCount)
        assertTrue(stagedOk.corruptedPhotos.isEmpty())

        // 篡改 ZIP 里的照片字节 -> staging 阶段必须立即拒绝，绝不覆盖本机数据
        val tamperedZip = ByteArrayOutputStream()
        ZipInputStream(ByteArrayInputStream(zipBytes.toByteArray())).use { zis ->
            ZipOutputStream(tamperedZip).use { zos ->
                var entry = zis.nextEntry
                while (entry != null) {
                    zos.putNextEntry(ZipEntry(entry.name))
                    if (entry.name == "photos/p1.jpg") {
                        zos.write("CORRUPTED-BYTES".toByteArray())
                    } else {
                        zos.write(zis.readBytes())
                    }
                    zos.closeEntry()
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        val stageBad = File(tmp.root, "stage_bad")
        try {
            BackupCodec.extractZipToStaging(ByteArrayInputStream(tamperedZip.toByteArray()), stageBad)
            fail("Tampered photo checksum should be rejected during staging")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("校验失败"))
        }

        // 旧版未携带 photoChecksums 的 ZIP 仍应平滑通过
        val legacyZip = ByteArrayOutputStream()
        ZipOutputStream(legacyZip).use { zos ->
            val legacyJson = """{"version":3,"exportedAt":1750000000000,"children":[{"id":1,"name":"小宝","gender":"M","birthDay":20000}],"growth":[],"vaccinations":[],"vaccineOptions":[],"diary":[{"id":1,"childId":1,"time":1750000000000,"content":"hi"}],"careLogs":[],"medical":[],"photos":[{"id":1,"ownerType":"DIARY","ownerId":1,"path":"photos/p1.jpg"}],"mediaMode":"FULL"}"""
            zos.putNextEntry(ZipEntry("data.json"))
            zos.write(legacyJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("photos/p1.jpg"))
            zos.write(photoFile.readBytes())
            zos.closeEntry()
        }
        val stageLegacy = File(tmp.root, "stage_legacy")
        val stagedLegacy = BackupCodec.extractZipToStaging(ByteArrayInputStream(legacyZip.toByteArray()), stageLegacy)
        assertEquals(1, stagedLegacy.extractedPhotoCount)
        assertEquals(0, stagedLegacy.verifiedPhotoCount)
    }

    @Test
    fun readableArchiveExporter_streamsBomCsvSafePathsAndHardenedFormulaGuard() {
        val zone = ZoneId.of("UTC")
        val photosDir = File(tmp.root, "arch_photos").apply { mkdirs() }
        val diaryPhoto = File(photosDir, "d1.jpg").apply { writeBytes("img-data".toByteArray()) }
        val avatarPhoto = File(photosDir, "av1.jpg").apply { writeBytes("avatar-data".toByteArray()) }
        val orphanPhoto = File(photosDir, "o1.jpg").apply { writeBytes("orphan-data".toByteArray()) }

        val diaryTime = LocalDate.of(2025, 8, 12).atStartOfDay(zone).toInstant().toEpochMilli()
        val payload = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = diaryTime,
            children = listOf(Child(id = 1, name = "小宝", gender = "F", birthDay = LocalDate.of(2025, 1, 1).toEpochDay(), avatarPath = "photos/av1.jpg")),
            growth = listOf(GrowthRecord(id = 1, childId = 1, day = LocalDate.of(2025, 8, 12).toEpochDay(), weightKg = 8.1, note = "=HYPERLINK(\"bad\")")),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = listOf(DiaryEntry(id = 10, childId = 1, time = diaryTime, milestone = "翻身", content = "开心, \"大笑\"")),
            careLogs = emptyList(),
            medical = emptyList(),
            photos = listOf(
                Photo(id = 1, ownerType = Photo.DIARY, ownerId = 10, path = "photos/d1.jpg"),
                // 即使历史脏数据 ownerType 含路径穿越片段，导出归档路径也必须被固定前缀安全隔离
                Photo(id = 2, ownerType = "../../evil", ownerId = 999, path = "photos/o1.jpg"),
            ),
            teeth = listOf(ToothRecord(id = 1, childId = 1, toothKey = "81", eruptedDay = LocalDate.of(2025, 8, 12).toEpochDay())),
        )

        val out = ByteArrayOutputStream()
        val report = ReadableArchiveExporter.exportToStream(
            payload = payload,
            vaccineCatalog = sampleCatalog(),
            photoReader = {
                when (it) {
                    "photos/d1.jpg" -> diaryPhoto
                    "photos/av1.jpg" -> avatarPhoto
                    "photos/o1.jpg" -> orphanPhoto
                    else -> null
                }
            },
            output = out,
            zoneId = zone,
        )

        assertEquals(3, report.writtenPhotos)
        assertEquals(0, report.missingPhotos)
        assertTrue(report.totalBytesWritten > 0L)

        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                assertTrue("Unsafe ZIP entry: ${e.name}", ReadableArchiveExporter.isSafeArchiveEntry(e.name))
                entries[e.name] = zis.readBytes()
                zis.closeEntry()
                e = zis.nextEntry
            }
        }

        assertTrue(entries.containsKey("README.md"))
        assertTrue(entries.containsKey("csv/care_logs.csv"))
        assertTrue(entries.containsKey("csv/growth_records.csv"))
        assertTrue(entries.containsKey("csv/vaccinations.csv"))
        assertTrue(entries.containsKey("csv/diary_entries.csv"))
        assertTrue(entries.containsKey("csv/medical_records.csv"))
        assertTrue(entries.containsKey("csv/teeth.csv"))
        assertTrue(entries.keys.any { it.startsWith("photos/2025-08/") && it.endsWith(".jpg") })
        assertTrue(entries.keys.any { it.startsWith("photos/avatar/") && it.endsWith(".jpg") })
        assertTrue(entries.keys.any { it.startsWith("photos/other/photo_") && it.endsWith(".jpg") })

        val growthCsv = entries["csv/growth_records.csv"]!!.toString(Charsets.UTF_8)
        assertTrue(growthCsv.startsWith("\uFEFF"))
        assertTrue(growthCsv.contains("\"'=HYPERLINK(\"\"bad\"\")\""))
        assertEquals("\"-1.2\"", ReadableArchiveExporter.csvCell("-1.2"))
        assertEquals("\"'=SUM(A1)\"", ReadableArchiveExporter.csvCell("=SUM(A1)"))
        assertEquals("\"' =SUM(A1)\"", ReadableArchiveExporter.csvCell(" =SUM(A1)"))
        assertEquals("\"'\n=SUM(A1)\"", ReadableArchiveExporter.csvCell("\n=SUM(A1)"))
        assertEquals("\"'＝SUM(A1)\"", ReadableArchiveExporter.csvCell("＝SUM(A1)"))
    }
}
