package com.family.babygrowth.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.family.babygrowth.MainActivity
import com.family.babygrowth.R
import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.FamilyRole
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.db.Photo

enum class FamilyNotifyChannelState {
    READY,
    PERMISSION_DENIED,
    APP_NOTIFICATIONS_DISABLED,
    CHANNEL_BLOCKED,
    CHANNEL_SILENT,
}

data class NewDiaryUpdate(
    val eventKey: String,
    val diarySyncId: String,
    val childSyncId: String,
    val childId: Long,
    val actorName: String,
    val title: String,
    val contentPreview: String,
    val isMilestone: Boolean,
    val photoCount: Int,
    val videoCount: Int,
)

data class AddedDiaryMediaUpdate(
    val eventKeys: List<String>,
    val diarySyncId: String,
    val childSyncId: String,
    val childId: Long,
    val actorName: String,
    val diaryTitle: String,
    val addedPhotos: Int,
    val addedVideos: Int,
)

data class NewCommentUpdate(
    val eventKey: String,
    val commentSyncId: String,
    val diarySyncId: String,
    val childSyncId: String,
    val childId: Long,
    val actorName: String,
    val diaryTitle: String,
    val bodyPreview: String,
)

data class NewCareOrHealthUpdate(
    val eventKey: String,
    val category: Category,
    val detailLabel: String,
    val childSyncId: String,
    val childId: Long,
    val actorName: String,
) {
    enum class Category { CARE, GROWTH, MEDICAL, VACCINE, TOOTH }
}

