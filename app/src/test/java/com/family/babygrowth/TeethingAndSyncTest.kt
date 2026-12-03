package com.family.babygrowth

import com.family.babygrowth.data.IllnessCodec
import com.family.babygrowth.data.IllnessDetails
import com.family.babygrowth.data.MeasureSite
import com.family.babygrowth.data.ToothArch
import com.family.babygrowth.data.ToothArchLayout
import com.family.babygrowth.data.ToothCatalog
import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.PendingRestoreMarker
import com.family.babygrowth.data.backup.RestorePhotoSwapJournal
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.SyncTombstone
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.data.sync.FamilySyncMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.math.hypot

class TeethingAndSyncTest {

    @Test
    fun toothCatalogDefines20UniqueSymmetricDeciduousTeeth() {
        assertEquals(20, ToothCatalog.ALL.size)
        assertEquals(10, ToothCatalog.UPPER_ARCH.size)
        assertEquals(10, ToothCatalog.LOWER_ARCH.size)
        assertEquals(20, ToothCatalog.ALL.map { it.key }.toSet().size)
        assertEquals((0..9).toList(), ToothCatalog.UPPER_ARCH.map { it.archIndex })
        assertEquals((0..9).toList(), ToothCatalog.LOWER_ARCH.map { it.archIndex })
        assertTrue(ToothCatalog.UPPER_ARCH.all { it.arch == ToothArch.UPPER })
        assertTrue(ToothCatalog.LOWER_ARCH.all { it.arch == ToothArch.LOWER })
        assertTrue(ToothCatalog.ALL.all { it.fullName.isNotBlank() && it.typicalMonths.isNotBlank() })
        assertEquals("右下乳中切牙", ToothCatalog.byKey("81")?.fullName)
    }

    @Test
    fun toothArchLayoutIsSymmetricInwardFacingNonOverlappingAndHitsAccurately() {
        for (w in listOf(200f, 240f, 320f, 340f)) {
            val h = w / 0.96f
            val slots = ToothArchLayout.layoutSlots(w, h)
            assertEquals(20, slots.size)
            val byKey = slots.associateBy { it.def.key }

            // 1. 全部 20 颗牙严格位于安全画布边界内
            for (s in slots) {
                val r = hypot(s.halfWidth.toDouble(), s.halfHeight.toDouble()).toFloat()
                assertTrue("w=$w ${s.def.key} left out of bounds", s.cx - r > 0f)
                assertTrue("w=$w ${s.def.key} right out of bounds", s.cx + r < w)
                assertTrue("w=$w ${s.def.key} top out of bounds", s.cy - r > 0f)
                assertTrue("w=$w ${s.def.key} bottom out of bounds", s.cy + r < h)
            }

            // 2. 左右镜像对称 + 上下镜像对称
            for (pair in listOf("51" to "61", "52" to "62", "53" to "63", "54" to "64", "55" to "65", "81" to "71", "85" to "75")) {
                val l = byKey.getValue(pair.first)
                val r = byKey.getValue(pair.second)
                assertEquals("Mirror X for $pair", w, l.cx + r.cx, 0.05f)
                assertEquals("Mirror Y for $pair", l.cy, r.cy, 0.05f)
            }
            assertEquals("Upper/Lower mirror Y", h, byKey.getValue("51").cy + byKey.getValue("81").cy, 0.05f)

            // 3. 上下颌四颗尖牙尖端（局部 +Y）均严格朝向口腔中心（绝不外翻）
            val mouthCx = w * 0.5f
            val mouthCy = h * 0.5f
            for (canineKey in listOf("53", "63", "83", "73")) {
                val slot = byKey.getValue(canineKey)
                val (tipX, tipY) = ToothArchLayout.localToWorld(slot, 0f, slot.halfHeight)
                val centerToMouth = hypot((slot.cx - mouthCx).toDouble(), (slot.cy - mouthCy).toDouble())
                val tipToMouth = hypot((tipX - mouthCx).toDouble(), (tipY - mouthCy).toDouble())
                assertTrue("Canine $canineKey tip must point inward toward mouth center (w=$w)", tipToMouth < centerToMouth)
            }

            // 4. 20 颗牙旋转后轮廓（含 2.4dp 选中描边外半宽）两两保持正净距，零重叠
            val strokeHalf = 1.2f * (w / 320f)
            for (i in slots.indices) {
                for (j in i + 1 until slots.size) {
                    val a = slots[i]
                    val b = slots[j]
                    val (bTipX, bTipY) = ToothArchLayout.localToWorld(b, 0f, 0f)
                    val dist = hypot((a.cx - bTipX).toDouble(), (a.cy - bTipY).toDouble()).toFloat()
                    val conservativeHalfSum = maxOf(a.halfWidth, a.halfHeight) + maxOf(b.halfWidth, b.halfHeight) + strokeHalf * 2f
                    assertTrue(
                        "w=$w Teeth ${a.def.key} & ${b.def.key} clearance insufficient: dist=$dist <= $conservativeHalfSum",
                        dist > conservativeHalfSum,
                    )
                }
            }

            // 5. 轮廓逆变换精准命中：每颗牙中心与轮廓内微偏均命中自身；口腔空白区域（含距 81 约 26dp 处）返回 null
            val tol = 4f * (w / 320f)
            for (s in slots) {
                assertEquals(s.def.key, ToothArchLayout.hitTest(s.cx, s.cy, slots, tolerancePx = tol)?.key)
                assertEquals(s.def.key, ToothArchLayout.hitTest(s.cx + 2f, s.cy - 1f, slots, tolerancePx = tol)?.key)
            }
            assertEquals(null, ToothArchLayout.hitTest(w * 0.5f, h * 0.5f, slots, tolerancePx = tol))
            val s81 = byKey.getValue("81")
            assertEquals(null, ToothArchLayout.hitTest(s81.cx, s81.cy - 26f * (w / 320f), slots, tolerancePx = tol))
        }
    }

