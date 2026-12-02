package com.family.babygrowth

import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.SyncTombstone
import com.family.babygrowth.data.db.VaccinationRecord
import com.family.babygrowth.data.sync.FamilySyncMerger
import com.family.babygrowth.data.sync.S3SigV4
import com.family.babygrowth.data.sync.WebDavSyncPolicy
import com.family.babygrowth.data.vaccine.DoseStatus
import com.family.babygrowth.data.vaccine.VaccineCatalog
import com.family.babygrowth.data.vaccine.VaccineScheduler
import com.family.babygrowth.ui.child.parseOptionalBirthMetric
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class CodexReviewRegressionTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun loadCatalog(): VaccineCatalog {
        val text = File("src/main/assets/vaccines.json").readText(Charsets.UTF_8)
        return json.decodeFromString(text)
    }

    private fun emptyPayload(children: List<Child> = emptyList()) = BackupPayload(
        version = BackupPayload.CURRENT_VERSION,
        exportedAt = 1_000L,
        children = children,
        growth = emptyList(),
        vaccinations = emptyList(),
        vaccineOptions = emptyList(),
        diary = emptyList(),
        careLogs = emptyList(),
        medical = emptyList(),
        photos = emptyList(),
        tombstones = emptyList(),
    )

    @Test
    fun syncMerger_preservesExistingLocalIds_whenIncomingRecordsArrive() {
        val child = Child(id = 5, name = "翘翘", gender = "F", birthDay = 20_000, syncId = "child-1", updatedAt = 100)
        val localCare = CareLog(id = 3, childId = 5, kind = "FORMULA", start = 2000L, amountMl = 90, syncId = "care-local", updatedAt = 200)
        val remoteCare = CareLog(id = 1, childId = 1, kind = "FORMULA", start = 1000L, amountMl = 120, syncId = "care-remote", updatedAt = 150)

        val local = emptyPayload(listOf(child)).copy(careLogs = listOf(localCare))
        val remote = emptyPayload(listOf(child.copy(id = 1))).copy(careLogs = listOf(remoteCare))

        val res = FamilySyncMerger.merge(local, remote)
        assertEquals(5L, res.merged.children.single().id)
        val mergedLocal = res.merged.careLogs.first { it.syncId == "care-local" }
        val mergedRemote = res.merged.careLogs.first { it.syncId == "care-remote" }
        assertEquals(3L, mergedLocal.id)
        assertEquals(5L, mergedLocal.childId)
        assertTrue(mergedRemote.id > 3L)
        assertEquals(5L, mergedRemote.childId)
    }

    @Test
    fun syncMerger_keepsDistinctLocalTwinsSeparate() {
        val twinA = Child(id = 1, name = "小宝贝", gender = "F", birthDay = 20_000, syncId = "twin-a", updatedAt = 100)
        val twinB = Child(id = 2, name = "小宝贝", gender = "F", birthDay = 20_000, syncId = "twin-b", updatedAt = 100)
        val payload = emptyPayload(listOf(twinA, twinB))

        val res = FamilySyncMerger.merge(payload, payload)
        assertEquals(2, res.merged.children.size)
        assertEquals(setOf("twin-a", "twin-b"), res.merged.children.map { it.syncId }.toSet())
        assertFalse(res.localNeedsUpdate)
        assertFalse(res.remoteNeedsUpdate)
    }

    @Test
    fun syncMerger_neverAutoMergesDistinctCrossDeviceChildIds_andDeletedChildNeverResurrects() {
        // 两台手机分别建了同性别同默认名双胞胎（不同 syncId），绝不未经确认合并病史
        val twinOnPhoneA = Child(id = 1, name = "小宝贝", gender = "F", birthDay = 20_000, syncId = "aaa-id", updatedAt = 100)
        val twinOnPhoneB = Child(id = 1, name = "小宝贝", gender = "F", birthDay = 20_000, syncId = "zzz-id", updatedAt = 120)

        val mergeFromA = FamilySyncMerger.merge(emptyPayload(listOf(twinOnPhoneA)), emptyPayload(listOf(twinOnPhoneB)))
        assertEquals(2, mergeFromA.merged.children.size)
        assertEquals(setOf("aaa-id", "zzz-id"), mergeFromA.merged.children.map { it.syncId }.toSet())

        // 已同步宝宝（相同 syncId）被删除后，与旧远端合并时绝不复活
        val localDeleted = emptyPayload().copy(
            tombstones = listOf(SyncTombstone(SyncTombstone.CHILD, "aaa-id", deletedAt = 500)),
        )
        val resAfterDelete = FamilySyncMerger.merge(localDeleted, emptyPayload(listOf(twinOnPhoneA)))
        assertTrue(resAfterDelete.merged.children.isEmpty())
    }

    @Test
    fun s3SigV4_listObjectsV2UrlAndXmlParsing_andSingleEncodingSignature() {
        val listUrl = S3SigV4.buildListObjectsV2Url("https://s3.cn-north-1.qiniucs.com", "family", "baby-growth", "heads")
        assertEquals("https://s3.cn-north-1.qiniucs.com/family?list-type=2&prefix=baby-growth%2Fheads%2F", listUrl)
        val fixedNow = java.time.ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, java.time.ZoneOffset.UTC)
        val headersEncodedUrl = S3SigV4.signHeaders("GET", listUrl, "cn-north-1", "AK_TEST", "SK_TEST", nowUtc = fixedNow)
        // 验证已编码的 %2F 与未编码的 / 产生完全相同的 SigV4 签名（绝不二次编码为 %252F）
        val rawSlashUrl = "https://s3.cn-north-1.qiniucs.com/family?list-type=2&prefix=baby-growth/heads/"
        val headersRawUrl = S3SigV4.signHeaders("GET", rawSlashUrl, "cn-north-1", "AK_TEST", "SK_TEST", nowUtc = fixedNow)
        assertEquals(headersRawUrl["Authorization"], headersEncodedUrl["Authorization"])

        val xml = """
            <ListBucketResult>
              <Contents><Key>baby-growth/heads/dev-a.json</Key></Contents>
              <Contents><Key>baby-growth/heads/dev-b.json</Key></Contents>
            </ListBucketResult>
        """.trimIndent()
        assertEquals(
            listOf("baby-growth/heads/dev-a.json", "baby-growth/heads/dev-b.json"),
            S3SigV4.parseListObjectKeys(xml),
        )
    }

    @Test
    fun syncMerger_equalTimestampTieBreakerIsSymmetricAcrossDevices() {
        val child = Child(id = 1, name = "翘翘", gender = "F", birthDay = 20_000, syncId = "c1", updatedAt = 100)
        val careA = CareLog(id = 1, childId = 1, kind = "BREAST", start = 1000L, end = 1000L, side = "L", syncId = "k1", updatedAt = 500)
        val careB = CareLog(id = 1, childId = 1, kind = "BREAST", start = 1000L, end = 1000L, side = "R", syncId = "k1", updatedAt = 500)
        val pA = emptyPayload(listOf(child)).copy(careLogs = listOf(careA))
        val pB = emptyPayload(listOf(child)).copy(careLogs = listOf(careB))

        val ab = FamilySyncMerger.merge(pA, pB)
        val ba = FamilySyncMerger.merge(pB, pA)
        assertEquals(ab.merged.careLogs.single().side, ba.merged.careLogs.single().side)
    }

    @Test
    fun s3SigV4_encodesPrefixWithSpacesWithoutUriException() {
        val url = S3SigV4.buildObjectUrl("https://s3.cn-north-1.qiniucs.com", "family", "my backups/sub dir", "sync-meta.json")
        assertEquals("https://s3.cn-north-1.qiniucs.com/family/my%20backups/sub%20dir/sync-meta.json", url)

        val headers = S3SigV4.signHeaders("GET", url, "cn-north-1", "AK_TEST", "SK_TEST")
        assertTrue(headers["Authorization"]!!.startsWith("AWS4-HMAC-SHA256 Credential=AK_TEST/"))
    }

    @Test
    fun webDavPolicy_rejectsHttpsDowngradeRedirect_andSupportsSkipDownload() {
        assertTrue(
            WebDavSyncPolicy.validateRedirectTarget(
                "https://dav.example.com/a",
                "https://cdn.example.com/b",
                allowLanHttp = false,
            ).isSuccess
        )
        assertTrue(
            WebDavSyncPolicy.validateRedirectTarget(
                "https://dav.example.com/a",
                "http://192.168.1.10/b",
                allowLanHttp = true,
            ).isFailure
        )
        assertTrue(
            WebDavSyncPolicy.validateRedirectTarget(
                "http://192.168.1.10/a",
                "http://8.8.8.8/b",
                allowLanHttp = true,
            ).isFailure
        )

        assertTrue(WebDavSyncPolicy.canSkipDownload("revisions/rev-1.zip", "revisions/rev-1.zip", "sig-a", "sig-a"))
        assertFalse(WebDavSyncPolicy.canSkipDownload("revisions/rev-2.zip", "revisions/rev-1.zip", "sig-a", "sig-a"))
        assertFalse(WebDavSyncPolicy.canSkipDownload("revisions/rev-1.zip", "revisions/rev-1.zip", "sig-b", "sig-a"))
    }

    @Test
    fun vaccineScheduler_clampsManualPlanToMinInterval_andExpiresManualPlanPastMaxAge() {
        val catalog = loadCatalog()
        val birth = LocalDate.of(2025, 1, 1)
        val child = Child(id = 1, name = "宝", gender = "F", birthDay = birth.toEpochDay())

        // DTaP#1 在 2025-03-01 打完，DTaP#2 最小间隔 28 天；即使手动填了 5 天后也不应提前触发
        val dtap1Done = LocalDate.of(2025, 3, 1)
        val tooEarlyManual = dtap1Done.plusDays(5)
        val plans1 = VaccineScheduler.planFor(
            child = child,
            catalog = catalog,
            records = listOf(
                VaccinationRecord(childId = 1, doseKey = "DTaP#1", status = VaccinationRecord.DONE, doneDay = dtap1Done.toEpochDay()),
                VaccinationRecord(childId = 1, doseKey = "DTaP#2", status = VaccinationRecord.PLANNED, plannedDay = tooEarlyManual.toEpochDay()),
            ),
            enabledOptions = emptySet(),
            today = tooEarlyManual,
        )
        val dtap2 = plans1.first { it.key == "DTaP#2" }
        assertTrue(!dtap2.plannedDate.isBefore(dtap1Done.plusDays(28)))
        assertEquals(DoseStatus.UPCOMING, dtap2.status)

        // ROTA5#1 maxAgeDays=84，手动预约到 100 天应直接判定 EXPIRED，且后续第 2/3 剂同样被阻断
        val plans2 = VaccineScheduler.planFor(
            child = child,
            catalog = catalog,
            records = listOf(
                VaccinationRecord(childId = 1, doseKey = "ROTA5#1", status = VaccinationRecord.PLANNED, plannedDay = birth.plusDays(100).toEpochDay()),
            ),
            enabledOptions = setOf("ROTA5"),
            today = birth.plusDays(50),
        )
        assertEquals(DoseStatus.EXPIRED, plans2.first { it.key == "ROTA5#1" }.status)
        assertEquals(DoseStatus.EXPIRED, plans2.first { it.key == "ROTA5#2" }.status)
        assertEquals(DoseStatus.EXPIRED, plans2.first { it.key == "ROTA5#3" }.status)
    }

    @Test
    fun vaccineScheduler_skippedExpiredRotaStarterBlocksLaterDoses_andOctBornFluStaysInOctober() {
        val catalog = loadCatalog()
        val birth = LocalDate.of(2025, 10, 15)
        val child = Child(id = 1, name = "秋宝", gender = "F", birthDay = birth.toEpochDay())

        // ROTA5#1 跳过且宝宝已超 12 周（100 天），ROTA5#2/#3 应为 EXPIRED 而非 OVERDUE
        val rotaPlans = VaccineScheduler.planFor(
            child = child,
            catalog = catalog,
            records = listOf(
                VaccinationRecord(childId = 1, doseKey = "ROTA5#1", status = VaccinationRecord.SKIPPED),
            ),
            enabledOptions = setOf("ROTA5"),
            today = birth.plusDays(140),
        )
        assertEquals(DoseStatus.SKIPPED, rotaPlans.first { it.key == "ROTA5#1" }.status)
        assertEquals(DoseStatus.EXPIRED, rotaPlans.first { it.key == "ROTA5#2" }.status)
        assertEquals(DoseStatus.EXPIRED, rotaPlans.first { it.key == "ROTA5#3" }.status)

        // 2025-09-20 出生：FLU#1=2026-03-20，FLU#2=2026-04-20，+180天=2026-10-17（已在 10 月内），不应跳到 2027-10-01
        val octChild = Child(id = 2, name = "九月宝", gender = "F", birthDay = LocalDate.of(2025, 9, 20).toEpochDay())
        val fluPlans = VaccineScheduler.planFor(
            child = octChild,
            catalog = catalog,
            records = emptyList(),
            enabledOptions = setOf("FLU"),
            today = LocalDate.of(2026, 6, 1),
        )
        val flu3 = fluPlans.first { it.key == "FLU#3" }
        assertEquals(LocalDate.of(2026, 10, 17), flu3.plannedDate)
    }

    @Test
    fun backupCodec_enforcesMaxTotalBytesOnUnrecognizedAndDirectoryEntries() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("junk/huge.bin"))
            zos.write(ByteArray(4096) { 1 })
            zos.closeEntry()
        }
        val dirBaos = ByteArrayOutputStream()
        ZipOutputStream(dirBaos).use { zos ->
            zos.putNextEntry(ZipEntry("photos/"))
            zos.write(ByteArray(256) { 2 })
            zos.closeEntry()
        }
        val staging = createTempDirectory("zip-budget-test").toFile()
        try {
            assertThrows(IllegalArgumentException::class.java) {
                BackupCodec.extractZipToStaging(
                    input = ByteArrayInputStream(baos.toByteArray()),
                    stagingRoot = staging,
                    maxTotalBytes = 1024L,
                )
            }
            assertThrows(IllegalArgumentException::class.java) {
                BackupCodec.extractZipToStaging(
                    input = ByteArrayInputStream(dirBaos.toByteArray()),
                    stagingRoot = staging,
                    maxTotalBytes = 4096L,
                )
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    @Test
    fun birthMetricParser_rejectsNonFiniteAndNonPositiveValues() {
        assertEquals(null, parseOptionalBirthMetric("").value)
        assertFalse(parseOptionalBirthMetric("").isInvalid)

        assertEquals(3.25, parseOptionalBirthMetric("3.25").value!!, 1e-6)
        assertFalse(parseOptionalBirthMetric("3.25").isInvalid)

        for (bad in listOf("1e309", "Infinity", "NaN", "0", "-2.5", "abc")) {
            val res = parseOptionalBirthMetric(bad)
            assertNull("Expected null for $bad", res.value)
            assertTrue("Expected invalid for $bad", res.isInvalid)
        }
    }
}