data class FamilySyncUpdateBatch(
    val newDiaries: List<NewDiaryUpdate> = emptyList(),
    val addedMedia: List<AddedDiaryMediaUpdate> = emptyList(),
    val newComments: List<NewCommentUpdate> = emptyList(),
    val careAndHealth: List<NewCareOrHealthUpdate> = emptyList(),
    val unreadTabs: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = newDiaries.isEmpty() && addedMedia.isEmpty() && newComments.isEmpty() && careAndHealth.isEmpty()

    val hasAnySignal: Boolean
        get() = !isEmpty || unreadTabs.isNotEmpty()

    val allEventKeys: List<String>
        get() = buildList {
            newDiaries.forEach { add(it.eventKey) }
            addedMedia.forEach { addAll(it.eventKeys) }
            newComments.forEach { add(it.eventKey) }
            careAndHealth.forEach { add(it.eventKey) }
        }

    fun filterStillPresentIn(latestAfter: BackupPayload): FamilySyncUpdateBatch {
        if (!hasAnySignal) return this
        val diarySyncIds = latestAfter.diary.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
        val diarySyncById = latestAfter.diary.associate { it.id to it.syncId }
        val photoKeys = latestAfter.photos
            .asSequence()
            .filter { it.ownerType == Photo.DIARY && it.path.isNotBlank() }
            .mapNotNull { p ->
                val dSid = diarySyncById[p.ownerId]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                "dphoto:$dSid:${p.path}"
            }
            .toHashSet()
        val videoKeys = latestAfter.diaryVideos
            .asSequence()
            .filter { it.diarySyncId.isNotBlank() }
            .map { "dvideo:${it.diarySyncId}:${it.syncId.ifBlank { it.videoPath }}" }
            .toHashSet()
        val commentIds = latestAfter.diaryComments.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
        val careIds = latestAfter.careLogs.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
        val growthIds = latestAfter.growth.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
        val medicalIds = latestAfter.medical.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
        val childSyncById = latestAfter.children.associate { it.id to it.syncId.ifBlank { "id:${it.id}" } }
        val vacKeys = latestAfter.vaccinations.mapTo(HashSet()) { v ->
            "${childSyncById[v.childId].orEmpty()}|${v.doseKey}"
        }
        val toothKeys = latestAfter.teeth.mapTo(HashSet()) { t ->
            "${childSyncById[t.childId].orEmpty()}|${t.toothKey}"
        }
        val childIdBySync = latestAfter.children.associate { it.syncId.ifBlank { "id:${it.id}" } to it.id }

        val photoCountByDiarySyncId = latestAfter.photos
            .asSequence()
            .filter { it.ownerType == Photo.DIARY && it.path.isNotBlank() }
            .mapNotNull { p -> diarySyncById[p.ownerId]?.takeIf { it.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
        val videoCountByDiarySyncId = latestAfter.diaryVideos
            .asSequence()
            .filter { it.diarySyncId.isNotBlank() }
            .groupingBy { it.diarySyncId }
            .eachCount()

        val keptDiaries = newDiaries
            .filter { it.diarySyncId in diarySyncIds }
            .map {
                it.copy(
                    childId = childIdBySync[it.childSyncId] ?: it.childId,
                    photoCount = photoCountByDiarySyncId[it.diarySyncId] ?: 0,
                    videoCount = videoCountByDiarySyncId[it.diarySyncId] ?: 0,
                )
            }
        val keptMedia = addedMedia.mapNotNull { m ->
            if (m.diarySyncId !in diarySyncIds) return@mapNotNull null
            val liveKeys = m.eventKeys.filter { it in photoKeys || it in videoKeys }
            if (liveKeys.isEmpty()) return@mapNotNull null
            m.copy(
                eventKeys = liveKeys,
                childId = childIdBySync[m.childSyncId] ?: m.childId,
                addedPhotos = liveKeys.count { it.startsWith("dphoto:") },
                addedVideos = liveKeys.count { it.startsWith("dvideo:") },
            )
        }
        val keptComments = newComments
            .filter { it.commentSyncId in commentIds && it.diarySyncId in diarySyncIds }
            .map { it.copy(childId = childIdBySync[it.childSyncId] ?: it.childId) }
        val keptCare = careAndHealth.filter { item ->
            val raw = item.eventKey.substringAfter(':')
            when (item.category) {
                NewCareOrHealthUpdate.Category.CARE -> raw in careIds
                NewCareOrHealthUpdate.Category.GROWTH -> raw in growthIds
                NewCareOrHealthUpdate.Category.MEDICAL -> raw in medicalIds
                NewCareOrHealthUpdate.Category.VACCINE -> raw in vacKeys
                NewCareOrHealthUpdate.Category.TOOTH -> raw in toothKeys
            }
        }.map { it.copy(childId = childIdBySync[it.childSyncId] ?: it.childId) }

        val keptTabs = buildSet {
            if (keptDiaries.isNotEmpty() || keptMedia.isNotEmpty() || keptComments.isNotEmpty()) {
                add(AppPrefs.TAB_BADGE_DIARY)
            }
            if (AppPrefs.TAB_BADGE_GROWTH in unreadTabs && (growthIds.isNotEmpty() || toothKeys.isNotEmpty())) {
                add(AppPrefs.TAB_BADGE_GROWTH)
            }
            if (AppPrefs.TAB_BADGE_HEALTH in unreadTabs && (medicalIds.isNotEmpty() || vacKeys.isNotEmpty())) {
                add(AppPrefs.TAB_BADGE_HEALTH)
            }
        }

        return FamilySyncUpdateBatch(
            newDiaries = keptDiaries,
            addedMedia = keptMedia,
            newComments = keptComments,
            careAndHealth = keptCare,
            unreadTabs = keptTabs,
        )
    }

    fun withoutCareAndHealth(): FamilySyncUpdateBatch =
        if (careAndHealth.isEmpty()) this else copy(careAndHealth = emptyList())

    fun mergeWith(other: FamilySyncUpdateBatch): FamilySyncUpdateBatch {
        if (!other.hasAnySignal) return this
        if (!this.hasAnySignal) return other

        val seenDiaries = newDiaries.mapTo(HashSet()) { it.eventKey }
        val mergedDiaries = newDiaries + other.newDiaries.filter { it.eventKey !in seenDiaries }

        val seenMediaKeys = addedMedia.flatMapTo(HashSet()) { it.eventKeys }
        val mergedMedia = addedMedia.toMutableList()
        for (m in other.addedMedia) {
            val freshKeys = m.eventKeys.filter { it !in seenMediaKeys }
            if (freshKeys.isEmpty()) continue
            seenMediaKeys.addAll(freshKeys)
            val freshPhotos = freshKeys.count { it.startsWith("dphoto:") }
            val freshVideos = freshKeys.count { it.startsWith("dvideo:") }
            val existingIdx = mergedMedia.indexOfFirst { it.diarySyncId == m.diarySyncId }
            if (existingIdx >= 0) {
                val cur = mergedMedia[existingIdx]
                mergedMedia[existingIdx] = cur.copy(
                    eventKeys = cur.eventKeys + freshKeys,
                    addedPhotos = cur.addedPhotos + freshPhotos,
                    addedVideos = cur.addedVideos + freshVideos,
                )
            } else {
                mergedMedia.add(
                    m.copy(
                        eventKeys = freshKeys,
                        addedPhotos = freshPhotos,
                        addedVideos = freshVideos,
                    ),
                )
            }
        }

        val seenComments = newComments.mapTo(HashSet()) { it.eventKey }
        val mergedComments = newComments + other.newComments.filter { it.eventKey !in seenComments }

        val seenCare = careAndHealth.mapTo(HashSet()) { it.eventKey }
        val mergedCare = careAndHealth + other.careAndHealth.filter { it.eventKey !in seenCare }

        return FamilySyncUpdateBatch(
            newDiaries = mergedDiaries,
            addedMedia = mergedMedia,
            newComments = mergedComments,
            careAndHealth = mergedCare,
            unreadTabs = unreadTabs + other.unreadTabs,
        )
    }
}

data class FamilyUpdateNotice(
    val title: String,
    val body: String,
    val navTarget: String,
    val childId: Long,
    val eventKeys: List<String>,
)

/**
 * 纯 Kotlin 家人新内容增量检测与文案生成器（零 Android 依赖，100% JVM 可单测）：
 * - 全部以稳定的 syncId / 媒体相对路径做差集，不受 Room 本地自增 id 重建影响；
 * - 自动过滤本机当前身份（currentMemberSyncId）自己发布的内容与已通知事件键，杜绝自推与重复提醒。
 */
object FamilySyncUpdateDetector {

    fun detect(
        before: BackupPayload,
        after: BackupPayload,
        currentMemberSyncId: String?,
        includeCareAndHealth: Boolean,
        alreadyNotifiedKeys: Set<String> = emptySet(),
    ): FamilySyncUpdateBatch {
        val normalizedSelfId = currentMemberSyncId?.trim()?.ifBlank { null }
        fun isSelfAuthor(authorSyncId: String?): Boolean =
            normalizedSelfId != null && !authorSyncId.isNullOrBlank() && authorSyncId == normalizedSelfId

        val membersBySyncId = after.familyMembers.associateBy { it.syncId }
        val activeMembers = after.familyMembers.filter { !it.archived }
        val inferredPartnerName = if (normalizedSelfId != null) {
            val others = activeMembers.filter { it.syncId != normalizedSelfId }
            if (others.size == 1) others.first().displayName.trim().ifBlank { "家人" } else "家人"
        } else {
            "家人"
        }

        fun resolveActor(authorSyncId: String?, snapshot: String): String {
            val resolved = FamilyRole.resolveDisplayName(
                member = authorSyncId?.let(membersBySyncId::get),
                snapshotLabel = snapshot,
            ).trim()
            return resolved.ifBlank { inferredPartnerName }
        }

        val beforeChildSyncById = before.children.associate { it.id to it.syncId.ifBlank { "id:${it.id}" } }
        val afterChildSyncById = after.children.associate { it.id to it.syncId.ifBlank { "id:${it.id}" } }

        val beforeDiarySyncById = before.diary.associate { it.id to it.syncId.ifBlank { "id:${it.id}" } }
        val afterDiaryBySyncId = after.diary.filter { it.syncId.isNotBlank() }.associateBy { it.syncId }
        val afterDiarySyncById = after.diary.associate { it.id to it.syncId }

        val beforeDiarySyncIds = before.diary.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
        val beforeDiaryPhotoKeys = before.photos
            .asSequence()
            .filter { it.ownerType == Photo.DIARY && it.path.isNotBlank() }
            .mapNotNull { p ->
                val dSid = beforeDiarySyncById[p.ownerId]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                "$dSid|${p.path}"
            }
            .toHashSet()
        val beforeDiaryVideoKeys = before.diaryVideos
            .asSequence()
            .filter { it.diarySyncId.isNotBlank() }
            .map { "${it.diarySyncId}|${it.syncId.ifBlank { it.videoPath }}" }
            .toHashSet()
        val beforeCommentSyncIds = before.diaryComments.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }

        val afterPhotosByDiarySyncId = after.photos
            .asSequence()
            .filter { it.ownerType == Photo.DIARY && it.path.isNotBlank() }
            .mapNotNull { p ->
                val dSid = afterDiarySyncById[p.ownerId]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                dSid to p
            }
            .groupBy({ it.first }, { it.second })
        val afterVideosByDiarySyncId = after.diaryVideos
            .filter { it.diarySyncId.isNotBlank() }
            .groupBy { it.diarySyncId }

        // 1. 新日记 / 新里程碑
        val newDiaries = mutableListOf<NewDiaryUpdate>()
        for (entry in after.diary) {
            val sid = entry.syncId.ifBlank { continue }
            if (sid in beforeDiarySyncIds) continue
            if (isSelfAuthor(entry.authorMemberSyncId)) continue
            val key = "diary:$sid"
            if (key in alreadyNotifiedKeys) continue
            val photos = afterPhotosByDiarySyncId[sid].orEmpty()
            val videos = afterVideosByDiarySyncId[sid].orEmpty()
            newDiaries.add(
                NewDiaryUpdate(
                    eventKey = key,
                    diarySyncId = sid,
                    childSyncId = afterChildSyncById[entry.childId].orEmpty(),
                    childId = entry.childId,
                    actorName = resolveActor(entry.authorMemberSyncId, entry.authorLabelSnapshot),
                    title = entry.title.trim(),
                    contentPreview = clipPreview(entry.content, 38),
                    isMilestone = !entry.milestone.isNullOrBlank(),
                    photoCount = photos.size,
                    videoCount = videos.size,
                ),
            )
        }

        // 2. 已有日记补充的新照片或新视频（来自远端增量合入，不含刚新建的日记）
        val addedMedia = mutableListOf<AddedDiaryMediaUpdate>()
        val existingDiaryIdsWithMedia = (afterPhotosByDiarySyncId.keys + afterVideosByDiarySyncId.keys)
            .filter { it in beforeDiarySyncIds }
        for (dSid in existingDiaryIdsWithMedia) {
            val diary = afterDiaryBySyncId[dSid] ?: continue
            val freshPhotoKeys = afterPhotosByDiarySyncId[dSid].orEmpty()
                .filter { "$dSid|${it.path}" !in beforeDiaryPhotoKeys }
                .map { "dphoto:$dSid:${it.path}" }
                .filter { it !in alreadyNotifiedKeys }
                .distinct()
            val freshVideoKeys = afterVideosByDiarySyncId[dSid].orEmpty()
                .filter { "$dSid|${it.syncId.ifBlank { it.videoPath }}" !in beforeDiaryVideoKeys }
                .map { "dvideo:$dSid:${it.syncId.ifBlank { it.videoPath }}" }
                .filter { it !in alreadyNotifiedKeys }
                .distinct()
            if (freshPhotoKeys.isEmpty() && freshVideoKeys.isEmpty()) continue
            val actor = inferredPartnerName
            addedMedia.add(
                AddedDiaryMediaUpdate(
                    eventKeys = freshPhotoKeys + freshVideoKeys,
                    diarySyncId = dSid,
                    childSyncId = afterChildSyncById[diary.childId].orEmpty(),
                    childId = diary.childId,
                    actorName = actor,
                    diaryTitle = diary.title.trim(),
                    addedPhotos = freshPhotoKeys.size,
                    addedVideos = freshVideoKeys.size,
                ),
            )
        }

        // 3. 新评论 / 回复
        val newComments = mutableListOf<NewCommentUpdate>()
        for (comment in after.diaryComments) {
            val sid = comment.syncId.ifBlank { continue }
            if (sid in beforeCommentSyncIds) continue
            if (isSelfAuthor(comment.authorMemberSyncId)) continue
            val key = "comment:$sid"
            if (key in alreadyNotifiedKeys) continue
            val parentDiary = afterDiaryBySyncId[comment.diarySyncId]
            newComments.add(
                NewCommentUpdate(
                    eventKey = key,
                    commentSyncId = sid,
                    diarySyncId = comment.diarySyncId,
                    childSyncId = afterChildSyncById[comment.childId].orEmpty(),
                    childId = comment.childId,
                    actorName = resolveActor(comment.authorMemberSyncId, comment.authorLabelSnapshot),
                    diaryTitle = parentDiary?.title?.trim().orEmpty(),
                    bodyPreview = clipPreview(comment.body, 42),
                ),
            )
        }

        // 4. 照护/生长/健康增量检测（同时驱动底部「成长」「健康」Tab 静默小红点；仅当 includeCareAndHealth 开启时纳入系统通知）
        val unreadTabs = LinkedHashSet<String>()
        if (newDiaries.isNotEmpty() || addedMedia.isNotEmpty() || newComments.isNotEmpty()) {
            unreadTabs.add(AppPrefs.TAB_BADGE_DIARY)
        }
        val careAndHealth = mutableListOf<NewCareOrHealthUpdate>()

        val beforeGrowthIds = before.growth.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
        for (g in after.growth) {
            val sid = g.syncId.ifBlank { continue }
            if (sid in beforeGrowthIds) continue
            unreadTabs.add(AppPrefs.TAB_BADGE_GROWTH)
            val key = "growth:$sid"
            if (includeCareAndHealth && key !in alreadyNotifiedKeys) {
                careAndHealth.add(
                    NewCareOrHealthUpdate(
                        eventKey = key,
                        category = NewCareOrHealthUpdate.Category.GROWTH,
                        detailLabel = "身高体重",
                        childSyncId = afterChildSyncById[g.childId].orEmpty(),
                        childId = g.childId,
                        actorName = inferredPartnerName,
                    ),
                )
            }
        }

        val beforeMedicalIds = before.medical.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
        for (m in after.medical) {
            val sid = m.syncId.ifBlank { continue }
            if (sid in beforeMedicalIds) continue
            if (isSelfAuthor(m.recordedBySyncId)) continue
            unreadTabs.add(AppPrefs.TAB_BADGE_HEALTH)
            val key = "medical:$sid"
            if (includeCareAndHealth && key !in alreadyNotifiedKeys) {
                val label = when (m.kind) {
                    com.family.babygrowth.data.db.MedicalRecord.ILLNESS -> "生病记录"
                    com.family.babygrowth.data.db.MedicalRecord.VISIT -> "就医记录"
                    else -> "儿保体检"
                }
                careAndHealth.add(
                    NewCareOrHealthUpdate(
                        eventKey = key,
                        category = NewCareOrHealthUpdate.Category.MEDICAL,
                        detailLabel = m.title.trim().ifBlank { label },
                        childSyncId = afterChildSyncById[m.childId].orEmpty(),
                        childId = m.childId,
                        actorName = resolveActor(m.recordedBySyncId, m.recordedBySnapshot),
                    ),
                )
            }
        }

        val beforeVacKeys = before.vaccinations.mapTo(HashSet()) { v ->
            "${beforeChildSyncById[v.childId].orEmpty()}|${v.doseKey}"
        }
        for (v in after.vaccinations) {
            val stableKey = "${afterChildSyncById[v.childId].orEmpty()}|${v.doseKey}"
            if (stableKey in beforeVacKeys) continue
            unreadTabs.add(AppPrefs.TAB_BADGE_HEALTH)
            val key = "vac:$stableKey"
            if (includeCareAndHealth && key !in alreadyNotifiedKeys) {
                careAndHealth.add(
                    NewCareOrHealthUpdate(
                        eventKey = key,
                        category = NewCareOrHealthUpdate.Category.VACCINE,
                        detailLabel = "疫苗记录",
                        childSyncId = afterChildSyncById[v.childId].orEmpty(),
                        childId = v.childId,
                        actorName = inferredPartnerName,
                    ),
                )
            }
        }

        val beforeToothKeys = before.teeth.mapTo(HashSet()) { t ->
            "${beforeChildSyncById[t.childId].orEmpty()}|${t.toothKey}"
        }
        for (t in after.teeth) {
            val stableKey = "${afterChildSyncById[t.childId].orEmpty()}|${t.toothKey}"
            if (stableKey in beforeToothKeys) continue
            unreadTabs.add(AppPrefs.TAB_BADGE_GROWTH)
            val key = "tooth:$stableKey"
            if (includeCareAndHealth && key !in alreadyNotifiedKeys) {
                careAndHealth.add(
                    NewCareOrHealthUpdate(
                        eventKey = key,
                        category = NewCareOrHealthUpdate.Category.TOOTH,
                        detailLabel = "长牙记录",
                        childSyncId = afterChildSyncById[t.childId].orEmpty(),
                        childId = t.childId,
                        actorName = inferredPartnerName,
                    ),
                )
            }
        }

        if (includeCareAndHealth) {
            val beforeCareIds = before.careLogs.mapNotNullTo(HashSet()) { it.syncId.ifBlank { null } }
            for (log in after.careLogs) {
                val sid = log.syncId.ifBlank { continue }
                if (sid in beforeCareIds) continue
                val key = "care:$sid"
                if (key in alreadyNotifiedKeys) continue
                careAndHealth.add(
                    NewCareOrHealthUpdate(
                        eventKey = key,
                        category = NewCareOrHealthUpdate.Category.CARE,
                        detailLabel = CareKind.label(log.kind),
                        childSyncId = afterChildSyncById[log.childId].orEmpty(),
                        childId = log.childId,
                        actorName = inferredPartnerName,
                    ),
                )
            }
        }

        return FamilySyncUpdateBatch(
            newDiaries = newDiaries,
            addedMedia = addedMedia,
            newComments = newComments,
            careAndHealth = careAndHealth,
            unreadTabs = unreadTabs,
        )
    }

    fun format(batch: FamilySyncUpdateBatch): FamilyUpdateNotice? {
        if (batch.isEmpty) return null

        val actors = buildSet {
            batch.newDiaries.forEach { if (it.actorName.isNotBlank()) add(it.actorName) }
            batch.addedMedia.forEach { if (it.actorName.isNotBlank()) add(it.actorName) }
            batch.newComments.forEach { if (it.actorName.isNotBlank()) add(it.actorName) }
            batch.careAndHealth.forEach { if (it.actorName.isNotBlank()) add(it.actorName) }
        }
        val actor = if (actors.size == 1) actors.first() else "家人"

        val hasDiary = batch.newDiaries.isNotEmpty()
        val hasMedia = batch.addedMedia.isNotEmpty()
        val hasComment = batch.newComments.isNotEmpty()
        val hasCare = batch.careAndHealth.isNotEmpty()

        val (navTarget, childId) = when {
            hasDiary || hasMedia || hasComment -> FamilyUpdateNotifications.NAV_TARGET_DIARY to (
                batch.newDiaries.firstOrNull()?.childId
                    ?: batch.newComments.firstOrNull()?.childId
                    ?: batch.addedMedia.firstOrNull()?.childId
                    ?: -1L
                )
            batch.careAndHealth.any { it.category == NewCareOrHealthUpdate.Category.CARE } ->
                FamilyUpdateNotifications.NAV_TARGET_CARE to (
                    batch.careAndHealth.first { it.category == NewCareOrHealthUpdate.Category.CARE }.childId
                    )
            batch.careAndHealth.any {
                it.category == NewCareOrHealthUpdate.Category.GROWTH ||
                    it.category == NewCareOrHealthUpdate.Category.TOOTH
            } ->
                FamilyUpdateNotifications.NAV_TARGET_GROWTH to (
                    batch.careAndHealth.first {
                        it.category == NewCareOrHealthUpdate.Category.GROWTH ||
                            it.category == NewCareOrHealthUpdate.Category.TOOTH
                    }.childId
                    )
            batch.careAndHealth.any { it.category == NewCareOrHealthUpdate.Category.VACCINE } ->
                VaccineNotifications.NAV_TARGET_HEALTH_VACCINE to (
                    batch.careAndHealth.first { it.category == NewCareOrHealthUpdate.Category.VACCINE }.childId
                    )
            batch.careAndHealth.any { it.category == NewCareOrHealthUpdate.Category.MEDICAL } ->
                FamilyUpdateNotifications.NAV_TARGET_HEALTH_MEDICAL to (
                    batch.careAndHealth.first { it.category == NewCareOrHealthUpdate.Category.MEDICAL }.childId
                    )
            else -> VaccineNotifications.NAV_TARGET_HEALTH_VACCINE to (
                batch.careAndHealth.firstOrNull()?.childId ?: -1L
                )
        }

        val (title, body) = when {
            // 单篇新日记/里程碑
            batch.newDiaries.size == 1 && !hasMedia && !hasComment && !hasCare -> {
                val d = batch.newDiaries.first()
                val t = if (d.isMilestone) "${d.actorName}记录了新里程碑" else "${d.actorName}发布了新日记"
                val mediaDesc = formatMediaCount(d.photoCount, d.videoCount)
                val b = when {
                    d.title.isNotBlank() && mediaDesc.isNotEmpty() -> "「${d.title}」（含$mediaDesc）"
                    d.title.isNotBlank() -> "「${d.title}」"
                    d.contentPreview.isNotBlank() && mediaDesc.isNotEmpty() -> "${d.contentPreview}（含$mediaDesc）"
                    d.contentPreview.isNotBlank() -> d.contentPreview
                    mediaDesc.isNotEmpty() -> "上传了$mediaDesc，点此查看"
                    else -> "点击查看最新宝宝成长日记"
                }
                t to b
            }

            // 单条新评论
            batch.newComments.size == 1 && !hasDiary && !hasMedia && !hasCare -> {
                val c = batch.newComments.first()
                val t = "${c.actorName}发表了新评论"
                val b = when {
                    c.diaryTitle.isNotBlank() && c.bodyPreview.isNotBlank() -> "「${c.diaryTitle}」：${c.bodyPreview}"
                    c.bodyPreview.isNotBlank() -> c.bodyPreview
                    else -> "点击查看日记新留言"
                }
                t to b
            }

            // 仅给已有日记补充照片/视频
            hasMedia && !hasDiary && !hasComment && !hasCare -> {
                val totalPhotos = batch.addedMedia.sumOf { it.addedPhotos }
                val totalVideos = batch.addedMedia.sumOf { it.addedVideos }
                val t = when {
                    totalPhotos > 0 && totalVideos > 0 -> "${actor}上传了新照片和视频"
                    totalVideos > 0 -> "${actor}上传了新视频"
                    else -> "${actor}上传了新照片"
                }
                val mediaDesc = formatMediaCount(totalPhotos, totalVideos)
                val singleTitle = batch.addedMedia.singleOrNull()?.diaryTitle.orEmpty()
                val b = if (singleTitle.isNotBlank()) {
                    "为日记「$singleTitle」补充了$mediaDesc"
                } else {
                    "共补充了$mediaDesc，点击查看"
                }
                t to b
            }

            // 仅照护/健康记录
            hasCare && !hasDiary && !hasMedia && !hasComment -> {
                val t = "${actor}新增了宝宝记录"
                val b = summarizeCareAndHealth(batch.careAndHealth)
                t to b
            }

            // 多项综合汇总
            else -> {
                val parts = mutableListOf<String>()
                if (hasDiary) {
                    val dPhotos = batch.newDiaries.sumOf { it.photoCount }
                    val dVideos = batch.newDiaries.sumOf { it.videoCount }
                    val m = formatMediaCount(dPhotos, dVideos)
                    parts.add(if (m.isNotEmpty()) "${batch.newDiaries.size} 篇新日记（含$m）" else "${batch.newDiaries.size} 篇新日记")
                }
                if (hasMedia) {
                    val m = formatMediaCount(
                        batch.addedMedia.sumOf { it.addedPhotos },
                        batch.addedMedia.sumOf { it.addedVideos },
                    )
                    if (m.isNotEmpty()) parts.add("补充$m")
                }
                if (hasComment) {
                    parts.add("${batch.newComments.size} 条新评论")
                }
                if (hasCare) {
                    parts.add(summarizeCareAndHealth(batch.careAndHealth))
                }
                "${actor}同步了新内容" to parts.joinToString("、")
            }
        }

        return FamilyUpdateNotice(
            title = title,
            body = body,
            navTarget = navTarget,
            childId = childId,
            eventKeys = batch.allEventKeys,
        )
    }

    private fun summarizeCareAndHealth(items: List<NewCareOrHealthUpdate>): String {
        val parts = mutableListOf<String>()
        val care = items.filter { it.category == NewCareOrHealthUpdate.Category.CARE }
        if (care.isNotEmpty()) {
            val kinds = care.map { it.detailLabel }.distinct().take(3).joinToString("、")
            parts.add("${care.size} 条照护记录（$kinds）")
        }
        val growth = items.count { it.category == NewCareOrHealthUpdate.Category.GROWTH }
        if (growth > 0) parts.add("$growth 条生长记录")
        val health = items.count {
            it.category == NewCareOrHealthUpdate.Category.MEDICAL ||
                it.category == NewCareOrHealthUpdate.Category.VACCINE ||
                it.category == NewCareOrHealthUpdate.Category.TOOTH
        }
        if (health > 0) parts.add("$health 条健康记录")
        return parts.joinToString("、").ifBlank { "${items.size} 条新记录" }
    }

    private fun formatMediaCount(photos: Int, videos: Int): String = buildList {
        if (photos > 0) add("$photos 张照片")
        if (videos > 0) add("$videos 段视频")
    }.joinToString("、")

    private fun clipPreview(raw: String, maxChars: Int): String {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.length <= maxChars) return cleaned
        return cleaned.take(maxChars).trimEnd() + "…"
    }
}