    @Test
    fun mixedVersionV38AndV39RoundTripPreservesStructuredIllnessDetails() {
        val child = Child(id = 1, name = "小宝", gender = "M", birthDay = 20000, syncId = "child-1", updatedAt = 100)
        val illness = IllnessDetails(
            eventTime = 1_750_000_000_000L,
            tempC = 38.7,
            measureSite = MeasureSite.EAR,
            medName = "布洛芬",
            medDose = "2.5ml",
            symptoms = listOf("流涕鼻塞"),
            revisedAt = 1000L,
        )
        val v39Payload = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = 1000L,
            children = listOf(child),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = emptyList(),
            careLogs = emptyList(),
            medical = listOf(
                MedicalRecord(
                    id = 10,
                    childId = 1,
                    day = 20200,
                    kind = MedicalRecord.ILLNESS,
                    title = "体温 38.7℃（耳温） · 用药 布洛芬 2.5ml",
                    note = "多喝温水",
                    syncId = "med-1",
                    updatedAt = 1000L,
                    illnessDetails = illness,
                )
            ),
            photos = emptyList(),
        )
        val v38Edited = v39Payload.copy(
            exportedAt = 2000L,
            medical = listOf(
                v39Payload.medical.first().copy(
                    note = "多喝温水，已退热",
                    updatedAt = 2000L,
                    illnessDetails = null,
                )
            ),
        )

        val forward = FamilySyncMerger.merge(v39Payload, v38Edited, nowMillis = 3000L).merged
        val reverse = FamilySyncMerger.merge(v38Edited, v39Payload, nowMillis = 3000L).merged

