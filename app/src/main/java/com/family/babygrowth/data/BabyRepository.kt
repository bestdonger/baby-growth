package com.family.babygrowth.data

import androidx.room.withTransaction
import com.family.babygrowth.data.db.AppDatabase
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.CheckupQuestionEntity
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.ChildVaccineOption
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.DiaryVideo
import com.family.babygrowth.data.db.FamilyMember
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.SyncTombstone
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.data.db.VaccinationRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
sealed interface CheckupGrowthLinkMode {
    data object None : CheckupGrowthLinkMode
    data object CreateNew : CheckupGrowthLinkMode
    data class UpdateExisting(
        val targetGrowthSyncId: String,
        val overwriteNonNull: Boolean = true,
        val original: GrowthRecord? = null,
    ) : CheckupGrowthLinkMode {
        internal fun merge(stored: GrowthRecord, weight: Double?, height: Double?, head: Double?): GrowthRecord? {
            // 只提交相对打开编辑页时发生变化的测量值。双方改了同一项且结果不同则拒绝保存。
            fun conflicts(before: Double?, current: Double?, input: Double?) =
                original != null && input != null && input != before && current != before && current != input
            if (conflicts(original?.weightKg, stored.weightKg, weight) ||
                conflicts(original?.heightCm, stored.heightCm, height) ||
                conflicts(original?.headCm, stored.headCm, head)
            ) return null
            fun value(before: Double?, current: Double?, input: Double?) =
                if (input == null || input == before || (!overwriteNonNull && current != null)) current else input
            return stored.copy(
                weightKg = value(original?.weightKg, stored.weightKg, weight),
                heightCm = value(original?.heightCm, stored.heightCm, height),
                headCm = value(original?.headCm, stored.headCm, head),
            )
        }
    }
}

