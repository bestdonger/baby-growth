package com.family.babygrowth

import com.family.babygrowth.data.FamilyRole
import com.family.babygrowth.data.IllnessDetails
import com.family.babygrowth.data.IllnessHelper
import com.family.babygrowth.data.backup.BackupCodec
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.ReadableArchiveExporter
import com.family.babygrowth.data.db.CheckupQuestionEntity
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.FamilyMember
import com.family.babygrowth.data.db.MIGRATION_7_8
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.SyncTombstone
import com.family.babygrowth.data.sync.FamilySyncMerger
import com.family.babygrowth.data.sync.S3ObjectEntry
import com.family.babygrowth.data.sync.S3PhotoGcPolicy
import com.family.babygrowth.ui.diary.DiaryGalleryHelper
import com.family.babygrowth.ui.diary.DiarySearchHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipInputStream
import kotlin.io.path.createTempDirectory

class FamilyIdentityAndCommentSyncTest {

    private fun basePayload(
        children: List<Child> = listOf(Child(id = 1, name = "小糖果", gender = "F", birthDay = 20400, syncId = "child-1", updatedAt = 1000L)),
        diary: List<DiaryEntry> = emptyList(),
        medical: List<MedicalRecord> = emptyList(),
        checkupQuestions: List<CheckupQuestionEntity> = emptyList(),
        familyMembers: List<FamilyMember> = emptyList(),
        diaryComments: List<DiaryComment> = emptyList(),
        tombstones: List<SyncTombstone> = emptyList(),
        hasFamilyMembersSection: Boolean = true,
        hasDiaryCommentsSection: Boolean = true,
        hasCheckupQuestionsSection: Boolean = true,
    ) = BackupPayload(
        version = BackupPayload.CURRENT_VERSION,
        exportedAt = 2000L,
        children = children,
        growth = emptyList(),
        vaccinations = emptyList(),
        vaccineOptions = emptyList(),
        diary = diary,
        careLogs = emptyList(),
        medical = medical,
        photos = emptyList(),
        tombstones = tombstones,
        checkupQuestions = checkupQuestions,
        hasCheckupQuestionsSection = hasCheckupQuestionsSection,
        familyMembers = familyMembers,
        hasFamilyMembersSection = hasFamilyMembersSection,
        diaryComments = diaryComments,
        hasDiaryCommentsSection = hasDiaryCommentsSection,
    )

