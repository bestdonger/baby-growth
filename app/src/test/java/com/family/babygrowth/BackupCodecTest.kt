package com.family.babygrowth

import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.PendingRestoreMarker
import com.family.babygrowth.data.backup.RestorePhotoSwapJournal
import com.family.babygrowth.data.backup.StorageBudgetPolicy
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodItem
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.ChildVaccineOption
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.VaccinationRecord
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

class BackupCodecTest {

    private fun samplePayload(photos: List<Photo>, avatarPath: String? = null) = BackupPayload(
        version = BackupPayload.CURRENT_VERSION,
        exportedAt = 1700000000000L,
        children = listOf(Child(id = 1, name = "小糖果", gender = "F", birthDay = 20400, avatarPath = avatarPath)),
        growth = listOf(GrowthRecord(id = 1, childId = 1, day = 20430, heightCm = 54.0, weightKg = 4.3, headCm = 36.5)),
        vaccinations = listOf(VaccinationRecord(id = 1, childId = 1, doseKey = "BCG#1", status = VaccinationRecord.DONE, doneDay = 20400, location = "妇幼保健院")),
        vaccineOptions = listOf(ChildVaccineOption(childId = 1, optionKey = "PENTA")),
        diary = listOf(DiaryEntry(id = 1, childId = 1, time = 1700000000000L, title = "第一次微笑", content = "好开心", milestone = "第一次微笑")),
        careLogs = listOf(CareLog(id = 1, childId = 1, kind = "BOTTLE", start = 1700000000000L, end = 1700000000000L, amountMl = 90)),
        medical = listOf(MedicalRecord(id = 1, childId = 1, day = 20442, kind = MedicalRecord.CHECKUP, hospital = "社区医院", title = "42天体检")),
        photos = photos,
    )

    @Test
    fun zipRoundTripStreamsToStagingAndPreservesRecordsAndPhotos() {
        val srcDir = createTempDirectory("backup_src").toFile()
        val stagingDir = createTempDirectory("backup_stage").toFile()
        try {
            val photoDir = File(srcDir, "photos").apply { mkdirs() }
            val fakeJpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4, 0xFF.toByte(), 0xD9.toByte())
            val fakeAvatar = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 9, 8, 7, 6, 0xFF.toByte(), 0xD9.toByte())
            File(photoDir, "p1.jpg").writeBytes(fakeJpg)
            File(photoDir, "avatar.jpg").writeBytes(fakeAvatar)

            val payload = samplePayload(
                photos = listOf(
                    Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/p1.jpg", sort = 0),
                    Photo(id = 2, ownerType = Photo.VACCINE, ownerId = 1, path = "photos/p1.jpg", sort = 0),
                ),
                avatarPath = "photos/avatar.jpg",
            )

            val out = ByteArrayOutputStream()
            val report = BackupCodec.writeZip(payload, { File(srcDir, it) }, out)
            assertEquals(2, report.writtenPhotos)
            assertTrue(report.missingPhotos.isEmpty())

