package com.family.babygrowth

import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupPayload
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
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
            assertEquals(payload, staged.payload)
            assertEquals(2, staged.extractedPhotoCount)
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
        )
        val gz = BackupCodec.encodePayloadGzip(payload)
        assertTrue(gz.size < 2048)
        val decoded = BackupCodec.decodePayloadGzip(ByteArrayInputStream(gz))
        assertEquals(payload, decoded)
    }

    @Test(expected = IllegalArgumentException::class)
    fun gzipPayloadDecodeEnforcesMaxSizeLimit() {
        val payload = samplePayload(emptyList())
        val gz = BackupCodec.encodePayloadGzip(payload)
        BackupCodec.decodePayloadGzip(ByteArrayInputStream(gz), maxBytes = 64)
    }
}