    @Test
    fun singletonRolesMergeWithoutDuplicatesAndRespectAvatarClearedAt() {
        val momSyncId = requireNotNull(FamilyRole.MOM.singletonSyncId)
        val phoneAMom = FamilyMember(
            syncId = momSyncId,
            roleCode = FamilyRole.MOM.code,
            displayName = "妈妈",
            avatarPath = "avatars/mom_custom.jpg",
            avatarClearedAt = 0L,
            updatedAt = 2000L,
        )
        val phoneBMomDefault = FamilyMember(
            syncId = momSyncId,
            roleCode = FamilyRole.MOM.code,
            displayName = "妈妈",
            avatarPath = null,
            avatarClearedAt = 0L,
            updatedAt = 2500L, // 即使 B 较晚默认选中妈妈，未显式清除头像也不应抹掉 A 的自定义头像
        )
        val phoneAAunt = FamilyMember(
            syncId = "uuid-aunt-1",
            roleCode = FamilyRole.AUNT_PATERNAL.code,
            displayName = "大姑姑",
            updatedAt = 2000L,
        )
        val phoneBAunt = FamilyMember(
            syncId = "uuid-aunt-2",
            roleCode = FamilyRole.AUNT_PATERNAL.code,
            displayName = "小姑姑",
            updatedAt = 2100L,
        )

        val merged1 = FamilySyncMerger.merge(
            local = basePayload(familyMembers = listOf(phoneAMom, phoneAAunt)),
            remote = basePayload(familyMembers = listOf(phoneBMomDefault, phoneBAunt)),
        ).merged
        assertEquals(3, merged1.familyMembers.size)
        val mergedMom1 = merged1.familyMembers.first { it.syncId == FamilyRole.MOM.singletonSyncId }
        assertEquals("avatars/mom_custom.jpg", mergedMom1.avatarPath)

        // 显式清除头像（avatarClearedAt > A.updatedAt）必须生效，防止旧头像复活
        val phoneBMomCleared = phoneBMomDefault.copy(
            avatarPath = null,
            avatarClearedAt = 3000L,
            updatedAt = 3000L,
        )
        val merged2 = FamilySyncMerger.merge(
            local = basePayload(familyMembers = listOf(phoneAMom)),
            remote = basePayload(familyMembers = listOf(phoneBMomCleared)),
        ).merged
        val mergedMom2 = merged2.familyMembers.first { it.syncId == FamilyRole.MOM.singletonSyncId }
        assertNull(mergedMom2.avatarPath)
        assertEquals(3000L, mergedMom2.avatarClearedAt)

        // 清除之后再次上传更新的头像（updatedAt > avatarClearedAt）必须生效
        val phoneAMomNewAvatar = phoneAMom.copy(
            avatarPath = "avatars/mom_v2.jpg",
            avatarUpdatedAt = 4000L,
            avatarClearedAt = 3000L,
            updatedAt = 4000L,
        )
        val merged3 = FamilySyncMerger.merge(
            local = basePayload(familyMembers = listOf(phoneAMomNewAvatar)),
            remote = basePayload(familyMembers = listOf(phoneBMomCleared)),
        ).merged
        val mergedMom3 = merged3.familyMembers.first { it.syncId == FamilyRole.MOM.singletonSyncId }
        assertEquals("avatars/mom_v2.jpg", mergedMom3.avatarPath)

        // 回归验证（P1-3）：A 清除头像后，离线 B 仅改名或停用（不换头像）绝不能复活旧头像，且合并满足交换律与结合律
        val stateOrig = basePayload(
            familyMembers = listOf(
                FamilyMember(
                    syncId = momSyncId,
                    roleCode = FamilyRole.MOM.code,
                    displayName = "妈妈",
                    avatarPath = "avatars/old.jpg",
                    avatarUpdatedAt = 1000L,
                    avatarClearedAt = 0L,
                    updatedAt = 1000L,
                )
            )
        )
        val stateACleared = basePayload(
            familyMembers = listOf(
                FamilyMember(
                    syncId = momSyncId,
                    roleCode = FamilyRole.MOM.code,
                    displayName = "妈妈",
                    avatarPath = null,
                    avatarUpdatedAt = 1000L,
                    avatarClearedAt = 2000L,
                    updatedAt = 2000L,
                )
            )
        )
        val stateBRenamed = basePayload(
            familyMembers = listOf(
                FamilyMember(
                    syncId = momSyncId,
                    roleCode = FamilyRole.MOM.code,
                    displayName = "糖果妈妈",
                    avatarPath = "avatars/old.jpg",
                    avatarUpdatedAt = 1000L,
                    avatarClearedAt = 0L,
                    updatedAt = 3000L,
                )
            )
        )
        val order1 = FamilySyncMerger.merge(FamilySyncMerger.merge(stateOrig, stateACleared).merged, stateBRenamed).merged
        val order2 = FamilySyncMerger.merge(FamilySyncMerger.merge(stateBRenamed, stateOrig).merged, stateACleared).merged
        assertNull(order1.familyMembers.single().avatarPath)
        assertNull(order2.familyMembers.single().avatarPath)
        assertEquals("糖果妈妈", order1.familyMembers.single().displayName)
        assertEquals("糖果妈妈", order2.familyMembers.single().displayName)
    }

    @Test(expected = IllegalArgumentException::class)
    fun backupCodecRejectsOrphanDiaryCommentReferencingMissingDiary() {
        val stageDir = createTempDirectory("v51_orphan_comment_stage").toFile()
        try {
            val payload = basePayload(
                diary = emptyList(),
                diaryComments = listOf(
                    DiaryComment(
                        childId = 1,
                        diarySyncId = "missing-diary-sync-id",
                        syncId = "c-orphan",
                        body = "孤儿评论",
                        createdAt = 1000L,
                        updatedAt = 1000L,
                    )
                ),
            )
            val out = ByteArrayOutputStream()
            BackupCodec.writeZip(payload, { null }, out)
            val staged = BackupCodec.extractZipToStaging(ByteArrayInputStream(out.toByteArray()), stageDir)
            BackupCodec.validatePayloadIntegrity(staged.payload)
        } finally {
            stageDir.deleteRecursively()
        }
    }