class BabyRepository(
    private val db: AppDatabase,
    private val prefs: AppPrefs,
    private val photoStore: PhotoStore,
    private val mediaSourceStore: ImportedMediaSourceStore? = null,
) {
    private val dao = db.dao()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 本地发生写操作时发出事件，驱动自动云同步防抖触发 */
    private val _localMutations = MutableSharedFlow<Long>(extraBufferCapacity = 16)
    val localMutations: SharedFlow<Long> = _localMutations.asSharedFlow()

    internal fun notifyMutated() {
        prefs.bumpLocalMutationGeneration()
        _localMutations.tryEmit(System.currentTimeMillis())
    }

    fun latestWeight(childId: Long): Flow<GrowthRecord?> = dao.latestWeightOfChild(childId)

    fun latestHeight(childId: Long): Flow<GrowthRecord?> = dao.latestHeightOfChild(childId)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun latestDiaryWithMedia(childId: Long): Flow<Triple<DiaryEntry, List<Photo>, List<DiaryVideo>>?> =
        dao.latestDiaryOfChild(childId).flatMapLatest { entry ->
            if (entry == null) {
                flowOf(null)
            } else {
                val pFlow = dao.photosOfOwnerFlow(Photo.DIARY, entry.id)
                val vFlow = if (entry.syncId.isNotBlank()) dao.diaryVideosByDiarySyncIdFlow(entry.syncId) else flowOf(emptyList())
                combine(pFlow, vFlow) { photos, videos -> Triple(entry, photos, videos) }
            }
        }

    private fun newSyncId(existing: String): String = existing.ifBlank { UUID.randomUUID().toString() }

    val children: Flow<List<Child>> = dao.children()

    val activeChild: Flow<Child?> = combine(children, prefs.activeChildId) { list, activeId ->
        list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
    }

    fun selectChild(childId: Long) {
        prefs.setActiveChildId(childId)
    }

    suspend fun saveChild(
        child: Child,
        birthWeightKg: Double? = null,
        birthHeightCm: Double? = null,
        selectAfterSave: Boolean = true,
    ): Long {
        val now = System.currentTimeMillis()
        val isNew = child.id == 0L
        val safeWeight = birthWeightKg?.takeIf { it.isFinite() && it > 0.0 }
        val safeHeight = birthHeightCm?.takeIf { it.isFinite() && it > 0.0 }
        val id = db.withTransaction {
            val existing = if (!isNew) dao.childById(child.id) else null
            val targetSyncId = child.syncId.ifBlank { existing?.syncId ?: "" }
            val deletedAt = if (targetSyncId.isNotBlank()) dao.tombstone(SyncTombstone.CHILD, targetSyncId)?.deletedAt else null
            if (!isNew && (existing == null || existing.syncId != targetSyncId || (deletedAt ?: -1L) > existing.updatedAt)) {
                return@withTransaction -1L
            }
            val stamped = child.copy(
                avatarPath = if (existing != null) existing.avatarPath else child.avatarPath,
                avatarUpdatedAt = existing?.avatarTime()?.takeIf { it >= 0L },
                avatarTimeEstimated = existing != null && existing.avatarPath != null &&
                    (existing.avatarTimeEstimated || existing.avatarUpdatedAt == null),
                syncId = newSyncId(targetSyncId),
                updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L),
            )
            val savedId = dao.upsertChild(stamped).let { if (it == -1L) stamped.id else it }
            dao.clearTombstone(SyncTombstone.CHILD, stamped.syncId)
            if (isNew && (safeWeight != null || safeHeight != null)) {
                dao.upsertGrowth(
                    GrowthRecord(
                        childId = savedId,
                        day = stamped.birthDay,
                        weightKg = safeWeight,
                        heightCm = safeHeight,
                        note = "出生记录",
                        syncId = UUID.randomUUID().toString(),
                        updatedAt = now,
                    )
                )
            }
            savedId
        }
        if (id <= 0L) return id
        if (selectAfterSave) prefs.setActiveChildId(id)
        notifyMutated()
        return id
    }

    suspend fun updateChildAvatar(child: Child, newAvatarPath: String?): Boolean {
        val oldPath = db.withTransaction {
            val latest = dao.childById(child.id) ?: return@withTransaction null
            if (latest.syncId != child.syncId) return@withTransaction null
            val changedAt = maxOf(System.currentTimeMillis(), latest.updatedAt + 1L, latest.avatarTime() + 1L)
            val stamped = latest.copy(
                avatarPath = newAvatarPath,
                avatarUpdatedAt = changedAt,
                avatarTimeEstimated = false,
                syncId = newSyncId(latest.syncId),
                updatedAt = changedAt,
            )
            dao.upsertChild(stamped)
            latest.avatarPath ?: ""
        } ?: return false
        if (oldPath.isNotEmpty() && oldPath != newAvatarPath) {
            photoStore.delete(oldPath)
        }
        notifyMutated()
        return true
    }

    // ---- 家庭成员身份 ----
    val familyMembers: Flow<List<FamilyMember>> = dao.familyMembers()

    val activeFamilyMember: Flow<FamilyMember?> =
        combine(dao.familyMembers(), prefs.currentMemberSyncId) { members, curId ->
            if (curId.isNullOrBlank()) null
            else members.firstOrNull { !it.archived && it.syncId == curId }
        }

    private suspend fun resolveMemberAttribution(overrideSyncId: String? = null): Pair<String?, String> {
        val targetId = overrideSyncId?.trim()?.ifEmpty { null } ?: prefs.currentMemberSyncId.value
        if (targetId.isNullOrBlank()) return null to ""
        val member = dao.familyMemberBySyncId(targetId)
        if (member != null) {
            if (member.archived) return null to ""
            return member.syncId to member.displayName.trim()
        }
        val role = FamilyRole.bySingletonSyncId(targetId)
        return if (role != null) targetId to role.defaultLabel else null to ""
    }

    /**
     * 切换或首次创建家庭角色：
     * - 若核心唯一角色（妈妈/爸爸/奶奶/爷爷/外婆/外公）已存在且未停用，仅切换本机选中项（不改写资料、不递增 updatedAt、不触发同步），
     *   避免一台手机选「妈妈」把另一台手机刚上传的自定义照片头像覆盖掉。
     */
    suspend fun selectOrEnsureRole(
        role: FamilyRole,
        customDisplayName: String? = null,
        setLocalActive: Boolean = true,
    ): FamilyMember {
        val now = System.currentTimeMillis()
        var mutated = false
        val member = db.withTransaction {
            val singletonId = role.singletonSyncId
            val existing = singletonId?.let { dao.familyMemberBySyncId(it) }
            if (existing != null && !existing.archived && customDisplayName.isNullOrBlank()) {
                return@withTransaction existing
            }
            val label = customDisplayName?.trim()?.take(16)?.ifBlank { role.defaultLabel } ?: role.defaultLabel
            val next = if (existing != null) {
                existing.copy(
                    displayName = if (!customDisplayName.isNullOrBlank()) label else existing.displayName,
                    archived = false,
                    updatedAt = maxOf(now, existing.updatedAt + 1L),
                )
            } else {
                val sid = singletonId ?: UUID.randomUUID().toString()
                FamilyMember(
                    syncId = sid,
                    roleCode = role.code,
                    displayName = label,
                    avatarPath = null,
                    avatarClearedAt = 0L,
                    archived = false,
                    sort = role.sortOrder,
                    updatedAt = now,
                )
            }
            dao.clearTombstone(SyncTombstone.FAMILY_MEMBER, next.syncId)
            dao.upsertFamilyMember(next)
            mutated = true
            next
        }
        if (setLocalActive) {
            prefs.setCurrentMemberSyncId(member.syncId)
        }
        if (mutated) notifyMutated()
        return member
    }

    /** 仅切换本机当前身份（零数据库写入、零同步流量） */
    fun selectLocalMember(syncId: String?) {
        prefs.setCurrentMemberSyncId(syncId)
    }

    suspend fun updateFamilyMemberProfile(
        syncId: String,
        newDisplayName: String? = null,
        newAvatarPath: String? = null,
        clearAvatar: Boolean = false,
    ): Boolean {
        val now = System.currentTimeMillis()
        var oldAvatarToDelete: String? = null
        val updated = db.withTransaction {
            val existing = dao.familyMemberBySyncId(syncId) ?: return@withTransaction false
            if (existing.archived) return@withTransaction false
            val cleanName = newDisplayName?.trim()?.take(16)?.ifBlank { existing.displayName } ?: existing.displayName
            val nextAvatar = when {
                clearAvatar -> null
                newAvatarPath != null -> newAvatarPath
                else -> existing.avatarPath
            }
            val nextAvatarUpdatedAt = when {
                newAvatarPath != null -> maxOf(now, existing.avatarUpdatedAt + 1L, existing.avatarClearedAt + 1L)
                else -> existing.avatarUpdatedAt
            }
            val nextClearedAt = when {
                clearAvatar -> maxOf(now, existing.avatarClearedAt + 1L, existing.avatarUpdatedAt + 1L)
                else -> existing.avatarClearedAt
            }
            val next = existing.copy(
                displayName = cleanName,
                avatarPath = nextAvatar,
                avatarUpdatedAt = nextAvatarUpdatedAt,
                avatarClearedAt = nextClearedAt,
                updatedAt = maxOf(now, existing.updatedAt + 1L),
            )
            dao.upsertFamilyMember(next)
            dao.clearTombstone(SyncTombstone.FAMILY_MEMBER, syncId)
            val prevPath = existing.avatarPath
            if (!prevPath.isNullOrBlank() && prevPath != nextAvatar && dao.memberAvatarReferenceCount(prevPath) == 0) {
                oldAvatarToDelete = prevPath
            }
            true
        }
        if (!updated) return false
        oldAvatarToDelete?.let {
            photoStore.delete(it)
            prefs.markMediaDeletedForGc()
        }
        notifyMutated()
        return true
    }

    suspend fun archiveFamilyMember(syncId: String) {
        val now = System.currentTimeMillis()
        val changed = db.withTransaction {
            val existing = dao.familyMemberBySyncId(syncId) ?: return@withTransaction false
            if (existing.archived) return@withTransaction false
            dao.upsertFamilyMember(existing.copy(archived = true, updatedAt = maxOf(now, existing.updatedAt + 1L)))
            true
        }
        if (prefs.currentMemberSyncId.value == syncId) {
            prefs.setCurrentMemberSyncId(null)
        }
        if (changed) notifyMutated()
    }

    suspend fun deleteChild(childId: Long) {
        val now = System.currentTimeMillis()
        val mediaPaths = db.withTransaction {
            val target = dao.childById(childId)
            val photos = dao.photosOfChild(childId)
            val videos = dao.allDiaryVideos().filter { it.childId == childId }
            val comments = dao.diaryCommentsOfChildNow(childId)
            if (target != null && target.syncId.isNotBlank()) {
                dao.putTombstone(SyncTombstone(SyncTombstone.CHILD, target.syncId, maxOf(now, target.updatedAt + 1L)))
            }
            for (v in videos) {
                if (v.syncId.isNotBlank()) {
                    dao.putTombstone(SyncTombstone(SyncTombstone.DIARY_VIDEO, v.syncId, maxOf(now, v.updatedAt + 1L)))
                }
            }
            for (c in comments) {
                if (c.syncId.isNotBlank()) {
                    dao.putTombstone(SyncTombstone(SyncTombstone.DIARY_COMMENT, c.syncId, maxOf(now, c.updatedAt + 1L)))
                }
            }
            dao.deletePhotos(photos)
            dao.deleteChild(childId)
            buildList {
                photos.forEach { add(it.path) }
                videos.forEach { v ->
                    if (v.videoPath.isNotBlank()) add(v.videoPath)
                    if (v.posterPath.isNotBlank()) add(v.posterPath)
                }
                target?.avatarPath?.let { add(it) }
            }.distinct().filter { isMediaPathUnreferenced(it) }
        }
        mediaPaths.forEach { photoStore.delete(it) }
        if (mediaPaths.isNotEmpty()) {
            mediaSourceStore?.removePathsAsync(mediaPaths)
            prefs.markMediaDeletedForGc()
        }
        if (prefs.activeChildId.value == childId) {
            val next = dao.childrenNow().firstOrNull()?.id
            prefs.setActiveChildId(next)
        }
        notifyMutated()
    }

    // ---- 疫苗 ----
    fun vaccinations(childId: Long): Flow<List<VaccinationRecord>> = dao.vaccinations(childId)
    fun vaccineOptions(childId: Long): Flow<Set<String>> = dao.options(childId).map { it.toSet() }

    fun vaccinePhotosByDoseKey(childId: Long): Flow<Map<String, List<Photo>>> =
        combine(dao.vaccinations(childId), dao.photosOfChildVaccines(childId)) { recs, photos ->
            val byOwner = photos.groupBy { it.ownerId }
            recs.associate { it.doseKey to (byOwner[it.id] ?: emptyList()) }
        }

    private suspend fun childSyncKey(childId: Long): String {
        val c = dao.childById(childId) ?: return childId.toString()
        if (c.syncId.isNotBlank()) return c.syncId
        val sid = UUID.randomUUID().toString()
        dao.upsertChild(c.copy(syncId = sid, updatedAt = c.updatedAt.takeIf { it > 0 } ?: System.currentTimeMillis()))
        return sid
    }

    suspend fun markVaccinated(
        childId: Long,
        doseKey: String,
        doneDay: Long,
        location: String,
        batchNo: String,
        note: String,
        photoPaths: List<String> = emptyList(),
    ) {
        val todayEpochDay = java.time.LocalDate.now().toEpochDay()
        if (doneDay > todayEpochDay) return
        val now = System.currentTimeMillis()
        var unreferencedPhotos: List<String> = emptyList()
        db.withTransaction {
            val existing = dao.vaccinationByKey(childId, doseKey)
            val oldPhotos = if (existing != null) dao.photosOf(Photo.VACCINE, existing.id) else emptyList()
            val cKey = childSyncKey(childId)
            val tomb = dao.tombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
            val record = VaccinationRecord(
                id = existing?.id ?: 0,
                childId = childId,
                doseKey = doseKey,
                status = VaccinationRecord.DONE,
                doneDay = doneDay,
                plannedDay = null,
                location = location.trim(),
                batchNo = batchNo.trim(),
                note = note.trim(),
                syncId = newSyncId(existing?.syncId ?: ""),
                updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L, (tomb?.deletedAt ?: 0L) + 1L),
            )
            val savedId = dao.upsertVaccination(record).let { if (it == -1L) record.id else it }
            dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
            dao.deletePhotosOf(Photo.VACCINE, savedId)
            if (photoPaths.isNotEmpty()) {
                dao.insertPhotos(photoPaths.mapIndexed { idx, p ->
                    Photo(ownerType = Photo.VACCINE, ownerId = savedId, path = p, sort = idx)
                })
            }
            val keep = photoPaths.toSet()
            unreferencedPhotos = oldPhotos.map { it.path }.distinct()
                .filter { it !in keep && isMediaPathUnreferenced(it) }
        }
        unreferencedPhotos.forEach { photoStore.delete(it) }
        if (unreferencedPhotos.isNotEmpty()) prefs.markMediaDeletedForGc()
        notifyMutated()
    }

    suspend fun batchMarkVaccinated(childId: Long, items: List<Pair<String, Long>>): Int {
        if (items.isEmpty()) return 0
        val now = System.currentTimeMillis()
        var count = 0
        db.withTransaction {
            val cKey = childSyncKey(childId)
            for ((doseKey, doneDay) in items) {
                val existing = dao.vaccinationByKey(childId, doseKey)
                if (existing?.status == VaccinationRecord.DONE) continue
                val tomb = dao.tombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
                dao.upsertVaccination(
                    VaccinationRecord(
                        id = existing?.id ?: 0,
                        childId = childId,
                        doseKey = doseKey,
                        status = VaccinationRecord.DONE,
                        doneDay = doneDay,
                        plannedDay = null,
                        location = existing?.location ?: "",
                        batchNo = existing?.batchNo ?: "",
                        note = existing?.note?.ifBlank { "批量补录" } ?: "批量补录",
                        syncId = newSyncId(existing?.syncId ?: ""),
                        updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L, (tomb?.deletedAt ?: 0L) + 1L),
                    )
                )
                dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
                count++
            }
        }
        if (count > 0) notifyMutated()
        return count
    }

    suspend fun rescheduleDose(childId: Long, doseKey: String, plannedDay: Long, note: String = "") {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = dao.vaccinationByKey(childId, doseKey)
            val cKey = childSyncKey(childId)
            val tomb = dao.tombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
            dao.upsertVaccination(
                VaccinationRecord(
                    id = existing?.id ?: 0,
                    childId = childId,
                    doseKey = doseKey,
                    status = VaccinationRecord.PLANNED,
                    doneDay = null,
                    plannedDay = plannedDay,
                    note = note.trim(),
                    syncId = newSyncId(existing?.syncId ?: ""),
                    updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L, (tomb?.deletedAt ?: 0L) + 1L),
                )
            )
            dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
        }
        notifyMutated()
    }

    suspend fun skipDose(childId: Long, doseKey: String, note: String = "") {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = dao.vaccinationByKey(childId, doseKey)
            val cKey = childSyncKey(childId)
            val tomb = dao.tombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
            dao.upsertVaccination(
                VaccinationRecord(
                    id = existing?.id ?: 0,
                    childId = childId,
                    doseKey = doseKey,
                    status = VaccinationRecord.SKIPPED,
                    note = note.trim(),
                    syncId = newSyncId(existing?.syncId ?: ""),
                    updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L, (tomb?.deletedAt ?: 0L) + 1L),
                )
            )
            dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
        }
        notifyMutated()
    }

    suspend fun restoreVaccination(prev: VaccinationRecord, photoPaths: List<String>) {
        val now = System.currentTimeMillis()
        var unreferencedPhotos: List<String> = emptyList()
        db.withTransaction {
            val current = dao.vaccinationByKey(prev.childId, prev.doseKey)
            val currentPhotos = if (current != null) dao.photosOf(Photo.VACCINE, current.id) else emptyList()
            val cKey = childSyncKey(prev.childId)
            val tomb = dao.tombstone(SyncTombstone.VACCINATION, "$cKey:${prev.doseKey}")
            val restored = prev.copy(
                id = current?.id ?: prev.id,
                syncId = newSyncId(prev.syncId.ifBlank { current?.syncId ?: "" }),
                updatedAt = maxOf(now, maxOf(prev.updatedAt, current?.updatedAt ?: 0L) + 1L, (tomb?.deletedAt ?: 0L) + 1L),
            )
            val savedId = dao.upsertVaccination(restored).let { if (it == -1L) restored.id else it }
            dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:${prev.doseKey}")
            dao.deletePhotosOf(Photo.VACCINE, savedId)
            if (photoPaths.isNotEmpty()) {
                dao.insertPhotos(photoPaths.mapIndexed { idx, p ->
                    Photo(ownerType = Photo.VACCINE, ownerId = savedId, path = p, sort = idx)
                })
            }
            val keep = photoPaths.toSet()
            unreferencedPhotos = currentPhotos.map { it.path }.distinct()
                .filter { it !in keep && isMediaPathUnreferenced(it) }
        }
        unreferencedPhotos.forEach { photoStore.delete(it) }
        if (unreferencedPhotos.isNotEmpty()) prefs.markMediaDeletedForGc()
        notifyMutated()
    }

    suspend fun resetDose(childId: Long, doseKey: String) {
        val now = System.currentTimeMillis()
        var unreferencedPhotos: List<String> = emptyList()
        db.withTransaction {
            val existing = dao.vaccinationByKey(childId, doseKey)
            val oldPhotos = if (existing != null) dao.photosOf(Photo.VACCINE, existing.id) else emptyList()
            val cKey = childSyncKey(childId)
            val tombAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L)
            dao.putTombstone(SyncTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey", tombAt))
            if (existing != null) dao.deletePhotosOf(Photo.VACCINE, existing.id)
            dao.deleteVaccination(childId, doseKey)
            unreferencedPhotos = oldPhotos.map { it.path }.distinct().filter { isMediaPathUnreferenced(it) }
        }
        unreferencedPhotos.forEach { photoStore.delete(it) }
        if (unreferencedPhotos.isNotEmpty()) prefs.markMediaDeletedForGc()
        notifyMutated()
    }

    suspend fun setVaccineOption(childId: Long, optionKey: String, enabled: Boolean) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val cKey = childSyncKey(childId)
            val existing = dao.optionByKey(childId, optionKey)
            val tomb = dao.tombstone(SyncTombstone.OPTION, "$cKey:$optionKey")
            val writeTs = maxOf(now, (existing?.updatedAt ?: 0L) + 1L, (tomb?.deletedAt ?: 0L) + 1L)
            if (enabled) {
                dao.addOption(ChildVaccineOption(childId, optionKey, updatedAt = writeTs))
                dao.clearTombstone(SyncTombstone.OPTION, "$cKey:$optionKey")
            } else {
                dao.removeOption(ChildVaccineOption(childId, optionKey))
                dao.putTombstone(SyncTombstone(SyncTombstone.OPTION, "$cKey:$optionKey", writeTs))
            }
        }
        notifyMutated()
    }

    // ---- 生长记录 ----
    fun growth(childId: Long): Flow<List<GrowthRecord>> = dao.growth(childId)

    suspend fun saveGrowth(record: GrowthRecord): Boolean {
        val now = System.currentTimeMillis()
        val isEdit = record.id != 0L
        val saved = db.withTransaction {
            val existing = if (isEdit) dao.growthById(record.id) else null
            val targetSyncId = record.syncId.ifBlank { existing?.syncId ?: "" }
            val growthTomb = if (targetSyncId.isNotBlank()) dao.tombstone(SyncTombstone.GROWTH, targetSyncId) else null
            if (isEdit && (existing == null || (growthTomb != null && growthTomb.deletedAt >= existing.updatedAt))) {
                return@withTransaction false
            }
            val stamped = record.copy(
                syncId = newSyncId(targetSyncId),
                updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L),
            )
            dao.upsertGrowth(stamped)
            dao.clearTombstone(SyncTombstone.GROWTH, stamped.syncId)
            true
        }
        if (saved) notifyMutated()
        return saved
    }

    suspend fun deleteGrowth(record: GrowthRecord) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val stored = if (record.id > 0L) dao.growthById(record.id) else null
            val syncKey = record.syncId.ifBlank { stored?.syncId ?: "" }
            if (syncKey.isNotBlank()) {
                val tombAt = maxOf(now, maxOf(record.updatedAt, stored?.updatedAt ?: 0L) + 1L)
                dao.putTombstone(SyncTombstone(SyncTombstone.GROWTH, syncKey, tombAt))
            }
            dao.deleteGrowth(stored ?: record)
        }
        notifyMutated()
    }

    // ---- 日记与照片/视频 ----
    fun diaryWithPhotos(childId: Long): Flow<List<Pair<DiaryEntry, List<Photo>>>> =
        combine(dao.diary(childId), dao.photosOfChildDiaries(childId)) { entries, photos ->
            val byOwner = photos.groupBy { it.ownerId }
            entries.map { it to (byOwner[it.id] ?: emptyList()) }
        }

    fun diaryVideos(childId: Long): Flow<List<DiaryVideo>> = dao.diaryVideosOfChild(childId)

    fun diaryComments(childId: Long): Flow<List<DiaryComment>> = dao.diaryCommentsOfChild(childId)

    suspend fun addDiaryComment(
        childId: Long,
        diaryId: Long,
        rawBody: String,
        replyToSyncId: String? = null,
        authorSyncIdOverride: String? = null,
    ): Boolean {
        val body = rawBody.trim().take(500)
        if (body.isEmpty()) return false
        val now = System.currentTimeMillis()
        val added = db.withTransaction {
            val diary = dao.diaryById(diaryId) ?: return@withTransaction false
            if (diary.childId != childId) return@withTransaction false
            val ensuredDiarySyncId = if (diary.syncId.isNotBlank()) {
                diary.syncId
            } else {
                val sid = UUID.randomUUID().toString()
                dao.upsertDiary(
                    diary.copy(
                        syncId = sid,
                        createdAt = diary.effectiveCreatedAt(),
                        updatedAt = maxOf(now, diary.updatedAt + 1L),
                    )
                )
                sid
            }
            val diaryTomb = dao.tombstone(SyncTombstone.DIARY, ensuredDiarySyncId)
            if (diaryTomb != null && diaryTomb.deletedAt >= diary.updatedAt) {
                return@withTransaction false
            }
            val safeReplyTo = replyToSyncId?.trim()?.takeIf { it.isNotEmpty() }?.let { targetSid ->
                val parent = dao.diaryCommentBySyncId(targetSid)
                if (parent != null && parent.diarySyncId == ensuredDiarySyncId) targetSid else null
            }
            val (authorSid, authorLabel) = resolveMemberAttribution(authorSyncIdOverride)
            val commentSyncId = UUID.randomUUID().toString()
            dao.upsertDiaryComment(
                DiaryComment(
                    childId = childId,
                    diarySyncId = ensuredDiarySyncId,
                    syncId = commentSyncId,
                    authorMemberSyncId = authorSid,
                    authorLabelSnapshot = authorLabel,
                    body = body,
                    replyToSyncId = safeReplyTo,
                    createdAt = now,
                    updatedAt = now,
                )
            )
            dao.clearTombstone(SyncTombstone.DIARY_COMMENT, commentSyncId)
            true
        }
        if (added) notifyMutated()
        return added
    }

    suspend fun editDiaryComment(commentSyncId: String, rawBody: String): Boolean {
        val body = rawBody.trim().take(500)
        if (body.isEmpty()) return false
        val now = System.currentTimeMillis()
        val saved = db.withTransaction {
            val cur = dao.diaryCommentBySyncId(commentSyncId) ?: return@withTransaction false
            val commentTomb = dao.tombstone(SyncTombstone.DIARY_COMMENT, commentSyncId)
            if (commentTomb != null && commentTomb.deletedAt >= cur.updatedAt) return@withTransaction false
            dao.upsertDiaryComment(
                cur.copy(
                    body = body,
                    updatedAt = maxOf(now, cur.updatedAt + 1L),
                )
            )
            true
        }
        if (saved) notifyMutated()
        return saved
    }

    suspend fun deleteDiaryComment(commentSyncId: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val cur = dao.diaryCommentBySyncId(commentSyncId)
            val tombAt = maxOf(now, (cur?.updatedAt ?: 0L) + 1L)
            dao.putTombstone(SyncTombstone(SyncTombstone.DIARY_COMMENT, commentSyncId, tombAt))
            dao.deleteDiaryCommentBySyncId(commentSyncId)
        }
        notifyMutated()
    }

    suspend fun saveDiary(
        base: DiaryEntry?,
        entry: DiaryEntry,
        photoPaths: List<String>,
        addedPhotoPaths: List<String> = emptyList(),
        removedPhotos: Set<Photo> = emptySet(),
        addedVideos: List<DiaryVideo> = emptyList(),
        removedVideoSyncIds: Set<String> = emptySet(),
        overrideAuthorMemberSyncId: String? = null,
        authorExplicitlyChanged: Boolean = false,
        createdAtExplicitlyChanged: Boolean = false,
        captureByPath: Map<String, CaptureTime> = emptyMap(),
    ): Boolean {
        val now = System.currentTimeMillis()
        val isEdit = entry.id != 0L
        var unreferencedMedia: List<String> = emptyList()
        val saved = db.withTransaction {
            val existing = if (isEdit) dao.diaryById(entry.id) else null
            val targetSyncId = entry.syncId.ifBlank { existing?.syncId ?: "" }
            val diaryTomb = if (targetSyncId.isNotBlank()) dao.tombstone(SyncTombstone.DIARY, targetSyncId) else null
            if (isEdit && (
                    existing == null ||
                        existing.childId != entry.childId ||
                        (entry.syncId.isNotBlank() && existing.syncId.isNotBlank() && existing.syncId != entry.syncId) ||
                        (diaryTomb != null && diaryTomb.deletedAt >= existing.updatedAt)
                    )
            ) {
                return@withTransaction false
            }
            val (authorSid, authorLabel, authorUpdatedAt) = when {
                !isEdit -> {
                    if (authorExplicitlyChanged && overrideAuthorMemberSyncId.isNullOrBlank()) {
                        Triple(null, "", 0L)
                    } else {
                        val (sid, lbl) = resolveMemberAttribution(overrideAuthorMemberSyncId)
                        Triple(sid, lbl, if (sid != null || lbl.isNotBlank()) now else 0L)
                    }
                }
                authorExplicitlyChanged -> {
                    if (overrideAuthorMemberSyncId.isNullOrBlank()) {
                        Triple(null, "", maxOf(now, (existing?.authorUpdatedAt ?: 0L) + 1L))
                    } else {
                        val (sid, lbl) = resolveMemberAttribution(overrideAuthorMemberSyncId)
                        Triple(sid, lbl, maxOf(now, (existing?.authorUpdatedAt ?: 0L) + 1L))
                    }
                }
                else -> Triple(
                    existing?.authorMemberSyncId,
                    existing?.authorLabelSnapshot ?: "",
                    existing?.authorUpdatedAt ?: 0L,
                )
            }
            val (resolvedCreatedAt, resolvedCreatedAtUpdatedAt) = resolveDiaryCreatedAtOnSave(
                isEdit = isEdit,
                submittedCreatedAt = entry.createdAt,
                submittedTime = entry.time,
                existingCreatedAt = existing?.effectiveCreatedAt(),
                existingCreatedAtUpdatedAt = existing?.createdAtUpdatedAt ?: 0L,
                createdAtExplicitlyChanged = createdAtExplicitlyChanged,
                now = now,
            )
            val merged = if (existing == null) entry else {
                if (base == null || base.id != entry.id) return@withTransaction false
                mergeDiaryText(base, entry, existing) ?: return@withTransaction false
            }
            val stamped = merged.copy(
                time = resolvedCreatedAt,
                createdAt = resolvedCreatedAt,
                createdAtUpdatedAt = resolvedCreatedAtUpdatedAt,
                syncId = newSyncId(targetSyncId),
                updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L),
                authorMemberSyncId = authorSid,
                authorLabelSnapshot = authorLabel,
                authorUpdatedAt = authorUpdatedAt,
            )
            val photosChanged = !isEdit || addedPhotoPaths.isNotEmpty() || removedPhotos.isNotEmpty()
            val oldPhotos = if (isEdit && (photosChanged || !hasDiaryText(stamped))) {
                dao.photosOf(Photo.DIARY, stamped.id)
            } else emptyList()
            val retained = retainDiaryPhotos(oldPhotos, removedPhotos) ?: return@withTransaction false
            val finalPhotoPaths = when {
                !isEdit -> photoPaths.filter { it.isNotBlank() }.distinct()
                !photosChanged -> oldPhotos.map { it.path }
                else -> mergeEditedPhotoPaths(retained.map { it.path }, addedPhotoPaths, emptySet())
            }
            if (!hasDiaryText(stamped) && finalPhotoPaths.isEmpty() &&
                addedVideos.none { it.syncId !in removedVideoSyncIds } &&
                dao.diaryVideosByDiarySyncIdNow(stamped.syncId).none { it.syncId !in removedVideoSyncIds }
            ) return@withTransaction false
            val id = dao.upsertDiary(stamped).let { if (it == -1L) stamped.id else it }
            dao.clearTombstone(SyncTombstone.DIARY, stamped.syncId)
            val removedMediaCandidates = mutableListOf<String>()
            if (photosChanged) {
                dao.deletePhotosOf(Photo.DIARY, id)
                if (finalPhotoPaths.isNotEmpty()) {
                    dao.insertPhotos(diaryPhotos(id, finalPhotoPaths, retained, captureByPath))
                }

                val keepPhotos = finalPhotoPaths.toSet()
                oldPhotos.map { it.path }.distinct().filterTo(removedMediaCandidates) { it !in keepPhotos }
            }

            // 仅按显式增量（新增/移除）更新视频附件，避免编辑文字期间并发同步合入的视频被旧快照误删或已删视频被复活
            if (removedVideoSyncIds.isNotEmpty() || addedVideos.isNotEmpty()) {
                val currentVideos = dao.diaryVideosByDiarySyncIdNow(stamped.syncId)
                for (oldV in currentVideos) {
                    if (oldV.syncId in removedVideoSyncIds) {
                        dao.putTombstone(SyncTombstone(SyncTombstone.DIARY_VIDEO, oldV.syncId, maxOf(now, oldV.updatedAt + 1L)))
                        dao.deleteDiaryVideoBySyncId(oldV.syncId)
                        if (oldV.videoPath.isNotBlank()) removedMediaCandidates.add(oldV.videoPath)
                        if (oldV.posterPath.isNotBlank()) removedMediaCandidates.add(oldV.posterPath)
                    }
                }
                var nextSort = (currentVideos.maxOfOrNull { it.sort } ?: -1) + 1
                for (v in addedVideos) {
                    val sid = v.syncId.ifBlank { UUID.randomUUID().toString() }
                    if (sid in removedVideoSyncIds) continue
                    dao.clearTombstone(SyncTombstone.DIARY_VIDEO, sid)
                    dao.upsertDiaryVideo(
                        v.copy(
                            childId = stamped.childId,
                            diarySyncId = stamped.syncId,
                            syncId = sid,
                            sort = nextSort++,
                            updatedAt = maxOf(now, v.updatedAt),
                        )
                    )
                }
            }

            unreferencedMedia = removedMediaCandidates.distinct().filter { isMediaPathUnreferenced(it) }
            true
        }
        if (!saved) return false
        if (unreferencedMedia.isNotEmpty()) {
            unreferencedMedia.forEach { photoStore.delete(it) }
            mediaSourceStore?.removePathsAsync(unreferencedMedia)
            prefs.markMediaDeletedForGc()
        }
        notifyMutated()
        return true
    }

    private suspend fun isMediaPathUnreferenced(path: String): Boolean =
        dao.photoReferenceCount(path) == 0 &&
            dao.avatarReferenceCount(path) == 0 &&
            dao.videoReferenceCount(path) == 0 &&
            dao.memberAvatarReferenceCount(path) == 0

    suspend fun deleteUnreferencedPhotos(paths: Collection<String>) {
        val unique = paths.distinct().filter { it.isNotBlank() }
        if (unique.isEmpty()) return
        val unreferenced = db.withTransaction {
            unique.filter { isMediaPathUnreferenced(it) }
        }
        if (unreferenced.isNotEmpty()) {
            unreferenced.forEach { photoStore.delete(it) }
            mediaSourceStore?.removePathsAsync(unreferenced)
            prefs.markMediaDeletedForGc()
        }
    }

    /** 在应用级后台协程安全清理未被引用的草稿照片/视频，不随页面销毁而中断，也绝不误删已提交附件 */
    fun scheduleCleanupUnreferencedPhotos(paths: Collection<String>) {
        val snapshot = paths.distinct().filter { it.isNotBlank() }
        if (snapshot.isEmpty()) return
        backgroundScope.launch {
            runCatching { deleteUnreferencedPhotos(snapshot) }
        }
    }

    suspend fun deleteDiary(entryId: Long) {
        val now = System.currentTimeMillis()
        val unreferencedMedia = db.withTransaction {
            val existing = dao.diaryById(entryId)
            val photos = dao.photosOf(Photo.DIARY, entryId)
            val videos = if (existing != null && existing.syncId.isNotBlank()) {
                dao.diaryVideosByDiarySyncIdNow(existing.syncId)
            } else {
                emptyList()
            }
            val comments = if (existing != null && existing.syncId.isNotBlank()) {
                dao.diaryCommentsByDiarySyncIdNow(existing.syncId)
            } else {
                emptyList()
            }
            if (existing != null && existing.syncId.isNotBlank()) {
                dao.putTombstone(SyncTombstone(SyncTombstone.DIARY, existing.syncId, maxOf(now, existing.updatedAt + 1L)))
            }
            for (v in videos) {
                if (v.syncId.isNotBlank()) {
                    dao.putTombstone(SyncTombstone(SyncTombstone.DIARY_VIDEO, v.syncId, maxOf(now, v.updatedAt + 1L)))
                }
                dao.deleteDiaryVideoBySyncId(v.syncId)
            }
            for (c in comments) {
                if (c.syncId.isNotBlank()) {
                    dao.putTombstone(SyncTombstone(SyncTombstone.DIARY_COMMENT, c.syncId, maxOf(now, c.updatedAt + 1L)))
                }
            }
            if (existing != null && existing.syncId.isNotBlank()) {
                dao.deleteCommentsOfDiarySyncId(existing.syncId)
            }
            dao.deletePhotosOf(Photo.DIARY, entryId)
            dao.deleteDiary(entryId)
            val candidates = photos.map { it.path } + videos.flatMap { listOfNotNull(it.videoPath.takeIf(String::isNotBlank), it.posterPath.takeIf(String::isNotBlank)) }
            candidates.distinct().filter { isMediaPathUnreferenced(it) }
        }
        if (unreferencedMedia.isNotEmpty()) {
            unreferencedMedia.forEach { photoStore.delete(it) }
            mediaSourceStore?.removePathsAsync(unreferencedMedia)
            prefs.markMediaDeletedForGc()
        }
        notifyMutated()
    }

    // ---- 日常记录 ----
    fun careLogs(childId: Long): Flow<List<CareLog>> = dao.care(childId)
    fun careLogsByKinds(childId: Long, kinds: List<String>): Flow<List<CareLog>> = dao.careByKinds(childId, kinds)
    fun careLogsPage(
        childId: Long,
        kinds: List<String>?,
        startInclusive: Long? = null,
        beforeExclusive: Long?,
        limitPlusOne: Int,
    ): Flow<List<CareLog>> {
        require(startInclusive == null || beforeExclusive != null) {
            "startInclusive requires beforeExclusive to be non-null"
        }
        return when {
            startInclusive != null && beforeExclusive != null -> {
                if (kinds.isNullOrEmpty()) dao.carePageInRange(childId, startInclusive, beforeExclusive, limitPlusOne)
                else dao.carePageByKindsInRange(childId, kinds, startInclusive, beforeExclusive, limitPlusOne)
            }
            kinds.isNullOrEmpty() && beforeExclusive == null -> dao.carePageLatest(childId, limitPlusOne)
            kinds.isNullOrEmpty() -> dao.carePageBefore(childId, beforeExclusive!!, limitPlusOne)
            beforeExclusive == null -> dao.carePageByKindsLatest(childId, kinds, limitPlusOne)
            else -> dao.carePageByKindsBefore(childId, kinds, beforeExclusive, limitPlusOne)
        }
    }

    fun earliestCareStart(childId: Long, kinds: List<String>?): Flow<Long?> =
        if (kinds.isNullOrEmpty()) dao.earliestCareStart(childId)
        else dao.earliestCareStartByKinds(childId, kinds)

    fun allSolidLogs(childId: Long): Flow<List<CareLog>> = dao.allSolidLogs(childId)
    fun activeSleepLogs(childId: Long): Flow<List<CareLog>> = dao.activeSleep(childId)
    suspend fun activeSleepLogsOnce(childId: Long): List<CareLog> = dao.activeSleepOnce(childId)
    suspend fun careById(id: Long): CareLog? = dao.careById(id)

    /**
     * 原子化开启唯一睡眠计时：事务内先检视该宝宝是否已有未结束睡眠记录，避免连续快速点击创建重复计时或错绑白噪声。
     * 返回实际落库的 CareLog（含最终 id 与 syncId）；若已存在进行中睡眠则返回 null。
     */
    suspend fun startActiveSleepIfNone(childId: Long, startMillis: Long, note: String): CareLog? {
        val now = System.currentTimeMillis()
        val inserted = db.withTransaction {
            if (dao.activeSleepOnce(childId).isNotEmpty()) return@withTransaction null
            val candidate = CareLog(
                childId = childId,
                kind = CareKind.SLEEP,
                start = startMillis,
                end = null,
                note = note.trim(),
                syncId = newSyncId(""),
                updatedAt = now,
            )
            val rowId = dao.upsertCare(candidate)
            dao.clearTombstone(SyncTombstone.CARE, candidate.syncId)
            if (rowId <= 0L) null else dao.careById(rowId) ?: candidate.copy(id = rowId)
        }
        if (inserted != null) {
            notifyMutated()
        }
        return inserted
    }
    fun latestCompletedSleep(childId: Long): Flow<CareLog?> = dao.latestCompletedSleep(childId)
    fun latestDiaper(childId: Long): Flow<CareLog?> = dao.latestDiaper(childId)
    fun careSince(childId: Long, fromMillis: Long): Flow<List<CareLog>> = dao.careSince(childId, fromMillis)
    fun careInRange(childId: Long, fromMillis: Long, toMillis: Long): Flow<List<CareLog>> = dao.careInRange(childId, fromMillis, toMillis)
    fun latestMilk(childId: Long): Flow<CareLog?> = dao.latestMilk(childId)
    fun recentMilk(childId: Long, limit: Int = 30): Flow<List<CareLog>> = dao.recentMilk(childId, limit)

    suspend fun saveCare(
        log: CareLog,
        solidStructureEdited: Boolean = true,
        expectedSolidRevisedAt: Long? = null,
        baseFieldsEdited: Boolean = true,
        expectedBaseUpdatedAt: Long? = null,
    ): Long {
        val now = System.currentTimeMillis()
        val isEdit = log.id != 0L
        val id = db.withTransaction {
            val existing = if (isEdit) dao.careById(log.id) else null
            val targetSyncId = log.syncId.ifBlank { existing?.syncId ?: "" }
            val careTomb = if (targetSyncId.isNotBlank()) dao.tombstone(SyncTombstone.CARE, targetSyncId) else null
            val existingEffectiveTs = existing?.let { maxOf(it.updatedAt, it.solidDetails?.revisedAt ?: 0L) } ?: 0L
            if (isEdit && (existing == null || (careTomb != null && careTomb.deletedAt >= existingEffectiveTs))) {
                return@withTransaction -1L
            }
            if (existing != null && careEditConflicts(existing, log, baseFieldsEdited, expectedBaseUpdatedAt)) {
                return@withTransaction SAVE_CARE_CONFLICT
            }
            val normalizedSolidDetails = if (log.kind == CareKind.SOLID) {
                val incoming = log.solidDetails
                val prev = existing?.solidDetails
                if (isEdit && !solidStructureEdited) {
                    // 仅修改时间或备注时，完整保留数据库最新结构化食材/反应，绝不因旧草稿抹掉同步新写入的观察记录
                    prev
                } else {
                    if (isEdit && expectedSolidRevisedAt != null) {
                        val storedRev = prev?.revisedAt ?: NO_SOLID_REVISION
                        if (storedRev != expectedSolidRevisedAt && !SolidFoodCodec.contentEquals(incoming, prev)) {
                            return@withTransaction SAVE_CARE_CONFLICT
                        }
                    }
                    when {
                        incoming != null -> {
                            val sanitized = SolidFoodCodec.sanitize(incoming)
                            val changed = !SolidFoodCodec.contentEquals(sanitized, prev)
                            val effectiveRev = when {
                                changed -> maxOf(now, (prev?.revisedAt ?: 0L) + 1L)
                                prev != null && prev.revisedAt > 0L -> prev.revisedAt
                                sanitized.revisedAt > 0L -> sanitized.revisedAt
                                else -> now
                            }
                            sanitized.copy(revisedAt = effectiveRev)
                        }
                        // 仅当用户显式修改结构并清空时，才写入带更高 revisedAt 的空结构墓碑防旧结构复活
                        prev != null -> SolidDetails(items = emptyList(), reaction = null, revisedAt = maxOf(now, prev.revisedAt + 1L))
                        else -> null
                    }
                }
            } else {
                null
            }
            // 若本次仅修改结构化食材/反应而未动基础字段（时间/备注），完整保留数据库最新基础字段与 updatedAt
            val baseLog = if (isEdit && existing != null && !baseFieldsEdited) {
                existing
            } else {
                log.copy(updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L))
            }
            val stamped = baseLog.copy(
                solidDetails = normalizedSolidDetails,
                syncId = newSyncId(targetSyncId),
            )
            val saved = dao.upsertCare(stamped).let { if (it == -1L) stamped.id else it }
            dao.clearTombstone(SyncTombstone.CARE, stamped.syncId)
            saved
        }
        if (id > 0L) notifyMutated()
        return id
    }

    /** 仅当数据库中该睡眠记录仍在进行中（end == null）时结束计时，避免覆盖同步已更新或已删除的记录 */
    suspend fun stopActiveSleepTimer(logId: Long, endMillis: Long = System.currentTimeMillis()): CareLog? {
        val now = System.currentTimeMillis()
        val updated = db.withTransaction {
            val stored = dao.careById(logId) ?: return@withTransaction null
            if (stored.kind != CareKind.SLEEP || stored.end != null) return@withTransaction null
            val targetSyncId = stored.syncId
            val careTomb = if (targetSyncId.isNotBlank()) dao.tombstone(SyncTombstone.CARE, targetSyncId) else null
            if (careTomb != null && careTomb.deletedAt >= stored.updatedAt) {
                return@withTransaction null
            }
            val finished = stored.copy(
                end = maxOf(endMillis, stored.start),
                syncId = newSyncId(targetSyncId),
                updatedAt = maxOf(now, stored.updatedAt + 1L),
            )
            dao.upsertCare(finished)
            finished
        }
        if (updated != null) notifyMutated()
        return updated
    }

    suspend fun deleteCare(log: CareLog) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val stored = if (log.id > 0L) dao.careById(log.id) else null
            val syncKey = log.syncId.ifBlank { stored?.syncId ?: "" }
            if (syncKey.isNotBlank()) {
                val tombAt = maxOf(
                    now,
                    maxOf(log.updatedAt, stored?.updatedAt ?: 0L) + 1L,
                    maxOf(log.solidDetails?.revisedAt ?: 0L, stored?.solidDetails?.revisedAt ?: 0L) + 1L,
                )
                dao.putTombstone(SyncTombstone(SyncTombstone.CARE, syncKey, tombAt))
            }
            dao.deleteCare(stored ?: log)
        }
        notifyMutated()
    }

    // ---- 体检就医 & 生病发烧时间线 ----
    fun medical(childId: Long): Flow<List<MedicalRecord>> = dao.medical(childId)

    fun medicalWithPhotos(childId: Long): Flow<List<Pair<MedicalRecord, List<Photo>>>> =
        combine(dao.medical(childId), dao.photosOfChildMedical(childId)) { records, photos ->
            val byOwner = photos.groupBy { it.ownerId }
            records.map { it to (byOwner[it.id] ?: emptyList()) }
        }

    suspend fun saveMedical(record: MedicalRecord, photoPaths: List<String>): Boolean =
        saveCheckupWithGrowth(
            record = record,
            photoPaths = photoPaths,
            weightKg = null,
            heightCm = null,
            headCm = null,
            growthLinkMode = CheckupGrowthLinkMode.None,
        )

    /**
     * 儿保体检 × 生长曲线原子保存通道：
     * 在同一 Room 事务内保存体检记录、照片引用以及可选的关联生长测量记录（新建或更新已有），
     * 并在事务提交后只触发一次云同步变更通知。删除体检时绝不连带删除独立的生长测量。
     */
    suspend fun saveCheckupWithGrowth(
        record: MedicalRecord,
        photoPaths: List<String>,
        weightKg: Double?,
        heightCm: Double?,
        headCm: Double?,
        growthLinkMode: CheckupGrowthLinkMode,
        originalPhotoPaths: List<String>? = null,
    ): Boolean {
        val now = System.currentTimeMillis()
        val isEdit = record.id != 0L
        val safeW = weightKg?.takeIf { it.isFinite() && it > 0.0 }
        val safeH = heightCm?.takeIf { it.isFinite() && it > 0.0 }
        val safeHc = headCm?.takeIf { it.isFinite() && it > 0.0 }
        val hasAnyMetric = safeW != null || safeH != null || safeHc != null
        var unreferencedPhotos: List<String> = emptyList()
        val saved = db.withTransaction {
            val existing = if (isEdit) dao.medicalById(record.id) else null
            val targetSyncId = record.syncId.ifBlank { existing?.syncId ?: "" }
            val medicalTomb = if (targetSyncId.isNotBlank()) dao.tombstone(SyncTombstone.MEDICAL, targetSyncId) else null
            if (isEdit && (existing == null || medicalTomb != null)) return@withTransaction false
            val oldPhotos = if (isEdit) dao.photosOf(Photo.MEDICAL, record.id) else emptyList()
            val writeTime = checkupWriteTime(record, existing, oldPhotos, originalPhotoPaths, now)
                ?: return@withTransaction false

            var resolvedGrowthSyncId: String? = if (record.kind == MedicalRecord.CHECKUP) {
                record.linkedGrowthSyncId
            } else {
                null
            }
            if (record.kind == MedicalRecord.CHECKUP && hasAnyMetric) {
                when (growthLinkMode) {
                    CheckupGrowthLinkMode.None -> Unit
                    CheckupGrowthLinkMode.CreateNew -> {
                        val gSyncId = UUID.randomUUID().toString()
                        val growthNote = record.title.trim().ifBlank { "儿保体检" }
                        dao.upsertGrowth(
                            GrowthRecord(
                                childId = record.childId,
                                day = record.day,
                                weightKg = safeW,
                                heightCm = safeH,
                                headCm = safeHc,
                                note = growthNote,
                                syncId = gSyncId,
                                updatedAt = now,
                            )
                        )
                        dao.clearTombstone(SyncTombstone.GROWTH, gSyncId)
                        resolvedGrowthSyncId = gSyncId
                    }
                    is CheckupGrowthLinkMode.UpdateExisting -> {
                        val existingGrowth = dao.growthBySyncId(record.childId, growthLinkMode.targetGrowthSyncId)
                        val isOwnExistingLinkWithDateEdit = existing != null &&
                            !existing.linkedGrowthSyncId.isNullOrBlank() &&
                            existing.linkedGrowthSyncId == existingGrowth?.syncId &&
                            record.day != existing.day
                        val targetStillValidOnDay = existingGrowth != null &&
                            dao.tombstone(SyncTombstone.GROWTH, existingGrowth.syncId) == null &&
                            (existingGrowth.day == record.day || isOwnExistingLinkWithDateEdit)
                        if (targetStillValidOnDay) {
                            val merged = growthLinkMode.merge(existingGrowth, safeW, safeH, safeHc)
                                ?: return@withTransaction false
                            if (merged != existingGrowth || existingGrowth.day != record.day) {
                                dao.upsertGrowth(
                                    merged.copy(day = record.day, updatedAt = maxOf(now, existingGrowth.updatedAt + 1L))
                                )
                            }
                            resolvedGrowthSyncId = existingGrowth.syncId
                        } else {
                            if (growthLinkMode.original != null) return@withTransaction false
                            // 原关联生长记录已被删除，按不复活墓碑原则新建一条并重新关联
                            val gSyncId = UUID.randomUUID().toString()
                            dao.upsertGrowth(
                                GrowthRecord(
                                    childId = record.childId,
                                    day = record.day,
                                    weightKg = safeW,
                                    heightCm = safeH,
                                    headCm = safeHc,
                                    note = record.title.trim().ifBlank { "儿保体检" },
                                    syncId = gSyncId,
                                    updatedAt = now,
                                )
                            )
                            dao.clearTombstone(SyncTombstone.GROWTH, gSyncId)
                            resolvedGrowthSyncId = gSyncId
                        }
                    }
                }
            }

            val addingMedForFirstTime = isEdit &&
                existing?.illnessDetails?.medName.isNullOrBlank() &&
                !record.illnessDetails?.medName.isNullOrBlank()
            val (recSid, recLabel, recUpdatedAt) = if (!isEdit || addingMedForFirstTime) {
                val (sid, lbl) = resolveMemberAttribution()
                if (sid != null || lbl.isNotBlank()) {
                    Triple(sid, lbl, maxOf(now, (existing?.recordedByUpdatedAt ?: 0L) + 1L))
                } else {
                    Triple(
                        existing?.recordedBySyncId,
                        existing?.recordedBySnapshot ?: "",
                        existing?.recordedByUpdatedAt ?: 0L,
                    )
                }
            } else {
                Triple(
                    existing?.recordedBySyncId,
                    existing?.recordedBySnapshot ?: "",
                    existing?.recordedByUpdatedAt ?: 0L,
                )
            }
            val normalizedIllness = record.illnessDetails?.let { raw ->
                val clean = IllnessCodec.sanitize(raw)
                val prevRev = existing?.illnessDetails?.revisedAt ?: 0L
                clean.copy(
                    revisedAt = maxOf(now, prevRev + 1L),
                    recordedBySyncId = recSid,
                    recordedBySnapshot = recLabel,
                )
            }
            val stamped = record.copy(
                illnessDetails = normalizedIllness,
                linkedGrowthSyncId = resolvedGrowthSyncId,
                syncId = newSyncId(targetSyncId),
                updatedAt = writeTime,
                recordedBySyncId = recSid,
                recordedBySnapshot = recLabel,
                recordedByUpdatedAt = recUpdatedAt,
            )
            val id = dao.upsertMedical(stamped).let { if (it == -1L) stamped.id else it }
            dao.clearTombstone(SyncTombstone.MEDICAL, stamped.syncId)
            dao.deletePhotosOf(Photo.MEDICAL, id)
            if (photoPaths.isNotEmpty()) {
                dao.insertPhotos(photoPaths.mapIndexed { idx, p ->
                    Photo(ownerType = Photo.MEDICAL, ownerId = id, path = p, sort = idx)
                })
            }
            val keep = photoPaths.toSet()
            unreferencedPhotos = oldPhotos.map { it.path }.distinct().filter { p ->
                p !in keep && dao.photoReferenceCount(p) == 0 && dao.avatarReferenceCount(p) == 0
            }
            true
        }
        if (!saved) return false
        unreferencedPhotos.forEach { photoStore.delete(it) }
        notifyMutated()
        return true
    }

    /**
     * 病程/发烧事件专用保存通道：
     * 1. 在事务内严格校验 eventTime <= now（杜绝未来事件进入首页交接条）；
     * 2. 编辑时校验 syncId / updatedAt / illnessDetails.revisedAt 乐观锁，若已被家人同步修改则返回 SAVE_CONFLICT，避免旧草稿静默覆盖；
     * 3. 完整保留该行已关联的 Photo.MEDICAL 照片（如旧版 v3.8 附加的化验单），绝不误删。
     */
    suspend fun saveIllnessMedical(
        record: MedicalRecord,
        expectedSyncId: String? = null,
        expectedUpdatedAt: Long? = null,
        expectedRevisedAt: Long? = null,
    ): Int {
        val now = System.currentTimeMillis()
        val rawDetails = record.illnessDetails?.let(IllnessCodec::sanitize) ?: return SAVE_INVALID
        if (!rawDetails.hasAnyData() || rawDetails.eventTime > now) return SAVE_FUTURE_TIME
        val isEdit = record.id != 0L
        val code = db.withTransaction {
            val existing = if (isEdit) dao.medicalById(record.id) else null
            val targetSyncId = record.syncId.ifBlank { existing?.syncId ?: "" }
            if (isEdit) {
                if (existing == null || existing.childId != record.childId) return@withTransaction SAVE_DELETED
                val medicalTomb = if (targetSyncId.isNotBlank()) dao.tombstone(SyncTombstone.MEDICAL, targetSyncId) else null
                if (medicalTomb != null) {
                    return@withTransaction SAVE_DELETED
                }
                val currentRev = existing.illnessDetails?.revisedAt ?: NO_SOLID_REVISION
                if ((expectedSyncId != null && existing.syncId != expectedSyncId) ||
                    (expectedUpdatedAt != null && existing.updatedAt != expectedUpdatedAt) ||
                    (expectedRevisedAt != null && currentRev != expectedRevisedAt)
                ) {
                    return@withTransaction SAVE_CONFLICT
                }
            }
            val prevRev = existing?.illnessDetails?.revisedAt ?: 0L
            val nextRev = maxOf(now, prevRev + 1L)
            val (recSid, recLabel, recUpdatedAt) = if (!isEdit) {
                val (sid, lbl) = resolveMemberAttribution()
                Triple(sid, lbl, if (sid != null || lbl.isNotBlank()) now else 0L)
            } else {
                Triple(
                    existing?.recordedBySyncId,
                    existing?.recordedBySnapshot ?: "",
                    existing?.recordedByUpdatedAt ?: 0L,
                )
            }
            val prevIllness = existing?.illnessDetails
            val nextDetails = rawDetails.let { d ->
                if (d.medName.isNullOrBlank()) {
                    d.copy(
                        revisedAt = nextRev,
                        recordedBySyncId = recSid,
                        recordedBySnapshot = recLabel,
                        medRecordedBySyncId = null,
                        medRecordedBySnapshot = "",
                        hasMedAttribution = false,
                    )
                } else if (!isEdit || prevIllness?.medName != d.medName || prevIllness?.medDose != d.medDose) {
                    val (medSid, medLbl) = resolveMemberAttribution()
                    d.copy(
                        revisedAt = nextRev,
                        recordedBySyncId = recSid,
                        recordedBySnapshot = recLabel,
                        medRecordedBySyncId = medSid,
                        medRecordedBySnapshot = medLbl,
                        hasMedAttribution = true,
                    )
                } else {
                    d.copy(
                        revisedAt = nextRev,
                        recordedBySyncId = recSid,
                        recordedBySnapshot = recLabel,
                        medRecordedBySyncId = prevIllness.medRecordedBySyncId,
                        medRecordedBySnapshot = prevIllness.medRecordedBySnapshot,
                        hasMedAttribution = prevIllness.hasMedAttribution,
                    )
                }
            }
            val stamped = record.copy(
                kind = MedicalRecord.ILLNESS,
                illnessDetails = nextDetails,
                syncId = newSyncId(targetSyncId),
                updatedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L),
                recordedBySyncId = recSid,
                recordedBySnapshot = recLabel,
                recordedByUpdatedAt = recUpdatedAt,
            )
            dao.upsertMedical(stamped)
            dao.clearTombstone(SyncTombstone.MEDICAL, stamped.syncId)
            SAVE_OK
        }
        if (code == SAVE_OK) notifyMutated()
        return code
    }

    suspend fun deleteMedical(recordId: Long) {
        val now = System.currentTimeMillis()
        var unreferencedPhotos: List<String> = emptyList()
        db.withTransaction {
            val existing = dao.medicalById(recordId)
            val photos = dao.photosOf(Photo.MEDICAL, recordId)
            if (existing != null && existing.syncId.isNotBlank()) {
                val stampAt = maxOf(now, existing.updatedAt + 1L, (existing.illnessDetails?.revisedAt ?: 0L) + 1L)
                dao.putTombstone(SyncTombstone(SyncTombstone.MEDICAL, existing.syncId, stampAt))
            }
            dao.deletePhotosOf(Photo.MEDICAL, recordId)
            dao.deleteMedical(recordId)
            unreferencedPhotos = photos.map { it.path }.distinct().filter { isMediaPathUnreferenced(it) }
        }
        unreferencedPhotos.forEach { photoStore.delete(it) }
        if (unreferencedPhotos.isNotEmpty()) prefs.markMediaDeletedForGc()
        notifyMutated()
    }

    // ---- 20 颗乳牙萌出记录 ----
    fun teeth(childId: Long): Flow<List<ToothRecord>> = dao.teeth(childId)

    suspend fun saveTooth(
        childId: Long,
        toothKey: String,
        eruptedDay: Long,
        note: String = "",
        alsoCreateDiary: Boolean = false,
        expectedUpdatedAt: Long? = null,
    ): Int {
        val def = ToothCatalog.byKey(toothKey) ?: return SAVE_INVALID
        val todayEpochDay = java.time.LocalDate.now().toEpochDay()
        if (eruptedDay > todayEpochDay) return SAVE_FUTURE_TIME
        val now = System.currentTimeMillis()
        val code = db.withTransaction {
            val child = dao.childById(childId) ?: return@withTransaction SAVE_DELETED
            if (eruptedDay < child.birthDay) return@withTransaction SAVE_INVALID
            val cKey = childSyncKey(childId)
            val existing = dao.toothByKey(childId, def.key)
            // 编辑既有乳牙时校验版本号：若期间已被家人同步删除或修改，返回冲突而非静默复活
            if (expectedUpdatedAt != null) {
                if (existing == null || existing.updatedAt != expectedUpdatedAt) {
                    return@withTransaction SAVE_CONFLICT
                }
            }
            val tomb = dao.tombstone(SyncTombstone.TOOTH, "$cKey:${def.key}")
            val writeTs = maxOf(now, (existing?.updatedAt ?: 0L) + 1L, (tomb?.deletedAt ?: 0L) + 1L)
            val existingCount = dao.allTeeth().count { it.childId == childId }
            val record = ToothRecord(
                id = existing?.id ?: 0L,
                childId = childId,
                toothKey = def.key,
                eruptedDay = eruptedDay,
                note = note.trim(),
                syncId = newSyncId(existing?.syncId ?: "$cKey:${def.key}"),
                updatedAt = writeTs,
            )
            dao.upsertTooth(record)
            dao.clearTombstone(SyncTombstone.TOOTH, "$cKey:${def.key}")

            if (alsoCreateDiary && existing == null) {
                val isFirstTooth = existingCount == 0
                val eruptedDate = java.time.LocalDate.ofEpochDay(eruptedDay)
                val ageText = Formatters.ageText(child.birthDay, eruptedDate)
                val diaryTime = eruptedDate
                    .atTime(java.time.LocalTime.now())
                    .atZone(java.time.ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
                    .coerceAtMost(now)
                val diaryContent = buildString {
                    append("${child.name}（$ageText）萌出了「${def.fullName}」！")
                    if (note.isNotBlank()) append("\n${note.trim()}")
                }
                val diarySyncId = UUID.randomUUID().toString()
                val (toothAuthorSid, toothAuthorLabel) = resolveMemberAttribution()
                dao.upsertDiary(
                    DiaryEntry(
                        childId = childId,
                        time = diaryTime,
                        createdAt = diaryTime,
                        title = if (isFirstTooth) "长出第一颗小乳牙啦" else "又长出一颗新乳牙（${def.shortName}）",
                        content = diaryContent,
                        milestone = if (isFirstTooth) "第一颗乳牙" else "萌出新乳牙",
                        syncId = diarySyncId,
                        updatedAt = now,
                        authorMemberSyncId = toothAuthorSid,
                        authorLabelSnapshot = toothAuthorLabel,
                        authorUpdatedAt = if (toothAuthorSid != null || toothAuthorLabel.isNotBlank()) now else 0L,
                    )
                )
                dao.clearTombstone(SyncTombstone.DIARY, diarySyncId)
            }
            SAVE_OK
        }
        if (code == SAVE_OK) notifyMutated()
        return code
    }

    suspend fun deleteTooth(childId: Long, toothKey: String) {
        val cleanKey = toothKey.trim()
        if (cleanKey.isEmpty()) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            val cKey = childSyncKey(childId)
            val existing = dao.toothByKey(childId, cleanKey)
            val tombAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L)
            dao.putTombstone(SyncTombstone(SyncTombstone.TOOTH, "$cKey:$cleanKey", tombAt))
            dao.deleteTooth(childId, cleanKey)
        }
        notifyMutated()
    }

    // ---- 儿保待问医生问题（跨手机云同步） ----
    fun checkupQuestions(childId: Long): Flow<List<CheckupQuestionEntity>> =
        dao.checkupQuestions(childId)

    /** 一次性幂等迁移旧版 AppPrefs 中的待问问题到 Room，使用固定早期 updatedAt 防止覆盖另一台已勾选状态 */
    suspend fun migrateLegacyCheckupQuestionsIfNeeded() {
        if (prefs.isCheckupQuestionsMigratedToDb()) return
        val children = dao.childrenNow()
        var insertedAny = false
        var hadParseFailure = false
        db.withTransaction {
            for (child in children) {
                val keys = buildList {
                    if (child.syncId.isNotBlank()) add(child.syncId)
                    add("id_${child.id}")
                }.distinct()
                val seenIds = mutableSetOf<String>()
                var orderIdx = 0L
                for (key in keys) {
                    val parsed = prefs.readLegacyCheckupQuestionsStrict(key)
                    if (parsed == null) {
                        hadParseFailure = true
                        continue
                    }
                    for ((rawIdx, legacy) in parsed.withIndex()) {
                        val cleanText = legacy.text.trim()
                        if (cleanText.isEmpty()) continue
                        val sid = legacy.id.trim().ifBlank {
                            val childKey = child.syncId.ifBlank { "id_${child.id}" }
                            UUID.nameUUIDFromBytes("legacy-q:$childKey:$key:$rawIdx:$cleanText".toByteArray(Charsets.UTF_8)).toString()
                        }
                        if (!seenIds.add(sid)) continue
                        if (dao.checkupQuestionBySyncId(sid) != null) continue
                        if (dao.tombstone(SyncTombstone.CHECKUP_QUESTION, sid) != null) continue
                        dao.upsertCheckupQuestion(
                            CheckupQuestionEntity(
                                childId = child.id,
                                syncId = sid,
                                text = cleanText,
                                checked = legacy.checked,
                                createdAt = 1_000L + orderIdx,
                                updatedAt = 1_000L,
                            )
                        )
                        orderIdx++
                        insertedAny = true
                    }
                }
            }
        }
        if (!hadParseFailure) {
            prefs.markCheckupQuestionsMigratedToDb()
        }
        if (insertedAny) notifyMutated()
    }

    suspend fun addCheckupQuestion(childId: Long, rawText: String): Boolean {
        val clean = rawText.trim()
        if (clean.isEmpty()) return false
        val now = System.currentTimeMillis()
        val added = db.withTransaction {
            val existing = dao.checkupQuestionsOfChildNow(childId)
            if (existing.size >= AppPrefs.MAX_CHECKUP_QUESTIONS) return@withTransaction false
            val sid = UUID.randomUUID().toString()
            val (askedSid, askedLabel) = resolveMemberAttribution()
            dao.upsertCheckupQuestion(
                CheckupQuestionEntity(
                    childId = childId,
                    syncId = sid,
                    text = clean,
                    checked = false,
                    createdAt = now,
                    updatedAt = now,
                    askedBySyncId = askedSid,
                    askedBySnapshot = askedLabel,
                    askedByUpdatedAt = if (askedSid != null || askedLabel.isNotBlank()) now else 0L,
                )
            )
            dao.clearTombstone(SyncTombstone.CHECKUP_QUESTION, sid)
            true
        }
        if (added) notifyMutated()
        return added
    }

    suspend fun setCheckupQuestionChecked(syncId: String, checked: Boolean) {
        val now = System.currentTimeMillis()
        val updated = db.withTransaction {
            val cur = dao.checkupQuestionBySyncId(syncId) ?: return@withTransaction false
            if (cur.checked == checked) return@withTransaction false
            dao.upsertCheckupQuestion(
                cur.copy(
                    checked = checked,
                    updatedAt = maxOf(now, cur.updatedAt + 1L),
                )
            )
            true
        }
        if (updated) notifyMutated()
    }

    suspend fun deleteCheckupQuestion(syncId: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val cur = dao.checkupQuestionBySyncId(syncId)
            val tombAt = maxOf(now, cur?.updatedAt ?: 0L)
            dao.putTombstone(SyncTombstone(SyncTombstone.CHECKUP_QUESTION, syncId, tombAt))
            dao.deleteCheckupQuestionBySyncId(syncId)
        }
        notifyMutated()
    }

    suspend fun clearCheckedQuestions(childId: Long) {
        val now = System.currentTimeMillis()
        val removed = db.withTransaction {
            val checkedItems = dao.checkupQuestionsOfChildNow(childId).filter { it.checked }
            if (checkedItems.isEmpty()) return@withTransaction false
            for (item in checkedItems) {
                val tombAt = maxOf(now, item.updatedAt)
                dao.putTombstone(SyncTombstone(SyncTombstone.CHECKUP_QUESTION, item.syncId, tombAt))
                dao.deleteCheckupQuestionBySyncId(item.syncId)
            }
            true
        }
        if (removed) notifyMutated()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun <T> forActiveChild(block: (Child) -> Flow<T>, empty: T): Flow<T> =
        activeChild.flatMapLatest { child -> if (child == null) flowOf(empty) else block(child) }

    companion object {
        internal fun careEditConflicts(
            stored: CareLog,
            draft: CareLog,
            baseFieldsEdited: Boolean,
            expectedBaseUpdatedAt: Long?,
        ): Boolean =
            stored.childId != draft.childId || stored.syncId != draft.syncId ||
                (baseFieldsEdited && stored.updatedAt != (expectedBaseUpdatedAt ?: draft.updatedAt))

        // 病历与照片分别订阅，可能短暂来自不同版本，保存前同时核对。
        internal fun checkupWriteTime(
            draft: MedicalRecord,
            stored: MedicalRecord?,
            storedPhotos: List<Photo>,
            originalPhotoPaths: List<String>?,
            now: Long,
        ): Long? {
            if (draft.id == 0L) return now
            if (stored == null || stored.childId != draft.childId || stored.syncId != draft.syncId ||
                stored.updatedAt != draft.updatedAt ||
                (originalPhotoPaths != null && storedPhotos.map { it.path } != originalPhotoPaths)
            ) return null
            return maxOf(now, stored.updatedAt + 1L)
        }

        internal fun hasDiaryText(entry: DiaryEntry) =
            entry.title.isNotBlank() || entry.content.isNotBlank() || !entry.milestone.isNullOrBlank()

        internal fun mergeDiaryText(base: DiaryEntry, draft: DiaryEntry, current: DiaryEntry): DiaryEntry? {
            // 编辑器会 trim，未改字段保留数据库原文，同字段冲突则保留草稿。
            fun merge(old: String, edited: String, latest: String): String? = when {
                edited.trim() == old.trim() -> latest
                latest.trim() == old.trim() || latest.trim() == edited.trim() -> edited
                else -> null
            }
            return draft.copy(
                title = merge(base.title, draft.title, current.title) ?: return null,
                content = merge(base.content, draft.content, current.content) ?: return null,
                milestone = (merge(base.milestone.orEmpty(), draft.milestone.orEmpty(), current.milestone.orEmpty())
                    ?: return null).ifEmpty { null },
            )
        }

        const val SAVE_CARE_CONFLICT: Long = -2L
        const val NO_SOLID_REVISION: Long = -1L
        const val SAVE_OK: Int = 1
        const val SAVE_DELETED: Int = 0
        const val SAVE_INVALID: Int = -1
        const val SAVE_CONFLICT: Int = -2
        const val SAVE_FUTURE_TIME: Int = -3

        internal fun retainDiaryPhotos(current: List<Photo>, removed: Set<Photo>): List<Photo>? {
            if (removed.isEmpty()) return current
            // 同一路径可能有多个历史引用。同步后无法确认原行时拒绝误删。
            val keys = removed.map { it.id to it.path }.toSet()
            val retained = current.filterNot { (it.id to it.path) in keys }
            if (removed.any { old -> current.none { it.id == old.id && it.path == old.path } &&
                    retained.any { it.path == old.path } }) return null
            return retained
        }

        fun mergeEditedPhotoPaths(
            currentDbPaths: List<String>,
            addedPhotoPaths: List<String>,
            removedPhotoPaths: Set<String>,
        ): List<String> {
            val result = currentDbPaths.filterTo(mutableListOf()) { it.isNotBlank() && it !in removedPhotoPaths }
            val seen = result.toMutableSet()
            addedPhotoPaths.filterTo(result) { it.isNotBlank() && it !in removedPhotoPaths && seen.add(it) }
            return result
        }

        /**
         * 解析日记保存时的 (createdAt, createdAtUpdatedAt)：
         * - 新建日记：采用提交的正值时间（兜底 now），createdAtUpdatedAt = 0；
         * - 编辑日记且未主动改日期：始终以事务内数据库最新 createdAt 与 createdAtUpdatedAt 为准，
         *   避免编辑正文期间并发同步过来的日期修改被旧编辑器快照覆写；
         * - 编辑日记且用户主动改日期：采纳新 createdAt 并推进 createdAtUpdatedAt（用于双机字段级 LWW 合并）。
         */
        fun resolveDiaryCreatedAtOnSave(
            isEdit: Boolean,
            submittedCreatedAt: Long,
            submittedTime: Long,
            existingCreatedAt: Long?,
            existingCreatedAtUpdatedAt: Long,
            createdAtExplicitlyChanged: Boolean,
            now: Long,
        ): Pair<Long, Long> {
            val submitted = submittedCreatedAt.takeIf { it > 0L } ?: submittedTime.takeIf { it > 0L }
            return when {
                !isEdit -> (submitted ?: now) to 0L
                createdAtExplicitlyChanged -> (submitted ?: existingCreatedAt ?: now) to maxOf(now, existingCreatedAtUpdatedAt + 1L)
                existingCreatedAt != null -> existingCreatedAt to existingCreatedAtUpdatedAt
                else -> (submitted ?: now) to existingCreatedAtUpdatedAt
            }
        }
    }
}