            val staged = BackupCodec.extractZipToStaging(ByteArrayInputStream(out.toByteArray()), stagingDir)
            assertEquals(payload, staged.payload.copy(photoChecksums = emptyMap()))
            assertEquals(2, staged.extractedPhotoCount)
            assertEquals(2, staged.verifiedPhotoCount)
            assertTrue(staged.corruptedPhotos.isEmpty())
            assertArrayEquals(fakeJpg, File(staged.stagedPhotosDir, "p1.jpg").readBytes())
            assertArrayEquals(fakeAvatar, File(staged.stagedPhotosDir, "avatar.jpg").readBytes())
        } finally {
            srcDir.deleteRecursively()
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun exportReportsMissingPhotosHonestly() {
        val srcDir = createTempDirectory("backup_missing").toFile()
        try {
            val payload = samplePayload(
                listOf(Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/gone.jpg", sort = 0))
            )
            val report = BackupCodec.writeZip(payload, { File(srcDir, it) }, ByteArrayOutputStream())
            assertEquals(0, report.writtenPhotos)
            assertEquals(listOf("photos/gone.jpg"), report.missingPhotos)
        } finally {
            srcDir.deleteRecursively()
        }
    }

    @Test(expected = Exception::class)
    fun restoreRejectsEmptyManifestObject() {
        val stagingDir = createTempDirectory("backup_empty_json").toFile()
        try {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("data.json"))
                zos.write("{}".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            BackupCodec.extractZipToStaging(ByteArrayInputStream(out.toByteArray()), stagingDir)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun restoreRejectsTraversalPathInManifest() {
        val stagingDir = createTempDirectory("backup_traversal").toFile()
        try {
            val payload = samplePayload(
                listOf(Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "../databases/baby_growth.db", sort = 0))
            )
            val out = ByteArrayOutputStream()
            BackupCodec.writeZip(payload, { null }, out)
            BackupCodec.extractZipToStaging(ByteArrayInputStream(out.toByteArray()), stagingDir)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun restoreEnforcesPhotoSizeLimit() {
        val srcDir = createTempDirectory("backup_size_src").toFile()
        val stagingDir = createTempDirectory("backup_size_stage").toFile()
        try {
            val photoDir = File(srcDir, "photos").apply { mkdirs() }
            File(photoDir, "big.jpg").writeBytes(ByteArray(2048) { 7 })
            val payload = samplePayload(
                listOf(Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/big.jpg", sort = 0))
            )
            val out = ByteArrayOutputStream()
            BackupCodec.writeZip(payload, { File(srcDir, it) }, out, maxPhotoBytes = 4096)
            BackupCodec.extractZipToStaging(
                input = ByteArrayInputStream(out.toByteArray()),
                stagingRoot = stagingDir,
                maxPhotoBytes = 512,
            )
        } finally {
            srcDir.deleteRecursively()
            stagingDir.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun exportRejectsPhotoLargerThanRestoreLimit() {
        val srcDir = createTempDirectory("backup_export_limit").toFile()
        try {
            val photoDir = File(srcDir, "photos").apply { mkdirs() }
            File(photoDir, "big.jpg").writeBytes(ByteArray(2048) { 7 })
            val payload = samplePayload(
                listOf(Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/big.jpg", sort = 0))
            )
            BackupCodec.writeZip(payload, { File(srcDir, it) }, ByteArrayOutputStream(), maxPhotoBytes = 512)
        } finally {
            srcDir.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun restoreRejectsTruncatedZipMissingReferencedPhoto() {
        val stagingDir = createTempDirectory("backup_trunc_stage").toFile()
        try {
            // 构造仅含 data.json（声称有 photos/p1.jpg 且未声明 omitted）但压缩包中不含该照片文件的截断包
            val jsonText = """
                {
                  "version": 1, "exportedAt": 1700000000000,
                  "children": [{"id": 1, "name": "宝", "gender": "F", "birthDay": 20400}],
                  "growth": [], "vaccinations": [], "vaccineOptions": [], "diary": [], "careLogs": [], "medical": [],
                  "photos": [{"id": 1, "ownerType": "DIARY", "ownerId": 1, "path": "photos/p1.jpg", "sort": 0}]
                }
            """.trimIndent()
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("data.json"))
                zos.write(jsonText.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            BackupCodec.extractZipToStaging(ByteArrayInputStream(out.toByteArray()), stagingDir)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun gzipPayloadRoundTripCompressesCompactlyAndValidatesPaths() {
        val payload = samplePayload(
            photos = listOf(
                Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/p1.jpg", sort = 0),
            ),
            avatarPath = "photos/avatar.jpg",
        ).copy(
            careLogs = listOf(
                CareLog(
                    id = 1,
                    childId = 1,
                    kind = CareKind.SOLID,
                    start = 1700000000000L,
                    end = 1700000000000L,
                    note = "蛋黄泥",
                    solidDetails = SolidDetails(
                        items = listOf(SolidFoodItem("蛋黄", true)),
                        reaction = SolidReaction.RASH,
                        revisedAt = 1700000001000L,
                    ),
                )
            )
        )
        val gz = BackupCodec.encodePayloadGzip(payload)
        assertTrue(gz.size < 2048)
        val decoded = BackupCodec.decodePayloadGzip(ByteArrayInputStream(gz))
        // 云端同步维持协议版本 2（确保家庭内尚未升级的 v3.5 客户端不会拒收 state.json.gz），同时 v3.6 完整还原 solidDetails
        assertEquals(BackupPayload.CLOUD_SYNC_VERSION, decoded.version)
        assertEquals(payload.careLogs, decoded.careLogs)
        assertEquals(payload.copy(version = BackupPayload.CLOUD_SYNC_VERSION), decoded)
    }

    @Test
    fun writeZipEnforcesMaxEntriesBoundaryMatchingExtractor() {
        val srcDir = createTempDirectory("backup_entries").toFile()
        try {
            val photoDir = File(srcDir, "photos").apply { mkdirs() }
            (1..3).forEach { File(photoDir, "p$it.jpg").writeBytes(byteArrayOf(it.toByte())) }
            val twoPhotos = samplePayload(
                (1..2).map { Photo(id = it.toLong(), ownerType = Photo.DIARY, ownerId = 1, path = "photos/p$it.jpg", sort = it) }
            )
            // data.json + 2 photos = 3 entries，刚好允许
            val ok = BackupCodec.writeZip(twoPhotos, { File(srcDir, it) }, ByteArrayOutputStream(), maxEntries = 3)
            assertEquals(2, ok.writtenPhotos)

            val threePhotos = samplePayload(
                (1..3).map { Photo(id = it.toLong(), ownerType = Photo.DIARY, ownerId = 1, path = "photos/p$it.jpg", sort = it) }
            )
            // data.json + 3 photos = 4 > 3，必须在导出阶段直接拒绝
            try {
                BackupCodec.writeZip(threePhotos, { File(srcDir, it) }, ByteArrayOutputStream(), maxEntries = 3)
                fail("Export must reject entry count exceeding maxEntries")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("上限"))
            }
        } finally {
            srcDir.deleteRecursively()
        }
    }

    @Test
    fun restorePhotoSwapJournalPreservesOmittedPhotosAndRecoversCrashPoints() {
        val root = createTempDirectory("restore_journal_test").toFile()
        try {
            val liveDir = File(root, "photos").apply { mkdirs() }
            File(liveDir, "local_only.jpg").writeBytes(byteArrayOf(11, 22, 33))
            File(liveDir, "old_pic.jpg").writeBytes(byteArrayOf(1, 2, 3))

            // 1. omittedPhotos 若在本机仍存在，FULL 恢复前必须保留到 staged/photos，未命中则如实报告
            val stagedRoot1 = File(root, "${RestorePhotoSwapJournal.STAGED_PREFIX}1").apply { mkdirs() }
            val stagedPhotos1 = File(stagedRoot1, "photos").apply { mkdirs() }
            File(stagedPhotos1, "in_zip.jpg").writeBytes(byteArrayOf(7, 8, 9))
            val pres = RestorePhotoSwapJournal.preserveOmittedLocalPhotos(
                referencedPaths = listOf("photos/in_zip.jpg", "photos/local_only.jpg", "photos/truly_missing.jpg"),
                stagedPhotosDir = stagedPhotos1,
                livePhotoResolver = { File(root, it) },
            )
            assertEquals(1, pres.preservedCount)
            assertEquals(listOf("photos/truly_missing.jpg"), pres.unresolvedPaths)
            assertArrayEquals(byteArrayOf(11, 22, 33), File(stagedPhotos1, "local_only.jpg").readBytes())

            // 2. 模拟 DB 提交前进程被杀（currentSig != expectedSig）：live 保持原样，staging 与 marker 清理
            RestorePhotoSwapJournal.writeMarker(
                root,
                PendingRestoreMarker(stagedRoot1.name, "${RestorePhotoSwapJournal.OLD_PHOTOS_PREFIX}1", "SIG_NEW"),
            )
            assertTrue(RestorePhotoSwapJournal.recoverPendingIfNeeded(root) { "SIG_OLD" })
            assertTrue(File(liveDir, "old_pic.jpg").exists())
            assertFalse(File(liveDir, "in_zip.jpg").exists())
            assertFalse(RestorePhotoSwapJournal.markerFile(root).exists())
            assertFalse(stagedRoot1.exists())

            // 3. 模拟 DB 提交后、目录切换前进程被杀（currentSig == expectedSig）：重启自动前滚完成切换
            val stagedRoot2 = File(root, "${RestorePhotoSwapJournal.STAGED_PREFIX}2").apply { mkdirs() }
            val stagedPhotos2 = File(stagedRoot2, "photos").apply { mkdirs() }
            File(stagedPhotos2, "new_after_commit.jpg").writeBytes(byteArrayOf(42, 43))
            RestorePhotoSwapJournal.writeMarker(
                root,
                PendingRestoreMarker(stagedRoot2.name, "${RestorePhotoSwapJournal.OLD_PHOTOS_PREFIX}2", "SIG_COMMITTED"),
            )
            assertTrue(RestorePhotoSwapJournal.recoverPendingIfNeeded(root) { "SIG_COMMITTED" })
            assertArrayEquals(byteArrayOf(42, 43), File(liveDir, "new_after_commit.jpg").readBytes())
            assertFalse(File(liveDir, "old_pic.jpg").exists())
            assertFalse(RestorePhotoSwapJournal.markerFile(root).exists())
            assertFalse(stagedRoot2.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun gzipPayloadDecodeEnforcesMaxSizeLimit() {
        val payload = samplePayload(emptyList())
        val gz = BackupCodec.encodePayloadGzip(payload)
        BackupCodec.decodePayloadGzip(ByteArrayInputStream(gz), maxBytes = 64)
    }

    @Test
    fun storageBudgetPolicyReservesHeadroomAndRejectsLowSpace() {
        // 100 MiB 可用空间不足 128 + 32 = 160 MiB 安全余量，预算必须为 0
        assertEquals(0L, StorageBudgetPolicy.computeExtractBudgetBytes(100L * 1024 * 1024))
        assertFalse(StorageBudgetPolicy.hasMinimumHeadroom(100L * 1024 * 1024))

        // 10 GiB 可用空间：预留 max(128 MiB, 5%=512 MiB) + 32 MiB = 544 MiB，剩余 ~9.47 GiB 突破 512 MiB 上限
        val tenGiB = 10L * 1024 * 1024 * 1024
        val budget = StorageBudgetPolicy.computeExtractBudgetBytes(tenGiB)
        assertTrue(budget > 8L * 1024 * 1024 * 1024)
        assertTrue(StorageBudgetPolicy.hasMinimumHeadroom(tenGiB))
        assertTrue((StorageBudgetPolicy.computeExportBudgetBytes(tenGiB) ?: 0L) > 8L * 1024 * 1024 * 1024)
        assertEquals(0L, StorageBudgetPolicy.computeExportBudgetBytes(100L * 1024 * 1024))
        assertEquals(null, StorageBudgetPolicy.computeExportBudgetBytes(null))
    }

    @Test
    fun textOnlyBackupOmitsPhotoFilesKeepsMetadataAndCloudGzipRejectsTextOnly() {
        val srcDir = createTempDirectory("backup_textonly_src").toFile()
        val stagingDir = createTempDirectory("backup_textonly_stage").toFile()
        try {
            val photoDir = File(srcDir, "photos").apply { mkdirs() }
            File(photoDir, "p1.jpg").writeBytes(byteArrayOf(1, 2, 3, 4))
            val payload = samplePayload(
                photos = listOf(Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/p1.jpg", sort = 0)),
            )

            val out = ByteArrayOutputStream()
            val report = BackupCodec.writeZip(payload, { File(srcDir, it) }, out, includePhotos = false)
            assertEquals(BackupPayload.MEDIA_MODE_TEXT_ONLY, report.mediaMode)
            assertEquals(0, report.writtenPhotos)
            assertTrue(report.missingPhotos.isEmpty())

            val staged = BackupCodec.extractZipToStaging(ByteArrayInputStream(out.toByteArray()), stagingDir)
            assertEquals(BackupPayload.MEDIA_MODE_TEXT_ONLY, staged.payload.mediaMode)
            assertEquals(0, staged.extractedPhotoCount)
            assertEquals(1, staged.payload.photos.size)

            // 仅文字包若被恶意塞入 photos/* 条目必须拒绝
            val tampered = ByteArrayOutputStream()
            ZipOutputStream(tampered).use { zos ->
                zos.putNextEntry(ZipEntry("data.json"))
                val txt = """
                    {
                      "version": 3, "exportedAt": 1700000000000, "mediaMode": "TEXT_ONLY",
                      "children": [{"id": 1, "name": "宝", "gender": "F", "birthDay": 20400}],
                      "growth": [], "vaccinations": [], "vaccineOptions": [], "diary": [], "careLogs": [], "medical": [],
                      "photos": [{"id": 1, "ownerType": "DIARY", "ownerId": 1, "path": "photos/p1.jpg", "sort": 0}]
                    }
                """.trimIndent()
                zos.write(txt.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("photos/p1.jpg"))
                zos.write(byteArrayOf(1, 2, 3))
                zos.closeEntry()
            }
            val tamperDir = createTempDirectory("tamper").toFile()
            try {
                BackupCodec.extractZipToStaging(ByteArrayInputStream(tampered.toByteArray()), tamperDir)
                fail("TEXT_ONLY zip containing photos/* must be rejected")
            } catch (_: IllegalArgumentException) {
                // expected
            } finally {
                tamperDir.deleteRecursively()
            }

            // 云端同步 gzip 解码拒绝 TEXT_ONLY
            val textOnlyGzip = ByteArrayOutputStream().apply {
                java.util.zip.GZIPOutputStream(this).use { gzos ->
                    val raw = """
                        {
                          "version": 3, "exportedAt": 1700000000000, "mediaMode": "TEXT_ONLY",
                          "children": [], "growth": [], "vaccinations": [], "vaccineOptions": [],
                          "diary": [], "careLogs": [], "medical": [], "photos": []
                        }
                    """.trimIndent()
                    gzos.write(raw.toByteArray(Charsets.UTF_8))
                }
            }.toByteArray()
            try {
                BackupCodec.decodePayloadGzip(ByteArrayInputStream(textOnlyGzip))
                fail("Cloud gzip decoder must reject TEXT_ONLY payload")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        } finally {
            srcDir.deleteRecursively()
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun extractAbortsSafelyWhenFreeSpaceDropsMidRestore() {
        val srcDir = createTempDirectory("backup_drop_src").toFile()
        val stagingDir = createTempDirectory("backup_drop_stage").toFile()
        try {
            val photoDir = File(srcDir, "photos").apply { mkdirs() }
            // 写 1 个 17 MiB 文件，跨过 16 MiB 复检阈值
            val size = 17 * 1024 * 1024
            val chunk = ByteArray(64 * 1024) { idx -> (idx * 31).toByte() }
            FileOutputStream(File(photoDir, "p1.jpg")).use { fos ->
                var rem = size
                while (rem > 0) {
                    val n = minOf(rem, chunk.size)
                    fos.write(chunk, 0, n)
                    rem -= n
                }
            }
            val payload = samplePayload(
                photos = listOf(Photo(id = 1, ownerType = Photo.DIARY, ownerId = 1, path = "photos/p1.jpg", sort = 0)),
            )
            val zipFile = File(srcDir, "out.zip")
            BufferedOutputStream(FileOutputStream(zipFile)).use { bos ->
                BackupCodec.writeZip(payload, { File(srcDir, it) }, bos, maxPhotoBytes = 25L * 1024 * 1024)
            }

            var calls = 0
            try {
                BufferedInputStream(FileInputStream(zipFile)).use { bis ->
                    BackupCodec.extractZipToStaging(
                        input = bis,
                        stagingRoot = stagingDir,
                        availableSpaceProvider = {
                            calls++
                            if (calls == 1) 2L * 1024 * 1024 * 1024 else 50L * 1024 * 1024 // 第 2 次复检模拟空间告急
                        },
                    )
                }
                fail("Should abort when headroom drops mid-extraction")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("空间"))
            }
        } finally {
            srcDir.deleteRecursively()
            stagingDir.deleteRecursively()
        }
    }

    @Test
    fun streamingBackupAndRestoreExceeds512MiBCapWithSha256Integrity() {
        val workDir = createTempDirectory("backup_560mib_stress").toFile()
        try {
            val photoDir = File(workDir, "src/photos").apply { mkdirs() }
            val stagingDir = File(workDir, "stage").apply { mkdirs() }
            val zipFile = File(workDir, "full_560mib.zip")

            // 28 个 20 MiB 不可压缩伪随机文件 = 560 MiB（严格大于旧 512 MiB 硬上限）
            val fileCount = 28
            val eachBytes = 20 * 1024 * 1024
            val baseBlock = ByteArray(64 * 1024).also { Random(20261203L).nextBytes(it) }
            val expectedHashes = mutableMapOf<String, ByteArray>()
            val photos = mutableListOf<Photo>()

            for (i in 1..fileCount) {
                val fileName = "big_%02d.jpg".format(i)
                val relPath = "photos/$fileName"
                val file = File(photoDir, fileName)
                val md = MessageDigest.getInstance("SHA-256")
                BufferedOutputStream(FileOutputStream(file), 64 * 1024).use { bos ->
                    var rem = eachBytes
                    var blockIdx = 0
                    while (rem > 0) {
                        val n = minOf(rem, baseBlock.size)
                        // 修改首尾字节确保每个文件与每块内容各不相同且无法跨文件合并
                        baseBlock[0] = (i and 0xFF).toByte()
                        baseBlock[1] = (blockIdx and 0xFF).toByte()
                        bos.write(baseBlock, 0, n)
                        md.update(baseBlock, 0, n)
                        rem -= n
                        blockIdx++
                    }
                }
                expectedHashes[fileName] = md.digest()
                photos += Photo(id = i.toLong(), ownerType = Photo.DIARY, ownerId = 1, path = relPath, sort = i)
            }

            val payload = samplePayload(photos = photos)
            val report = BufferedOutputStream(FileOutputStream(zipFile), 64 * 1024).use { bos ->
                BackupCodec.writeZip(
                    payload = payload,
                    photoReader = { File(workDir, "src/$it") },
                    output = bos,
                    includePhotos = true,
                )
            }
            assertEquals(fileCount, report.writtenPhotos)
            assertTrue("Total written bytes should exceed 512 MiB", report.totalBytesWritten > 512L * 1024 * 1024)

            val staged = BufferedInputStream(FileInputStream(zipFile), 64 * 1024).use { bis ->
                BackupCodec.extractZipToStaging(
                    input = bis,
                    stagingRoot = stagingDir,
                    availableSpaceProvider = { 10L * 1024 * 1024 * 1024 },
                )
            }
            assertEquals(fileCount, staged.extractedPhotoCount)
            assertEquals(fileCount, staged.verifiedPhotoCount)
            assertTrue(staged.corruptedPhotos.isEmpty())
            assertEquals(payload, staged.payload.copy(photoChecksums = emptyMap()))

            val verifyBuf = ByteArray(64 * 1024)
            expectedHashes.forEach { (fileName, expectedSha) ->
                val extracted = File(staged.stagedPhotosDir, fileName)
                assertEquals(eachBytes.toLong(), extracted.length())
                val md = MessageDigest.getInstance("SHA-256")
                BufferedInputStream(FileInputStream(extracted), 64 * 1024).use { bis ->
                    while (true) {
                        val n = bis.read(verifyBuf)
                        if (n <= 0) break
                        md.update(verifyBuf, 0, n)
                    }
                }
                assertArrayEquals("SHA-256 mismatch for $fileName", expectedSha, md.digest())
            }
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun duplicateChildSyncIdRejectedInBothFormatsButLegacyBlankIdsRemainValid() {
        val base = samplePayload(emptyList())
        val child = base.children.single()
        val twins = base.copy(children = listOf(child, child.copy(id = 2)))
        BackupCodec.validatePayloadIntegrity(twins)
        val duplicate = twins.copy(children = twins.children.map { it.copy(syncId = "same") })
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.decodePayloadGzip(BackupCodec.encodePayloadGzip(duplicate).inputStream())
        }
        val dir = createTempDirectory().toFile()
        try {
            val zip = ByteArrayOutputStream()
            BackupCodec.writeZip(duplicate, { null }, zip)
            val error = assertThrows(IllegalArgumentException::class.java) {
                BackupCodec.extractZipToStaging(zip.toByteArray().inputStream(), dir)
            }
            assertTrue(error.message.orEmpty().contains("重复的宝宝同步标识"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun validatePayloadIntegrity_andPreviewPrefixIsolation() {
        val validChild = Child(id = 1, name = "宝", gender = "F", birthDay = 20400, syncId = "c1", updatedAt = 100L)
        val brokenPayload = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = 1_700_000_000_000L,
            children = listOf(validChild),
            growth = listOf(GrowthRecord(id = 1, childId = 999L, day = 20410, weightKg = 5.0)),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = emptyList(),
            careLogs = emptyList(),
            medical = emptyList(),
            photos = emptyList(),
        )
        try {
            BackupCodec.validatePayloadIntegrity(brokenPayload)
            fail("Payload with orphan childId foreign key must be rejected during preview validation")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        // PREVIEW_PREFIX 目录不应被常规恢复孤儿清理误删，仅由 cleanupStalePreviewDirs 清理
        val rootDir = createTempDirectory("preview_isolation").toFile()
        try {
            val previewDir = File(rootDir, "${RestorePhotoSwapJournal.PREVIEW_PREFIX}abc").apply { mkdirs() }
            val stagingDir = File(rootDir, "${RestorePhotoSwapJournal.STAGED_PREFIX}old").apply { mkdirs() }
            RestorePhotoSwapJournal.recoverPendingIfNeeded(rootDir) { "" }
            assertTrue("Preview dir must survive normal orphan cleanup while dialog is open", previewDir.exists())
            assertTrue("Stale staging dir should be cleaned up", !stagingDir.exists())

            RestorePhotoSwapJournal.cleanupStalePreviewDirs(rootDir, maxAgeMillis = 0L)
            assertTrue("Cold-start cleanupStalePreviewDirs should remove leftover preview dir", !previewDir.exists())

            // MARKER_V3_COMMITTED 在 DB 已提交但照片切换失败、用户后续再次编辑导致 DB 指纹变化后，仍必须前滚保留暂存照片
            val stagedV3 = File(rootDir, "${RestorePhotoSwapJournal.STAGED_PREFIX}v3").apply { mkdirs() }
            val stagedV3Photos = File(stagedV3, "photos").apply { mkdirs() }
            File(stagedV3Photos, "committed_pic.jpg").writeBytes(byteArrayOf(9, 8, 7))
            RestorePhotoSwapJournal.writeMarker(
                rootDir,
                PendingRestoreMarker(
                    stagedDirName = stagedV3.name,
                    oldDirName = "${RestorePhotoSwapJournal.OLD_PHOTOS_PREFIX}v3",
                    expectedSignature = "ORIGINAL_SIG",
                    markerVersion = 3,
                    dbCommitted = true,
                ),
            )
            var rolledForward = false
            assertTrue(
                RestorePhotoSwapJournal.recoverPendingIfNeeded(
                    rootDir = rootDir,
                    legacyDbSignatureProvider = null,
                    currentDbSignatureProvider = { "EDITED_DIFFERENT_SIG" },
                    onRolledForward = { rolledForward = true },
                )
            )
            assertTrue(rolledForward)
            assertTrue(File(rootDir, "photos/committed_pic.jpg").exists())
        } finally {
            rootDir.deleteRecursively()
        }

        // ZIP 版本门禁：含 v4.9 待问问题或儿保生长关联时写入 version=5，防止旧版静默丢失新字段
        val v49Payload = brokenPayload.copy(
            growth = emptyList(),
            checkupQuestions = listOf(
                com.family.babygrowth.data.db.CheckupQuestionEntity(
                    id = 1, childId = 1, syncId = "q1", text = "要补维D吗", checked = false, createdAt = 100L, updatedAt = 100L,
                )
            ),
            hasCheckupQuestionsSection = true,
        )
        assertTrue(v49Payload.hasV49OnlyData())
        val zipBytes = ByteArrayOutputStream()
        BackupCodec.writeZip(v49Payload, { File("/nonexistent") }, zipBytes, includePhotos = false)
        val extractDir = createTempDirectory("v49_zip_gate").toFile()
        try {
            val extracted = BackupCodec.extractZipToStaging(zipBytes.toByteArray().inputStream(), extractDir)
            assertEquals(BackupPayload.CURRENT_VERSION, extracted.payload.version)
            assertEquals(1, extracted.payload.checkupQuestions.size)
        } finally {
            extractDir.deleteRecursively()
        }
    }

    @Test
    fun zipV6_roundTrip_withDiaryVideos_andClaritySampleSizeGuard() {
        val mediaRoot = createTempDirectory("v50_video_media").toFile()
        val extractDir = createTempDirectory("v50_video_extract").toFile()
        try {
            val videosDir = File(mediaRoot, "videos").apply { mkdirs() }
            val mp4File = File(videosDir, "vid1.mp4").apply { writeBytes(ByteArray(2048) { (it % 127).toByte() }) }
            val posterFile = File(videosDir, "vid1_poster.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())) }
            val child = Child(id = 1, name = "团团", gender = "F", birthDay = 20400, syncId = "c1", updatedAt = 100L)
            val diary = DiaryEntry(id = 10, childId = 1, time = 1_750_000_000_000L, title = "第一次笑出声", content = "录下来了", syncId = "d1", updatedAt = 200L)
            val video = com.family.babygrowth.data.db.DiaryVideo(
                id = 1,
                childId = 1,
                diarySyncId = "d1",
                videoPath = "videos/vid1.mp4",
                posterPath = "videos/vid1_poster.jpg",
                durationMs = 12_500L,
                sizeBytes = mp4File.length(),
                sha256 = "abc123",
                mimeType = "video/mp4",
                sort = 0,
                syncId = "v1",
                updatedAt = 210L,
            )
            val payload = BackupPayload(
                version = BackupPayload.CURRENT_VERSION,
                exportedAt = 300L,
                children = listOf(child),
                growth = emptyList(),
                vaccinations = emptyList(),
                vaccineOptions = emptyList(),
                careLogs = emptyList(),
                diary = listOf(diary),
                medical = emptyList(),
                photos = emptyList(),
                diaryVideos = listOf(video),
                hasDiaryVideosSection = true,
            )
            val zipOut = ByteArrayOutputStream()
            BackupCodec.writeZip(payload, { rel -> File(mediaRoot, rel) }, zipOut, includePhotos = true)
            val extracted = BackupCodec.extractZipToStaging(zipOut.toByteArray().inputStream(), extractDir)
            assertEquals(BackupPayload.CURRENT_VERSION, extracted.payload.version)
            assertTrue(extracted.payload.hasDiaryVideosSection)
            assertEquals(1, extracted.payload.diaryVideos.size)
            assertEquals("videos/vid1.mp4", extracted.payload.diaryVideos.single().videoPath)
            assertTrue(File(extractDir, "videos/vid1.mp4").exists())
            assertEquals(mp4File.length(), File(extractDir, "videos/vid1.mp4").length())
            assertTrue(File(extractDir, "videos/vid1_poster.jpg").exists())
            assertEquals(posterFile.length(), File(extractDir, "videos/vid1_poster.jpg").length())

            // 验证 16MP 解码像素预算与清晰度优先采样策略
            assertEquals(1, com.family.babygrowth.data.PhotoStore.computeSafeSampleSize(2560, 1920, 2560, 16_000_000L))
            val hugeSample = com.family.babygrowth.data.PhotoStore.computeSafeSampleSize(12000, 9000, 2560, 16_000_000L)
            assertTrue(hugeSample >= 4)
            assertTrue((12000L / hugeSample) * (9000L / hugeSample) <= 16_000_000L)

            // 验证 RestorePhotoSwapJournal 替换同长度但内容损坏的本地视频文件（按 SHA-256 校验，而非仅看长度）
            val swapRoot = createTempDirectory("v50_video_swap").toFile()
            try {
                val liveVideos = File(swapRoot, "videos").apply { mkdirs() }
                val corruptLocal = File(liveVideos, "vid1.mp4").apply { writeBytes(ByteArray(2048) { 0x55.toByte() }) }
                val stagedDir = File(swapRoot, "restore_staging_v6").apply { mkdirs() }
                File(stagedDir, "photos").mkdirs()
                val stagedVideos = File(stagedDir, "videos").apply { mkdirs() }
                File(stagedVideos, "vid1.mp4").writeBytes(mp4File.readBytes())
                RestorePhotoSwapJournal.commitPhotoDirectorySwap(swapRoot, stagedDir, File(swapRoot, "photos_old_v6"))
                assertTrue(corruptLocal.readBytes().contentEquals(mp4File.readBytes()))
            } finally {
                swapRoot.deleteRecursively()
            }
        } finally {
            mediaRoot.deleteRecursively()
            extractDir.deleteRecursively()
        }
    }
}