    @Test
    fun v50PeerEditNeverWipesV51AttributionOnDiaryMedicalOrCheckupQuestion() {
        val v51Diary = DiaryEntry(
            id = 1,
            childId = 1,
            time = 1700000000000L,
            title = "第一次抬头",
            content = "原内容",
            syncId = "diary-1",
            updatedAt = 2000L,
            authorMemberSyncId = "role_MOM",
            authorLabelSnapshot = "妈妈",
            authorUpdatedAt = 2000L,
        )
        // 模拟未升级的 v5.0 手机修改了日记内容，其 updatedAt 更新，但 authorUpdatedAt 为 0
        val v50DiaryEdit = v51Diary.copy(
            content = "v5.0 补充了一句话",
            updatedAt = 3000L,
            authorMemberSyncId = null,
            authorLabelSnapshot = "",
            authorUpdatedAt = 0L,
        )

        val v51Med = MedicalRecord(
            id = 1,
            childId = 1,
            day = 20450,
            kind = MedicalRecord.ILLNESS,
            note = "38.6℃ 喂布洛芬",
            illnessDetails = IllnessDetails(
                eventTime = 1700000000000L,
                tempC = 38.6,
                medName = "布洛芬",
                medDose = "2.5mL",
                recordedBySyncId = "role_DAD",
                recordedBySnapshot = "爸爸",
            ),
            syncId = "med-1",
            updatedAt = 2000L,
            recordedBySyncId = "role_DAD",
            recordedBySnapshot = "爸爸",
            recordedByUpdatedAt = 2000L,
        )
        val v50MedEdit = v51Med.copy(
            note = "v5.0 补充：半小时后退烧",
            updatedAt = 3500L,
            recordedBySyncId = null,
            recordedBySnapshot = "",
            recordedByUpdatedAt = 0L,
        )

        val v51Question = CheckupQuestionEntity(
            id = 1,
            childId = 1,
            syncId = "q-1",
            text = "夜醒频繁需要补维D吗？",
            checked = false,
            updatedAt = 2000L,
            askedBySyncId = "role_PATERNAL_GRANDMA",
            askedBySnapshot = "奶奶",
            askedByUpdatedAt = 2000L,
        )
        val v50QuestionChecked = v51Question.copy(
            checked = true,
            updatedAt = 3200L,
            askedBySyncId = null,
            askedBySnapshot = "",
            askedByUpdatedAt = 0L,
        )

        val merged = FamilySyncMerger.merge(
            local = basePayload(diary = listOf(v51Diary), medical = listOf(v51Med), checkupQuestions = listOf(v51Question)),
            remote = basePayload(
                diary = listOf(v50DiaryEdit),
                medical = listOf(v50MedEdit),
                checkupQuestions = listOf(v50QuestionChecked),
                hasFamilyMembersSection = false,
                hasDiaryCommentsSection = false,
            ),
        ).merged

        val outDiary = merged.diary.single()
        assertEquals("v5.0 补充了一句话", outDiary.content)
        assertEquals("role_MOM", outDiary.authorMemberSyncId)
        assertEquals("妈妈", outDiary.authorLabelSnapshot)
        assertEquals(2000L, outDiary.authorUpdatedAt)

        val outMed = merged.medical.single()
        assertEquals("v5.0 补充：半小时后退烧", outMed.note)
        assertEquals("role_DAD", outMed.recordedBySyncId)
        assertEquals("爸爸", outMed.recordedBySnapshot)

        val outQ = merged.checkupQuestions.single()
        assertTrue(outQ.checked)
        assertEquals("role_PATERNAL_GRANDMA", outQ.askedBySyncId)
        assertEquals("奶奶", outQ.askedBySnapshot)
    }

