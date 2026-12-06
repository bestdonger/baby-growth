package com.family.babygrowth

import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.DiaryVideo
import com.family.babygrowth.data.db.FamilyMember
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.data.db.VaccinationRecord
import com.family.babygrowth.ui.health.HealthSubTab
import com.family.babygrowth.work.FamilySyncUpdateDetector
import com.family.babygrowth.work.FamilyUpdateNotifications
import com.family.babygrowth.work.VaccineNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyUpdateNotificationsTest {

    private val dad = FamilyMember(syncId = "role_dad", roleCode = "DAD", displayName = "爸爸")
    private val mom = FamilyMember(syncId = "role_mom", roleCode = "MOM", displayName = "妈妈")
    private val baby = Child(id = 1L, name = "小宝", gender = "M", birthDay = 20_000L, syncId = "child_1")

    private fun basePayload(
        children: List<Child> = listOf(baby),
        diary: List<DiaryEntry> = emptyList(),
        photos: List<Photo> = emptyList(),
        videos: List<DiaryVideo> = emptyList(),
        comments: List<DiaryComment> = emptyList(),
        careLogs: List<CareLog> = emptyList(),
        growth: List<GrowthRecord> = emptyList(),
        medical: List<MedicalRecord> = emptyList(),
        vaccinations: List<VaccinationRecord> = emptyList(),
        teeth: List<ToothRecord> = emptyList(),
        members: List<FamilyMember> = listOf(dad, mom),
    ) = BackupPayload(
        version = 10,
        exportedAt = 1_700_000_000_000L,
        children = children,
        growth = growth,
        vaccinations = vaccinations,
        vaccineOptions = emptyList(),
        diary = diary,
        careLogs = careLogs,
        medical = medical,
        photos = photos,
        diaryVideos = videos,
        familyMembers = members,
        diaryComments = comments,
        teeth = teeth,
    )

    @Test
    fun newPartnerDiaryWithPhotosAndMilestone_producesRichNotificationAndDiaryBadge() {
        val before = basePayload()
        val momDiary = DiaryEntry(
            id = 10L,
            childId = 1L,
            time = 1_700_000_100_000L,
            title = "第一次独立翻身",
            content = "今天早上自己翻过去啦",
            milestone = "会翻身",
            syncId = "diary_mom_1",
            authorMemberSyncId = mom.syncId,
            authorLabelSnapshot = "妈妈",
        )
        val after = basePayload(
            diary = listOf(momDiary),
            photos = listOf(
                Photo(id = 1L, ownerType = Photo.DIARY, ownerId = 10L, path = "photos/a.jpg"),
                Photo(id = 2L, ownerType = Photo.DIARY, ownerId = 10L, path = "photos/b.jpg"),
            ),
            videos = listOf(
                DiaryVideo(id = 1L, childId = 1L, diarySyncId = "diary_mom_1", syncId = "vid_1", videoPath = "videos/v1.mp4"),
            ),
        )

        val batch = FamilySyncUpdateDetector.detect(
            before = before,
            after = after,
            currentMemberSyncId = dad.syncId,
            includeCareAndHealth = false,
        )
        assertEquals(setOf(AppPrefs.TAB_BADGE_DIARY), batch.unreadTabs)
        assertEquals(1, batch.newDiaries.size)
        assertTrue(batch.addedMedia.isEmpty()) // 新日记自带媒体不重复算入 addedMedia

        val notice = FamilySyncUpdateDetector.format(batch)
        assertNotNull(notice)
        assertEquals("妈妈记录了新里程碑", notice!!.title)
        assertTrue(notice.body.contains("第一次独立翻身"))
        assertTrue(notice.body.contains("2 张照片"))
        assertTrue(notice.body.contains("1 段视频"))
        assertEquals(FamilyUpdateNotifications.NAV_TARGET_DIARY, notice.navTarget)
        assertEquals(1L, notice.childId)
    }

    @Test
    fun selfAuthoredDiaryAndComment_areStrictlyFilteredOut() {
        val before = basePayload()
        val after = basePayload(
            diary = listOf(
                DiaryEntry(
                    id = 10L,
                    childId = 1L,
                    time = 1_700_000_100_000L,
                    title = "爸爸自己的记录",
                    syncId = "diary_dad_1",
                    authorMemberSyncId = dad.syncId,
                    authorLabelSnapshot = "爸爸",
                ),
            ),
            comments = listOf(
                DiaryComment(
                    id = 1L,
                    childId = 1L,
                    diarySyncId = "diary_dad_1",
                    syncId = "comment_dad_1",
                    authorMemberSyncId = dad.syncId,
                    authorLabelSnapshot = "爸爸",
                    body = "自己留个言",
                ),
            ),
        )

        val batch = FamilySyncUpdateDetector.detect(
            before = before,
            after = after,
            currentMemberSyncId = dad.syncId,
            includeCareAndHealth = true,
        )
        assertTrue(batch.isEmpty)
        assertTrue(batch.unreadTabs.isEmpty())
        assertNull(FamilySyncUpdateDetector.format(batch))
    }

    @Test
    fun partnerAddsPhotosToExistingSelfDiary_notifiesWithPartnerName() {
        val existingDiary = DiaryEntry(
            id = 5L,
            childId = 1L,
            time = 1_700_000_000_000L,
            title = "周末公园野餐",
            syncId = "diary_shared_1",
            authorMemberSyncId = dad.syncId,
            authorLabelSnapshot = "爸爸",
        )
        val before = basePayload(
            diary = listOf(existingDiary),
            photos = listOf(Photo(id = 1L, ownerType = Photo.DIARY, ownerId = 5L, path = "photos/old.jpg")),
        )
        // 模拟 Room 重建后本地自增 id 变更（5L -> 99L），依然必须以 syncId 精准匹配而非误报新日记
        val after = basePayload(
            diary = listOf(existingDiary.copy(id = 99L)),
            photos = listOf(
                Photo(id = 10L, ownerType = Photo.DIARY, ownerId = 99L, path = "photos/old.jpg"),
                Photo(id = 11L, ownerType = Photo.DIARY, ownerId = 99L, path = "photos/new1.jpg"),
                Photo(id = 12L, ownerType = Photo.DIARY, ownerId = 99L, path = "photos/new2.jpg"),
            ),
        )

        val batch = FamilySyncUpdateDetector.detect(
            before = before,
            after = after,
            currentMemberSyncId = dad.syncId,
            includeCareAndHealth = false,
        )
        assertTrue(batch.newDiaries.isEmpty())
        assertEquals(1, batch.addedMedia.size)
        assertEquals(2, batch.addedMedia.first().addedPhotos)

        val notice = FamilySyncUpdateDetector.format(batch)
        assertNotNull(notice)
        assertEquals("妈妈上传了新照片", notice!!.title)
        assertTrue(notice.body.contains("周末公园野餐"))
        assertTrue(notice.body.contains("2 张照片"))
    }

    @Test
    fun careAndHealth_respectToggleForPushButStillDriveSilentTabBadges() {
        val before = basePayload()
        val after = basePayload(
            careLogs = listOf(CareLog(id = 1L, childId = 1L, kind = CareKind.BREAST, start = 1_700_000_000L, syncId = "care_1")),
            growth = listOf(GrowthRecord(id = 1L, childId = 1L, day = 20_100L, weightKg = 7.2, syncId = "growth_1")),
            vaccinations = listOf(VaccinationRecord(id = 1L, childId = 1L, doseKey = "DTaP#2", syncId = "vac_1")),
            medical = listOf(
                MedicalRecord(
                    id = 1L,
                    childId = 1L,
                    day = 20_100L,
                    kind = MedicalRecord.CHECKUP,
                    title = "6月龄儿保",
                    syncId = "med_1",
                    recordedBySyncId = mom.syncId,
                ),
            ),
            teeth = listOf(ToothRecord(id = 1L, childId = 1L, toothKey = "71", eruptedDay = 20_100L, syncId = "tooth_1")),
        )

        // 默认关闭照护/健康系统通知：不弹系统通知，但底部「成长」「健康」静默红点仍亮起
        val silentBatch = FamilySyncUpdateDetector.detect(
            before = before,
            after = after,
            currentMemberSyncId = dad.syncId,
            includeCareAndHealth = false,
        )
        assertTrue(silentBatch.isEmpty)
        assertEquals(setOf(AppPrefs.TAB_BADGE_GROWTH, AppPrefs.TAB_BADGE_HEALTH), silentBatch.unreadTabs)
        assertNull(FamilySyncUpdateDetector.format(silentBatch))

        // 开启照护/健康系统通知：合并成一条清晰通知
        val loudBatch = FamilySyncUpdateDetector.detect(
            before = before,
            after = after,
            currentMemberSyncId = dad.syncId,
            includeCareAndHealth = true,
        )
        assertFalse(loudBatch.isEmpty)
        val notice = FamilySyncUpdateDetector.format(loudBatch)
        assertNotNull(notice)
        assertEquals("妈妈新增了宝宝记录", notice!!.title)
        assertTrue(notice.body.contains("照护记录"))
        assertTrue(notice.body.contains("生长记录"))
        assertTrue(notice.body.contains("健康记录"))
        assertEquals(FamilyUpdateNotifications.NAV_TARGET_CARE, notice.navTarget)
    }

    @Test
    fun alreadyNotifiedKeysAndMultiHeadMerge_preventDuplicateNotifications() {
        val before = basePayload()
        val after = basePayload(
            comments = listOf(
                DiaryComment(
                    id = 1L,
                    childId = 1L,
                    diarySyncId = "d1",
                    syncId = "c_1",
                    authorMemberSyncId = mom.syncId,
                    authorLabelSnapshot = "妈妈",
                    body = "笑得太甜了",
                ),
            ),
        )
        val first = FamilySyncUpdateDetector.detect(before, after, dad.syncId, includeCareAndHealth = false)
        val mergedDup = first.mergeWith(first)
        assertEquals(1, mergedDup.newComments.size)

        val second = FamilySyncUpdateDetector.detect(
            before = before,
            after = after,
            currentMemberSyncId = dad.syncId,
            includeCareAndHealth = false,
            alreadyNotifiedKeys = first.allEventKeys.toSet(),
        )
        assertTrue(second.isEmpty)
    }

    @Test
    fun multiHeadAddThenDelete_filtersOutTombstonedDiaryAndBadge() {
        val before = basePayload()
        val addedDiary = DiaryEntry(
            id = 20L,
            childId = 1L,
            time = 1_700_000_200_000L,
            title = "临时草稿",
            syncId = "diary_temp_1",
            authorMemberSyncId = mom.syncId,
            authorLabelSnapshot = "妈妈",
        )
        val afterHead1 = basePayload(diary = listOf(addedDiary))
        val afterHead2Deleted = basePayload(diary = emptyList())

        val batch1 = FamilySyncUpdateDetector.detect(before, afterHead1, dad.syncId, includeCareAndHealth = false)
        assertEquals(1, batch1.newDiaries.size)
        val reconciled = batch1.filterStillPresentIn(afterHead2Deleted)
        assertTrue(reconciled.isEmpty)
        assertTrue(reconciled.unreadTabs.isEmpty())
        assertNull(FamilySyncUpdateDetector.format(reconciled))
    }

    @Test
    fun vaccineAndToothNaturalKeyMatch_doesNotFalseReportUpdateAsNew() {
        val before = basePayload(
            vaccinations = listOf(VaccinationRecord(id = 1L, childId = 1L, doseKey = "DTaP#2", syncId = "vac_local_a")),
            teeth = listOf(ToothRecord(id = 1L, childId = 1L, toothKey = "71", eruptedDay = 20_100L, syncId = "tooth_local_a")),
        )
        val after = basePayload(
            vaccinations = listOf(VaccinationRecord(id = 1L, childId = 1L, doseKey = "DTaP#2", status = VaccinationRecord.DONE, syncId = "vac_remote_b")),
            teeth = listOf(ToothRecord(id = 1L, childId = 1L, toothKey = "71", eruptedDay = 20_101L, syncId = "tooth_remote_b")),
        )
        val batch = FamilySyncUpdateDetector.detect(before, after, dad.syncId, includeCareAndHealth = true)
        assertTrue(batch.isEmpty)
        assertTrue(batch.unreadTabs.isEmpty())
    }

    @Test
    fun crossChildCareAndGrowth_picksChildIdMatchingTargetDestination() {
        val babyA = Child(id = 1L, name = "大宝", gender = "M", birthDay = 19_000L, syncId = "child_a")
        val babyB = Child(id = 2L, name = "二宝", gender = "F", birthDay = 20_000L, syncId = "child_b")
        val before = basePayload(children = listOf(babyA, babyB))
        val after = basePayload(
            children = listOf(babyA, babyB),
            growth = listOf(GrowthRecord(id = 1L, childId = 1L, day = 20_100L, weightKg = 12.0, syncId = "g_a")),
            careLogs = listOf(CareLog(id = 1L, childId = 2L, kind = CareKind.SLEEP, start = 1_700_000_000L, syncId = "c_b")),
        )
        val batch = FamilySyncUpdateDetector.detect(before, after, dad.syncId, includeCareAndHealth = true)
        val notice = FamilySyncUpdateDetector.format(batch)!!
        assertEquals(FamilyUpdateNotifications.NAV_TARGET_CARE, notice.navTarget)
        assertEquals(2L, notice.childId)
    }

    @Test
    fun notificationDeepLinkParser_routesAllFamilyDestinations() {
        assertEquals(
            NotificationDeepLink(HealthSubTab.VACCINE, 7L, NotificationDestination.DIARY),
            NotificationDeepLinkParser.parse(FamilyUpdateNotifications.NAV_TARGET_DIARY, 7L),
        )
        assertEquals(
            NotificationDeepLink(HealthSubTab.VACCINE, 7L, NotificationDestination.CARE),
            NotificationDeepLinkParser.parse(FamilyUpdateNotifications.NAV_TARGET_CARE, 7L),
        )
        assertEquals(
            NotificationDeepLink(HealthSubTab.VACCINE, 7L, NotificationDestination.GROWTH),
            NotificationDeepLinkParser.parse(FamilyUpdateNotifications.NAV_TARGET_GROWTH, 7L),
        )
        assertEquals(
            NotificationDeepLink(HealthSubTab.MEDICAL, 7L, NotificationDestination.HEALTH_VACCINE),
            NotificationDeepLinkParser.parse(FamilyUpdateNotifications.NAV_TARGET_HEALTH_MEDICAL, 7L),
        )
        assertEquals(
            NotificationDeepLink(HealthSubTab.VACCINE, 7L, NotificationDestination.HEALTH_VACCINE),
            NotificationDeepLinkParser.parse(VaccineNotifications.NAV_TARGET_HEALTH_VACCINE, 7L),
        )
    }
}