        assertEquals(FamilySyncMerger.semanticSignature(forward), FamilySyncMerger.semanticSignature(reverse))
        val mergedMed = forward.medical.single()
        assertEquals("多喝温水，已退热", mergedMed.note)
        val details = mergedMed.illnessDetails
        assertNotNull("旧版 null 不得抹除新版结构化病程详情", details)
        assertEquals(38.7, details!!.tempC!!, 0.001)
        assertEquals("布洛芬", details.medName)
    }

    @Test
    fun equalRevisionMedicalMergeWithDifferentPhotosAndPipeDelimitersIsCommutative() {
        val child = Child(id = 1, name = "小宝", gender = "M", birthDay = 20000, syncId = "child-1", updatedAt = 100)
        val dA = IllnessDetails(eventTime = 1_750_000_000_000L, medName = "A|B", medDose = "C", revisedAt = 500L)
        val dB = IllnessDetails(eventTime = 1_750_000_000_000L, medName = "A", medDose = "B|C", revisedAt = 500L)
        assertNotEquals(IllnessCodec.canonicalSignature(dA), IllnessCodec.canonicalSignature(dB))

        val baseMed = MedicalRecord(id = 1, childId = 1, day = 20200, kind = MedicalRecord.ILLNESS, title = "记录", syncId = "med-tie", updatedAt = 500L)
        val sideA = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = 500L,
            children = listOf(child),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = emptyList(),
            careLogs = emptyList(),
            medical = listOf(baseMed.copy(illnessDetails = dA)),
            photos = listOf(Photo(id = 1, ownerType = Photo.MEDICAL, ownerId = 1, path = "photos/a.jpg", sort = 0)),
        )
        val sideB = sideA.copy(
            medical = listOf(baseMed.copy(illnessDetails = dB)),
            photos = listOf(Photo(id = 2, ownerType = Photo.MEDICAL, ownerId = 1, path = "photos/b.jpg", sort = 0)),
        )

        val ab = FamilySyncMerger.merge(sideA, sideB, nowMillis = 600L).merged
        val ba = FamilySyncMerger.merge(sideB, sideA, nowMillis = 600L).merged
        assertEquals(FamilySyncMerger.semanticSignature(ab), FamilySyncMerger.semanticSignature(ba))
        assertEquals(ab.photos.map { it.path }, ba.photos.map { it.path })
    }

    @Test
    fun medicalTombstoneIsTerminalAndToothDeleteWinsTies() {
        val child = Child(id = 1, name = "小宝", gender = "F", birthDay = 20000, syncId = "child-1", updatedAt = 100)
        val v39 = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = 10L,
            children = listOf(child),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = emptyList(),
            careLogs = emptyList(),
            medical = listOf(
                MedicalRecord(
                    id = 1,
                    childId = 1,
                    day = 20200,
                    kind = MedicalRecord.ILLNESS,
                    syncId = "med-del",
                    updatedAt = 10L,
                    illnessDetails = IllnessDetails(eventTime = 1_750_000_000_000L, tempC = 38.2, revisedAt = 10L),
                )
            ),
            photos = emptyList(),
            teeth = listOf(
                ToothRecord(id = 1, childId = 1, toothKey = "81", eruptedDay = 20210, syncId = "child-1:81", updatedAt = 20L),
            ),
        )
        val deletedPeer = v39.copy(
            exportedAt = 20L,
            medical = emptyList(),
            teeth = emptyList(),
            tombstones = listOf(
                SyncTombstone(SyncTombstone.MEDICAL, "med-del", 20L),
                SyncTombstone(SyncTombstone.TOOTH, "child-1:81", 20L), // 同时间戳删除胜出
            ),
        )
        val v38LateTextEdit = v39.copy(
            exportedAt = 30L,
            medical = listOf(v39.medical.first().copy(note = "旧端后改备注", updatedAt = 30L, illnessDetails = null)),
            teeth = emptyList(),
        )

        // 两种合并顺序最终都不得复活已删除的病程记录或乳牙
        val order1 = FamilySyncMerger.merge(
            FamilySyncMerger.merge(v39, v38LateTextEdit, 40L).merged,
            deletedPeer,
            40L,
        ).merged
        val order2 = FamilySyncMerger.merge(
            FamilySyncMerger.merge(v39, deletedPeer, 40L).merged,
            v38LateTextEdit,
            40L,
        ).merged

        assertTrue(order1.medical.isEmpty())
        assertTrue(order2.medical.isEmpty())
        assertTrue(order1.teeth.isEmpty())
        assertTrue(order2.teeth.isEmpty())
        assertEquals(FamilySyncMerger.semanticSignature(order1), FamilySyncMerger.semanticSignature(order2))
    }

    @Test
    fun longOffline14DayMergeHandlesConcurrentTeethEditsTombstonesAndZipVersioning() {
        val childA = Child(id = 1, name = "小宝", gender = "F", birthDay = 20000, syncId = "child-1", updatedAt = 100)
        val childB = childA.copy(id = 9)
        val day1 = 1_750_000_000_000L
        val day14 = day1 + 14L * 24 * 3_600_000L

        val deviceA = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = day14,
            children = listOf(childA),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = emptyList(),
            careLogs = emptyList(),
            medical = emptyList(),
            photos = emptyList(),
            teeth = listOf(
                ToothRecord(id = 1, childId = 1, toothKey = "81", eruptedDay = 20210, note = "第一颗", syncId = "child-1:81", updatedAt = day1 + 5000),
                ToothRecord(id = 2, childId = 1, toothKey = "71", eruptedDay = 20215, note = "最新备注", syncId = "child-1:71", updatedAt = day14),
            ),
            tombstones = listOf(
                SyncTombstone(SyncTombstone.TOOTH, "child-1:51", day14 - 1000L),
            ),
        )
        val deviceB = BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = day14 - 500,
            children = listOf(childB),
            growth = emptyList(),
            vaccinations = emptyList(),
            vaccineOptions = emptyList(),
            diary = emptyList(),
            careLogs = emptyList(),
            medical = emptyList(),
            photos = emptyList(),
            teeth = listOf(
                ToothRecord(id = 5, childId = 9, toothKey = "51", eruptedDay = 20205, syncId = "child-1:51", updatedAt = day1),
                ToothRecord(id = 6, childId = 9, toothKey = "71", eruptedDay = 20214, note = "旧备注", syncId = "child-1:71", updatedAt = day1 + 1000),
                ToothRecord(id = 7, childId = 9, toothKey = "82", eruptedDay = 20230, note = "离线新增", syncId = "child-1:82", updatedAt = day14 - 2000),
            ),
        )

        val mergedAB = FamilySyncMerger.merge(deviceA, deviceB, nowMillis = day14 + 1000).merged
        val mergedBA = FamilySyncMerger.merge(deviceB, deviceA, nowMillis = day14 + 1000).merged

        assertEquals(FamilySyncMerger.semanticSignature(mergedAB), FamilySyncMerger.semanticSignature(mergedBA))
        val byKey = mergedAB.teeth.associateBy { it.toothKey }
        assertEquals(setOf("81", "71", "82"), byKey.keys)
        assertEquals("最新备注", byKey["71"]?.note)
        assertEquals("离线新增", byKey["82"]?.note)

        // 云同步 gzip 仍维持 CLOUD_SYNC_VERSION = 2 且完整编解码 teeth
        val gz = BackupCodec.encodePayloadGzip(mergedAB)
        val decoded = BackupCodec.decodePayloadGzip(ByteArrayInputStream(gz))
        assertEquals(BackupPayload.CLOUD_SYNC_VERSION, decoded.version)
        assertEquals(3, decoded.teeth.size)

        // 手动 ZIP 写入 CURRENT_VERSION（防止旧版静默丢新字段）
        val zipOut = ByteArrayOutputStream()
        BackupCodec.writeZip(mergedAB, photoReader = { null }, output = zipOut, includePhotos = false)
        val tmpDir = Files.createTempDirectory("zip_v4_test").toFile()
        try {
            val staged = BackupCodec.extractZipToStaging(ByteArrayInputStream(zipOut.toByteArray()), tmpDir)
            assertEquals(BackupPayload.CURRENT_VERSION, staged.payload.version)
            assertEquals(3, staged.payload.teeth.size)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun v39StartupRecoversInterruptedV38RestoreMarkerAndTrailingNewline() {
        val rootDir = Files.createTempDirectory("restore_journal_v38_test").toFile()
        try {
            val child = Child(id = 1, name = "小宝", gender = "M", birthDay = 20000, syncId = "child-1", updatedAt = 100)
            val payload = BackupPayload(
                version = 3,
                exportedAt = 500L,
                children = listOf(child),
                growth = emptyList(),
                vaccinations = emptyList(),
                vaccineOptions = emptyList(),
                diary = emptyList(),
                careLogs = emptyList(),
                medical = listOf(
                    MedicalRecord(id = 1, childId = 1, day = 20200, kind = MedicalRecord.CHECKUP, title = "体检", syncId = "m1", updatedAt = 100L)
                ),
                photos = emptyList(),
            )
            val stagedRoot = File(rootDir, "${RestorePhotoSwapJournal.STAGED_PREFIX}abc")
            val stagedPhotos = File(stagedRoot, "photos").apply { mkdirs() }
            File(stagedPhotos, "restored.jpg").writeText("photo-bytes")

            // 模拟 v3.8 遗留的无版本号 marker（使用旧 v3.8 签名，且 DB 事务刚提交、目录切换前进程被杀）
            val v38Sig = FamilySyncMerger.legacyV38SemanticSignature(payload)
            RestorePhotoSwapJournal.writeMarker(
                rootDir,
                PendingRestoreMarker(
                    stagedDirName = stagedRoot.name,
                    oldDirName = "${RestorePhotoSwapJournal.OLD_PHOTOS_PREFIX}abc",
                    expectedSignature = v38Sig,
                    markerVersion = 1,
                ),
            )

            // v3.9 启动恢复：semanticSignature 带尾部换行且 medical 多了一段空 illnessDetails 槽位，仍应命中旧签名并成功前滚
            val recovered = RestorePhotoSwapJournal.recoverPendingIfNeeded(
                rootDir = rootDir,
                currentDbSignatureProvider = { FamilySyncMerger.semanticSignature(payload) },
                legacyDbSignatureProvider = {
                    if (!payload.hasV39OnlyData()) FamilySyncMerger.legacyV38SemanticSignature(payload) else null
                },
            )
            assertTrue(recovered)
            assertTrue("前滚后照片应成功落盘至 live photos/", File(rootDir, "photos/restored.jpg").exists())
            assertFalse("恢复完成后 marker 应被清理", RestorePhotoSwapJournal.markerFile(rootDir).exists())
        } finally {
            rootDir.deleteRecursively()
        }
    }
}