    @Test
    fun diaryCommentsMergeEditDeleteAndCascadeOnParentDiaryTombstone() {
        val diaryLive = DiaryEntry(id = 1, childId = 1, time = 1700000000000L, title = "出门晒太阳", syncId = "d-live", updatedAt = 2000L)
        val diaryDeleted = DiaryEntry(id = 2, childId = 1, time = 1700000000000L, title = "待删日记", syncId = "d-del", updatedAt = 2000L)

        val c1 = DiaryComment(
            childId = 1,
            diarySyncId = "d-live",
            syncId = "c-1",
            authorMemberSyncId = "role_PATERNAL_GRANDMA",
            authorLabelSnapshot = "奶奶",
            body = "宝宝笑得真甜",
            createdAt = 2100L,
            updatedAt = 2100L,
        )
        val c1Edited = c1.copy(body = "宝宝笑得真甜，像妈妈", updatedAt = 2500L)
        val c2Deleted = DiaryComment(
            childId = 1,
            diarySyncId = "d-live",
            syncId = "c-2",
            authorMemberSyncId = "role_DAD",
            authorLabelSnapshot = "爸爸",
            body = "要删除的评论",
            createdAt = 2200L,
            updatedAt = 2200L,
        )
        val c3OrphanOnDeletedDiary = DiaryComment(
            childId = 1,
            diarySyncId = "d-del",
            syncId = "c-3",
            authorMemberSyncId = "role_MOM",
            authorLabelSnapshot = "妈妈",
            body = "挂在已删日记上的评论",
            createdAt = 2300L,
            updatedAt = 2300L,
        )

        val merged = FamilySyncMerger.merge(
            local = basePayload(
                diary = listOf(diaryLive, diaryDeleted),
                diaryComments = listOf(c1, c2Deleted, c3OrphanOnDeletedDiary),
            ),
            remote = basePayload(
                diary = listOf(diaryLive),
                diaryComments = listOf(c1Edited),
                tombstones = listOf(
                    SyncTombstone(SyncTombstone.DIARY_COMMENT, "c-2", 2600L),
                    SyncTombstone(SyncTombstone.DIARY, "d-del", 2700L),
                ),
            ),
        ).merged

        assertEquals(1, merged.diary.size)
        assertEquals(1, merged.diaryComments.size)
        assertEquals("c-1", merged.diaryComments.single().syncId)
        assertEquals("宝宝笑得真甜，像妈妈", merged.diaryComments.single().body)
    }