object FamilyUpdateNotifications {
    const val CHANNEL_ID = "family_updates"
    const val NAV_TARGET_DIARY = "family_diary"
    const val NAV_TARGET_CARE = "family_care"
    const val NAV_TARGET_GROWTH = "family_growth"
    const val NAV_TARGET_HEALTH_MEDICAL = "family_health_medical"
    private const val GROUP_KEY = "com.family.babygrowth.FAMILY_UPDATES"
    private const val NOTIFICATION_TAG = "family_update"
    private const val NOTIFICATION_ID_BASE = 42_000
    private val postedIdsLock = Any()
    private val postedIds = HashSet<Int>()

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "家人动态通知",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "爸爸或妈妈同步新日记、照片、视频或评论时发出系统通知"
            }
            mgr.createNotificationChannel(channel)
        }
    }

    fun inspectChannelState(context: Context): FamilyNotifyChannelState {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return FamilyNotifyChannelState.PERMISSION_DENIED
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return FamilyNotifyChannelState.APP_NOTIFICATIONS_DISABLED
        }
        ensureChannel(context)
        val mgr = context.getSystemService(NotificationManager::class.java)
        val ch = mgr?.getNotificationChannel(CHANNEL_ID)
        if (ch != null) {
            if (ch.importance == NotificationManager.IMPORTANCE_NONE) {
                return FamilyNotifyChannelState.CHANNEL_BLOCKED
            }
            if (ch.importance <= NotificationManager.IMPORTANCE_LOW || (ch.sound == null && !ch.shouldVibrate())) {
                return FamilyNotifyChannelState.CHANNEL_SILENT
            }
        }
        return FamilyNotifyChannelState.READY
    }

    fun canPost(context: Context): Boolean = when (inspectChannelState(context)) {
        FamilyNotifyChannelState.READY, FamilyNotifyChannelState.CHANNEL_SILENT -> true
        FamilyNotifyChannelState.PERMISSION_DENIED,
        FamilyNotifyChannelState.APP_NOTIFICATIONS_DISABLED,
        FamilyNotifyChannelState.CHANNEL_BLOCKED -> false
    }

    fun cancelAll(context: Context) {
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        val idsToCancel = synchronized(postedIdsLock) {
            val copy = postedIds.toList()
            postedIds.clear()
            copy
        }
        runCatching {
            // 先按精确 (tag, id) 取消本进程已入队的通知（与 Android 异步入队 FIFO 保序，可撤回尚在队列中的通知）
            idsToCancel.forEach { id -> mgr.cancel(NOTIFICATION_TAG, id) }
            // 再兜底清理跨进程遗留的同渠道活跃通知
            mgr.activeNotifications
                .filter { it.notification.channelId == CHANNEL_ID }
                .forEach { mgr.cancel(it.tag, it.id) }
        }
    }

    fun notify(context: Context, notice: FamilyUpdateNotice): Boolean {
        if (!canPost(context)) return false
        ensureChannel(context)
        val notificationId = NOTIFICATION_ID_BASE + (notice.eventKeys.joinToString("|").hashCode() and 0x0FFF)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(VaccineNotifications.EXTRA_NAV_TARGET, notice.navTarget)
            if (notice.childId > 0L) putExtra(VaccineNotifications.EXTRA_CHILD_ID, notice.childId)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(notice.title)
            .setContentText(notice.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setGroup(GROUP_KEY)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        return try {
            synchronized(postedIdsLock) { postedIds.add(notificationId) }
            NotificationManagerCompat.from(context).notify(NOTIFICATION_TAG, notificationId, notification)
            true
        } catch (_: SecurityException) {
            synchronized(postedIdsLock) { postedIds.remove(notificationId) }
            false
        }
    }
}