    @Test
    fun backupZipV7RoundTripPreservesMembersAvatarsCommentsAndS3GcPolicyProtectsAvatars() {
        val srcDir = createTempDirectory("v51_zip_src").toFile()
        val stageDir = createTempDirectory("v51_zip_stage").toFile()
        try {
            val avatarDir = File(srcDir, "avatars").apply { mkdirs() }
            val fakeAvatar = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 5, 4, 3, 2, 0xFF.toByte(), 0xD9.toByte())
            File(avatarDir, "mom.jpg").writeBytes(fakeAvatar)

            val mom = FamilyMember(
                syncId = "role_MOM",
                roleCode = FamilyRole.MOM.code,
                displayName = "糖果妈",
                avatarPath = "avatars/mom.jpg",
                updatedAt = 2000L,
            )
            val diary = DiaryEntry(
                id = 1,
                childId = 1,
                time = 1700000000000L,
                title = "第一次翻身",
                syncId = "d-1",
                updatedAt = 2000L,
                authorMemberSyncId = "role_MOM",
                authorLabelSnapshot = "糖果妈",
                authorUpdatedAt = 2000L,
            )
            val comment = DiaryComment(
                childId = 1,
                diarySyncId = "d-1",
                syncId = "c-1",
                authorMemberSyncId = "role_MOM",
                authorLabelSnapshot = "糖果妈",
                body = "太棒啦",
                createdAt = 2100L,
                updatedAt = 2100L,
            )
            val payload = basePayload(
                diary = listOf(diary),
                familyMembers = listOf(mom),
                diaryComments = listOf(comment),
            )

            val out = ByteArrayOutputStream()
            val report = BackupCodec.writeZip(payload, { File(srcDir, it) }, out)
            assertEquals(1, report.writtenPhotos)
            assertTrue(report.missingPhotos.isEmpty())

            val staged = BackupCodec.extractZipToStaging(ByteArrayInputStream(out.toByteArray()), stageDir)
            assertEquals(BackupPayload.CURRENT_VERSION, staged.payload.version)
            assertEquals(1, staged.payload.familyMembers.size)
            assertEquals(1, staged.payload.diaryComments.size)
            assertEquals(1, staged.verifiedPhotoCount)
            assertTrue(staged.corruptedPhotos.isEmpty())
            val stagedAvatar = File(staged.stagedPhotosDir.parentFile, "avatars/mom.jpg")
            assertArrayEquals(fakeAvatar, stagedAvatar.readBytes())

            // S3 GC 策略必须保留被引用的 avatars/mom.jpg，并仅清理未引用的旧头像
            val oldTime = Instant.ofEpochMilli(1_000_000L)
            val nowTime = Instant.ofEpochMilli(1_000_000L + 10L * 24 * 3600_000L)
            val gcResult = S3PhotoGcPolicy.selectDeletableOrphans(
                photoEntries = listOf(
                    S3ObjectEntry("avatars/mom.jpg", etag = "e1", lastModified = oldTime),
                    S3ObjectEntry("avatars/old_unused.jpg", etag = "e2", lastModified = oldTime),
                    S3ObjectEntry("photos/unused.jpg", etag = "e3", lastModified = oldTime),
                ),
                serverNow = nowTime,
                protectedPhotoPaths = setOf("avatars/mom.jpg"),
                photosInventoryComplete = true,
                statesInventoryComplete = true,
            ).deletableKeys
            assertFalse("avatars/mom.jpg" in gcResult)
            assertTrue("avatars/old_unused.jpg" in gcResult)
            assertTrue("photos/unused.jpg" in gcResult)
        } finally {
            srcDir.deleteRecursively()
            stageDir.deleteRecursively()
        }
    }

    @Test
    fun diarySearchMatchesAuthorRenamedMemberAndComments() {
        val mom = FamilyMember(syncId = "role_MOM", roleCode = FamilyRole.MOM.code, displayName = "糖果妈", updatedAt = 1000L)
        val grandma = FamilyMember(syncId = "role_PATERNAL_GRANDMA", roleCode = FamilyRole.PATERNAL_GRANDMA.code, displayName = "奶奶", updatedAt = 1000L)
        val membersBySyncId = listOf(mom, grandma).associateBy { it.syncId }

        val entry = DiaryEntry(
            id = 1,
            childId = 1,
            time = 1700000000000L,
            title = "公园散步",
            content = "今天天气很好",
            syncId = "d-1",
            authorMemberSyncId = "role_MOM",
            authorLabelSnapshot = "妈妈",
            authorUpdatedAt = 1000L,
        )
        val comment = DiaryComment(
            childId = 1,
            diarySyncId = "d-1",
            syncId = "c-1",
            authorMemberSyncId = "role_PATERNAL_GRANDMA",
            authorLabelSnapshot = "奶奶",
            body = "多穿点别着凉",
            createdAt = 1100L,
            updatedAt = 1100L,
        )
        val entries = listOf(entry to emptyList<Photo>())
        val commentsMap = mapOf("d-1" to listOf(comment))
        val zone = ZoneId.of("UTC")

        // 匹配改名后的发布人
        assertEquals(1, DiarySearchHelper.filter(entries, "糖果妈", zone, commentsMap, membersBySyncId).size)
        // 匹配评论人
        assertEquals(1, DiarySearchHelper.filter(entries, "奶奶", zone, commentsMap, membersBySyncId).size)
        // 匹配评论正文
        assertEquals(1, DiarySearchHelper.filter(entries, "别着凉", zone, commentsMap, membersBySyncId).size)
        // 不匹配无关词
        assertEquals(0, DiarySearchHelper.filter(entries, "滑雪", zone, commentsMap, membersBySyncId).size)
    }

    @Test
    fun readableArchiveExportsAuthorRecorderAndCommentsCsv() {
        val payload = basePayload(
            diary = listOf(
                DiaryEntry(
                    id = 1,
                    childId = 1,
                    time = 1700000000000L,
                    title = "第一颗牙",
                    content = "下门牙冒白尖啦",
                    syncId = "d-1",
                    authorMemberSyncId = "role_MOM",
                    authorLabelSnapshot = "妈妈",
                    authorUpdatedAt = 1000L,
                )
            ),
            medical = listOf(
                MedicalRecord(
                    id = 1,
                    childId = 1,
                    day = 20450,
                    kind = MedicalRecord.ILLNESS,
                    note = "体温正常",
                    syncId = "m-1",
                    recordedBySyncId = "role_DAD",
                    recordedBySnapshot = "爸爸",
                    recordedByUpdatedAt = 1000L,
                )
            ),
            familyMembers = listOf(
                FamilyMember(syncId = "role_MOM", roleCode = FamilyRole.MOM.code, displayName = "妈妈", updatedAt = 1000L),
                FamilyMember(syncId = "role_DAD", roleCode = FamilyRole.DAD.code, displayName = "爸爸", updatedAt = 1000L),
            ),
            diaryComments = listOf(
                DiaryComment(
                    childId = 1,
                    diarySyncId = "d-1",
                    syncId = "c-1",
                    authorMemberSyncId = "role_DAD",
                    authorLabelSnapshot = "爸爸",
                    body = "真可爱",
                    createdAt = 1700000100000L,
                    updatedAt = 1700000100000L,
                )
            ),
        )

        val out = ByteArrayOutputStream()
        ReadableArchiveExporter.exportToStream(
            payload = payload,
            vaccineCatalog = null,
            photoReader = { null },
            output = out,
        )

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (e.name.endsWith(".csv")) {
                    entries[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                }
                zis.closeEntry()
            }
        }

        val diaryCsv = entries["csv/diary_entries.csv"].orEmpty()
        assertTrue(diaryCsv.contains("发布人"))
        assertTrue(diaryCsv.contains("妈妈"))

        val medCsv = entries["csv/medical_records.csv"].orEmpty()
        assertTrue(medCsv.contains("记录人"))
        assertTrue(medCsv.contains("爸爸"))

        val commentsCsv = entries["csv/diary_comments.csv"].orEmpty()
        assertTrue(commentsCsv.contains("评论人"))
        assertTrue(commentsCsv.contains("真可爱"))
    }

    @Test
    fun memberArchivedMergeIsOrderIndependentAndSignatureTracksAvatarUpdatedAt() {
        val mA = FamilyMember(
            syncId = "role_MOM",
            roleCode = FamilyRole.MOM.code,
            displayName = "妈妈",
            avatarPath = "avatars/a.jpg",
            avatarUpdatedAt = 100L,
            archived = false,
            updatedAt = 500L,
        )
        val mB = FamilyMember(
            syncId = "role_MOM",
            roleCode = FamilyRole.MOM.code,
            displayName = "妈妈",
            avatarPath = "avatars/z.jpg",
            avatarUpdatedAt = 200L,
            archived = true,
            updatedAt = 500L,
        )
        val mC = FamilyMember(
            syncId = "role_MOM",
            roleCode = FamilyRole.MOM.code,
            displayName = "妈妈",
            avatarPath = "avatars/m.jpg",
            avatarUpdatedAt = 150L,
            archived = false,
            updatedAt = 500L,
        )
        val pA = basePayload(familyMembers = listOf(mA))
        val pB = basePayload(familyMembers = listOf(mB))
        val pC = basePayload(familyMembers = listOf(mC))

        val r1 = FamilySyncMerger.merge(FamilySyncMerger.merge(pA, pB).merged, pC).merged.familyMembers.single()
        val r2 = FamilySyncMerger.merge(FamilySyncMerger.merge(pB, pC).merged, pA).merged.familyMembers.single()
        val r3 = FamilySyncMerger.merge(FamilySyncMerger.merge(pC, pA).merged, pB).merged.familyMembers.single()
        assertEquals(r1.archived, r2.archived)
        assertEquals(r2.archived, r3.archived)
        assertEquals("avatars/z.jpg", r1.avatarPath)

        // avatarUpdatedAt 变化必须改变 semanticSignature
        val sig1 = FamilySyncMerger.semanticSignature(basePayload(familyMembers = listOf(mA.copy(avatarUpdatedAt = 100L))))
        val sig2 = FamilySyncMerger.semanticSignature(basePayload(familyMembers = listOf(mA.copy(avatarUpdatedAt = 200L))))
        assertFalse(sig1 == sig2)
    }

    @Test
    fun diaryCommentNewerThanTombstoneSurvivesMergeAndIllnessSeparatesTempVsMedRecorder() {
        val d = DiaryEntry(id = 1, childId = 1, time = 1700000000000L, title = "日记", syncId = "d-1", updatedAt = 2000L)
        val cNewer = DiaryComment(
            childId = 1,
            diarySyncId = "d-1",
            syncId = "c-1",
            body = "更新后的评论",
            createdAt = 1000L,
            updatedAt = 3000L,
        )
        val merged = FamilySyncMerger.merge(
            local = basePayload(diary = listOf(d), diaryComments = listOf(cNewer)),
            remote = basePayload(
                diary = listOf(d),
                tombstones = listOf(SyncTombstone(SyncTombstone.DIARY_COMMENT, "c-1", 2000L)),
            ),
        ).merged
        assertEquals(1, merged.diaryComments.size)
        assertEquals("更新后的评论", merged.diaryComments.single().body)

        // 体温与用药由不同成员记录时，首页交接摘要必须分别署名
        val now = 1_700_000_000_000L
        val recTempByMomMedByDad = MedicalRecord(
            id = 1,
            childId = 1,
            day = 20450,
            kind = MedicalRecord.ILLNESS,
            recordedBySyncId = "role_MOM",
            recordedBySnapshot = "妈妈",
            recordedByUpdatedAt = now - 60_000L,
            illnessDetails = IllnessDetails(
                eventTime = now - 60_000L,
                tempC = 38.7,
                medName = "布洛芬",
                medDose = "2.5mL",
                recordedBySyncId = "role_MOM",
                recordedBySnapshot = "妈妈",
                medRecordedBySyncId = "role_DAD",
                medRecordedBySnapshot = "爸爸",
                hasMedAttribution = true,
            ),
        )
        val summary = IllnessHelper.activeHandoverSummary(listOf(recTempByMomMedByDad), now)!!
        assertEquals("妈妈", summary.latestTempRecordedBy)
        assertEquals("爸爸", summary.latestMedRecordedBy)

        // 无身份成员补记用药时，绝不误署原体温记录人
        val recMedUnattributed = recTempByMomMedByDad.copy(
            illnessDetails = recTempByMomMedByDad.illnessDetails!!.copy(
                medRecordedBySyncId = null,
                medRecordedBySnapshot = "",
                hasMedAttribution = true,
            ),
        )
        val summary2 = IllnessHelper.activeHandoverSummary(listOf(recMedUnattributed), now)!!
        assertEquals("妈妈", summary2.latestTempRecordedBy)
        assertEquals("", summary2.latestMedRecordedBy)

        // 回归验证：v5.0 仅补充症状推进 revisedAt，绝不擦除 v5.1 已记录的用药署名
        val v50SymptomEdit = recTempByMomMedByDad.copy(
            updatedAt = now,
            illnessDetails = recTempByMomMedByDad.illnessDetails!!.copy(
                symptoms = listOf("咳嗽"),
                revisedAt = now + 5_000L,
                recordedBySyncId = null,
                recordedBySnapshot = "",
                medRecordedBySyncId = null,
                medRecordedBySnapshot = "",
                hasMedAttribution = false,
            ),
        )
        val mergedMed = FamilySyncMerger.merge(
            local = basePayload(medical = listOf(recTempByMomMedByDad)),
            remote = basePayload(medical = listOf(v50SymptomEdit)),
        ).merged.medical.single()
        assertEquals(listOf("咳嗽"), mergedMed.illnessDetails?.symptoms)
        assertTrue(mergedMed.illnessDetails?.hasMedAttribution == true)
        assertEquals("爸爸", mergedMed.illnessDetails?.medRecordedBySnapshot)
    }

    @Test
    fun migration7To8MatchesExportedRoomSchema8() {
        val executedSql = mutableListOf<String>()
        val dbProxy = java.lang.reflect.Proxy.newProxyInstance(
            androidx.sqlite.db.SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java),
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0].toString())
            }
            null
        } as androidx.sqlite.db.SupportSQLiteDatabase

        MIGRATION_7_8.migrate(dbProxy)

        // 验证 3 张旧表新增的 9 个归因列、2 张新表与 3 个索引全部执行
        assertTrue(executedSql.any { it.contains("ALTER TABLE `diary` ADD COLUMN `authorMemberSyncId` TEXT") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `diary` ADD COLUMN `authorLabelSnapshot` TEXT NOT NULL DEFAULT ''") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `diary` ADD COLUMN `authorUpdatedAt` INTEGER NOT NULL DEFAULT 0") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `medical` ADD COLUMN `recordedBySyncId` TEXT") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `medical` ADD COLUMN `recordedBySnapshot` TEXT NOT NULL DEFAULT ''") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `medical` ADD COLUMN `recordedByUpdatedAt` INTEGER NOT NULL DEFAULT 0") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `checkup_question` ADD COLUMN `askedBySyncId` TEXT") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `checkup_question` ADD COLUMN `askedBySnapshot` TEXT NOT NULL DEFAULT ''") })
        assertTrue(executedSql.any { it.contains("ALTER TABLE `checkup_question` ADD COLUMN `askedByUpdatedAt` INTEGER NOT NULL DEFAULT 0") })
        assertTrue(executedSql.any { it.contains("CREATE TABLE IF NOT EXISTS `family_member`") && it.contains("`avatarUpdatedAt` INTEGER NOT NULL") && it.contains("`avatarClearedAt` INTEGER NOT NULL") })
        assertTrue(executedSql.any { it.contains("CREATE TABLE IF NOT EXISTS `diary_comment`") && it.contains("FOREIGN KEY(`childId`) REFERENCES `child`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE") })
        assertTrue(executedSql.any { it.contains("index_diary_comment_childId_diarySyncId_createdAt_id") })
        assertTrue(executedSql.any { it.contains("CREATE UNIQUE INDEX IF NOT EXISTS `index_diary_comment_syncId`") })

        // 核对导出的 Room 8.json schema 包含全部新表与新列
        val schema8File = listOf(
            File("schemas/com.family.babygrowth.data.db.AppDatabase/8.json"),
            File("app/schemas/com.family.babygrowth.data.db.AppDatabase/8.json"),
        ).first { it.exists() }
        val schema8Text = schema8File.readText(Charsets.UTF_8)
        assertTrue(schema8Text.contains("\"tableName\": \"family_member\""))
        assertTrue(schema8Text.contains("\"columnName\": \"avatarUpdatedAt\""))
        assertTrue(schema8Text.contains("\"tableName\": \"diary_comment\""))
        assertTrue(schema8Text.contains("\"columnName\": \"authorMemberSyncId\""))
        assertTrue(schema8Text.contains("\"columnName\": \"recordedBySyncId\""))
        assertTrue(schema8Text.contains("\"columnName\": \"askedBySyncId\""))
    }

    @Test
    fun familyRoleBadgeTextIsGraphemeSafeForCjkLatinAndEmoji() {
        assertEquals("外婆", FamilyRole.resolveBadgeText(FamilyRole.MATERNAL_GRANDMA.code, "外婆"))
        assertEquals("糖", FamilyRole.resolveBadgeText(FamilyRole.MOM.code, "糖果妈妈"))
        assertEquals("L", FamilyRole.resolveBadgeText(FamilyRole.MOM.code, "Lily"))
        assertEquals("Li", FamilyRole.resolveBadgeText(FamilyRole.MOM.code, "Li"))
        // Multi-codepoint ZWJ, variation-selector, flag, and skin-tone emoji must not split
        assertEquals("🐻‍❄️", FamilyRole.takeGraphemes("🐻‍❄️熊妈", 1))
        assertEquals("🐻‍❄️", FamilyRole.resolveBadgeText(FamilyRole.MOM.code, "🐻‍❄️熊妈"))
        assertEquals("❤️妈", FamilyRole.resolveBadgeText(FamilyRole.MOM.code, "❤️妈"))
        assertEquals("🇨🇳", FamilyRole.takeGraphemes("🇨🇳妈妈", 1))
        assertEquals("👍🏽", FamilyRole.takeGraphemes("👍🏽妈妈", 1))
        assertEquals("🏴󠁧󠁢󠁥󠁮󠁧󠁿", FamilyRole.takeGraphemes("🏴󠁧󠁢󠁥󠁮󠁧󠁿妈妈", 1))
        assertEquals(3, FamilyRole.countGraphemes("🐻‍❄️熊妈"))
        assertEquals(3, FamilyRole.countGraphemes("🇨🇳妈妈"))
        assertEquals(3, FamilyRole.countGraphemes("👍🏽妈妈"))
        assertEquals(3, FamilyRole.countGraphemes("🏴󠁧󠁢󠁥󠁮󠁧󠁿妈妈"))
        // Stray ZWJ between non-emoji characters must not merge following letter into first grapheme
        assertEquals("A\u200D", FamilyRole.takeGraphemes("A\u200DB妈", 1))
        assertEquals(3, FamilyRole.countGraphemes("A\u200DB妈"))
        assertEquals(1, FamilyRole.countGraphemes("❤️"))
    }

    @Test
    fun formatEditorDateHeaderHandlesBirthDayAndSubsequentDays() {
        val birthDate = LocalDate.of(2025, 11, 20) // 2025-11-20 is Thursday (周四)
        val birthDayEpoch = birthDate.toEpochDay()

        val (birthWeekday, birthAge) = DiaryGalleryHelper.formatEditorDateHeader(birthDate, birthDayEpoch)
        assertEquals("周四", birthWeekday)
        assertEquals("出生当天", birthAge)

        val day10 = birthDate.plusDays(10) // 2025-11-30 is Sunday (周日)
        val (day10Weekday, day10Age) = DiaryGalleryHelper.formatEditorDateHeader(day10, birthDayEpoch)
        assertEquals("周日", day10Weekday)
        assertTrue(day10Age.isNotBlank())
        assertFalse(day10Age == "出生当天")

        // Before birth day should show prenatal label "即将到来"
        val beforeBirth = birthDate.minusDays(2)
        val (_, beforeAge) = DiaryGalleryHelper.formatEditorDateHeader(beforeBirth, birthDayEpoch)
        assertEquals("即将到来", beforeAge)
    }
}
