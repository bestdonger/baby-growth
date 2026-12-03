package com.family.babygrowth.data

import androidx.room.withTransaction
import com.family.babygrowth.data.db.AppDatabase
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.ChildVaccineOption
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.SyncTombstone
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
class BabyRepository(
    private val db: AppDatabase,
    private val prefs: AppPrefs,
    private val photoStore: PhotoStore,
) {
    private val dao = db.dao()
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 本地发生写操作时发出事件，驱动自动云同步防抖触发 */
    private val _localMutations = MutableSharedFlow<Long>(extraBufferCapacity = 16)
    val localMutations: SharedFlow<Long> = _localMutations.asSharedFlow()

    private fun notifyMutated() {
        _localMutations.tryEmit(System.currentTimeMillis())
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
            if (!isNew && (existing == null || (targetSyncId.isNotBlank() && dao.tombstone(SyncTombstone.CHILD, targetSyncId) != null))) {
                return@withTransaction -1L
            }
            val stamped = child.copy(
                syncId = newSyncId(targetSyncId),
                updatedAt = now,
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

    suspend fun updateChildAvatar(child: Child, newAvatarPath: String?) {
        val oldPath = child.avatarPath
        val stamped = child.copy(
            avatarPath = newAvatarPath,
            syncId = newSyncId(child.syncId),
            updatedAt = System.currentTimeMillis(),
        )
        dao.upsertChild(stamped)
        if (oldPath != null && oldPath != newAvatarPath) {
            photoStore.delete(oldPath)
        }
        notifyMutated()
    }

    suspend fun deleteChild(childId: Long) {
        val now = System.currentTimeMillis()
        val target = dao.childById(childId)
        val photos = dao.photosOfChild(childId)
        db.withTransaction {
            if (target != null && target.syncId.isNotBlank()) {
                dao.putTombstone(SyncTombstone(SyncTombstone.CHILD, target.syncId, now))
            }
            dao.deletePhotos(photos)
            dao.deleteChild(childId)
        }
        photos.forEach { photoStore.delete(it.path) }
        target?.avatarPath?.let { photoStore.delete(it) }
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
        combine(dao.vaccinations(childId), dao.photosOfType(Photo.VACCINE)) { recs, photos ->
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
        val now = System.currentTimeMillis()
        var oldPhotos: List<Photo> = emptyList()
        db.withTransaction {
            val existing = dao.vaccinationByKey(childId, doseKey)
            oldPhotos = if (existing != null) dao.photosOf(Photo.VACCINE, existing.id) else emptyList()
            val cKey = childSyncKey(childId)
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
                updatedAt = now,
            )
            val savedId = dao.upsertVaccination(record).let { if (it == -1L) record.id else it }
            dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
            dao.deletePhotosOf(Photo.VACCINE, savedId)
            if (photoPaths.isNotEmpty()) {
                dao.insertPhotos(photoPaths.mapIndexed { idx, p ->
                    Photo(ownerType = Photo.VACCINE, ownerId = savedId, path = p, sort = idx)
                })
            }
        }
        val keep = photoPaths.toSet()
        oldPhotos.filter { it.path !in keep }.forEach { photoStore.delete(it.path) }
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
                        updatedAt = now,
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
        val existing = dao.vaccinationByKey(childId, doseKey)
        db.withTransaction {
            val cKey = childSyncKey(childId)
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
                    updatedAt = now,
                )
            )
            dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
        }
        notifyMutated()
    }

    suspend fun skipDose(childId: Long, doseKey: String, note: String = "") {
        val now = System.currentTimeMillis()
        val existing = dao.vaccinationByKey(childId, doseKey)
        db.withTransaction {
            val cKey = childSyncKey(childId)
            dao.upsertVaccination(
                VaccinationRecord(
                    id = existing?.id ?: 0,
                    childId = childId,
                    doseKey = doseKey,
                    status = VaccinationRecord.SKIPPED,
                    note = note.trim(),
                    syncId = newSyncId(existing?.syncId ?: ""),
                    updatedAt = now,
                )
            )
            dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey")
        }
        notifyMutated()
    }

    suspend fun restoreVaccination(prev: VaccinationRecord, photoPaths: List<String>) {
        val now = System.currentTimeMillis()
        val current = dao.vaccinationByKey(prev.childId, prev.doseKey)
        val currentPhotos = if (current != null) dao.photosOf(Photo.VACCINE, current.id) else emptyList()
        db.withTransaction {
            val cKey = childSyncKey(prev.childId)
            val restored = prev.copy(
                id = current?.id ?: prev.id,
                syncId = newSyncId(prev.syncId.ifBlank { current?.syncId ?: "" }),
                updatedAt = now,
            )
            val savedId = dao.upsertVaccination(restored).let { if (it == -1L) restored.id else it }
            dao.clearTombstone(SyncTombstone.VACCINATION, "$cKey:${prev.doseKey}")
            dao.deletePhotosOf(Photo.VACCINE, savedId)
            if (photoPaths.isNotEmpty()) {
                dao.insertPhotos(photoPaths.mapIndexed { idx, p ->
                    Photo(ownerType = Photo.VACCINE, ownerId = savedId, path = p, sort = idx)
                })
            }
        }
        val keep = photoPaths.toSet()
        currentPhotos.filter { it.path !in keep }.forEach { photoStore.delete(it.path) }
        notifyMutated()
    }

    suspend fun resetDose(childId: Long, doseKey: String) {
        val now = System.currentTimeMillis()
        val existing = dao.vaccinationByKey(childId, doseKey)
        val oldPhotos = if (existing != null) dao.photosOf(Photo.VACCINE, existing.id) else emptyList()
        db.withTransaction {
            val cKey = childSyncKey(childId)
            dao.putTombstone(SyncTombstone(SyncTombstone.VACCINATION, "$cKey:$doseKey", now))
            if (existing != null) dao.deletePhotosOf(Photo.VACCINE, existing.id)
            dao.deleteVaccination(childId, doseKey)
        }
        oldPhotos.forEach { photoStore.delete(it.path) }
        notifyMutated()
    }

    suspend fun setVaccineOption(childId: Long, optionKey: String, enabled: Boolean) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val cKey = childSyncKey(childId)
            if (enabled) {
                dao.addOption(ChildVaccineOption(childId, optionKey, updatedAt = now))
                dao.clearTombstone(SyncTombstone.OPTION, "$cKey:$optionKey")
            } else {
                dao.removeOption(ChildVaccineOption(childId, optionKey))
                dao.putTombstone(SyncTombstone(SyncTombstone.OPTION, "$cKey:$optionKey", now))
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
            if (isEdit && (existing == null || (targetSyncId.isNotBlank() && dao.tombstone(SyncTombstone.GROWTH, targetSyncId) != null))) {
                return@withTransaction false
            }
            val stamped = record.copy(
                syncId = newSyncId(targetSyncId),
                updatedAt = now,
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
                dao.putTombstone(SyncTombstone(SyncTombstone.GROWTH, syncKey, now))
            }
            dao.deleteGrowth(stored ?: record)
        }
        notifyMutated()
    }

    // ---- 日记与照片 ----
    fun diaryWithPhotos(childId: Long): Flow<List<Pair<DiaryEntry, List<Photo>>>> =
        combine(dao.diary(childId), dao.photosOfType(Photo.DIARY)) { entries, photos ->
            val byOwner = photos.groupBy { it.ownerId }
            entries.map { it to (byOwner[it.id] ?: emptyList()) }
        }

    suspend fun saveDiary(entry: DiaryEntry, photoPaths: List<String>): Boolean {
        val now = System.currentTimeMillis()
        val isEdit = entry.id != 0L
        var unreferencedPhotos: List<String> = emptyList()
        val saved = db.withTransaction {
            val existing = if (isEdit) dao.diaryById(entry.id) else null
            val targetSyncId = entry.syncId.ifBlank { existing?.syncId ?: "" }
            if (isEdit && (existing == null || existing.childId != entry.childId || (targetSyncId.isNotBlank() && dao.tombstone(SyncTombstone.DIARY, targetSyncId) != null))) {
                return@withTransaction false
            }
            val stamped = entry.copy(
                syncId = newSyncId(targetSyncId),
                updatedAt = now,
            )
            val oldPhotos = if (stamped.id != 0L) dao.photosOf(Photo.DIARY, stamped.id) else emptyList()
            val id = dao.upsertDiary(stamped).let { if (it == -1L) stamped.id else it }
            dao.clearTombstone(SyncTombstone.DIARY, stamped.syncId)
            dao.deletePhotosOf(Photo.DIARY, id)
            if (photoPaths.isNotEmpty()) {
                dao.insertPhotos(photoPaths.mapIndexed { idx, p ->
                    Photo(ownerType = Photo.DIARY, ownerId = id, path = p, sort = idx)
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

    suspend fun deleteUnreferencedPhotos(paths: Collection<String>) {
        val unique = paths.distinct()
        if (unique.isEmpty()) return
        val unreferenced = db.withTransaction {
            unique.filter { p ->
                dao.photoReferenceCount(p) == 0 && dao.avatarReferenceCount(p) == 0
            }
        }
        unreferenced.forEach { photoStore.delete(it) }
    }

    /** 在应用级后台协程安全清理未被引用的草稿照片，不随页面销毁而中断，也绝不误删已提交附件 */
    fun scheduleCleanupUnreferencedPhotos(paths: Collection<String>) {
        val snapshot = paths.distinct()
        if (snapshot.isEmpty()) return
        backgroundScope.launch {
            runCatching { deleteUnreferencedPhotos(snapshot) }
        }
    }

    suspend fun deleteDiary(entryId: Long) {
        val now = System.currentTimeMillis()
        val unreferencedPhotos = db.withTransaction {
            val existing = dao.diaryById(entryId)
            val photos = dao.photosOf(Photo.DIARY, entryId)
            if (existing != null && existing.syncId.isNotBlank()) {
                dao.putTombstone(SyncTombstone(SyncTombstone.DIARY, existing.syncId, now))
            }
            dao.deletePhotosOf(Photo.DIARY, entryId)
            dao.deleteDiary(entryId)
            photos.map { it.path }.distinct().filter { p ->
                dao.photoReferenceCount(p) == 0 && dao.avatarReferenceCount(p) == 0
            }
        }
        unreferencedPhotos.forEach { photoStore.delete(it) }
        notifyMutated()
    }

    // ---- 日常记录 ----
    fun careLogs(childId: Long): Flow<List<CareLog>> = dao.care(childId)
    fun careLogsByKinds(childId: Long, kinds: List<String>): Flow<List<CareLog>> = dao.careByKinds(childId, kinds)
    fun careLogsPage(
        childId: Long,
        kinds: List<String>?,
        beforeExclusive: Long?,
        limitPlusOne: Int,
    ): Flow<List<CareLog>> = when {
        kinds.isNullOrEmpty() && beforeExclusive == null -> dao.carePageLatest(childId, limitPlusOne)
        kinds.isNullOrEmpty() -> dao.carePageBefore(childId, beforeExclusive!!, limitPlusOne)
        beforeExclusive == null -> dao.carePageByKindsLatest(childId, kinds, limitPlusOne)
        else -> dao.carePageByKindsBefore(childId, kinds, beforeExclusive, limitPlusOne)
    }

    fun earliestCareStart(childId: Long, kinds: List<String>?): Flow<Long?> =
        if (kinds.isNullOrEmpty()) dao.earliestCareStart(childId)
        else dao.earliestCareStartByKinds(childId, kinds)

    fun allSolidLogs(childId: Long): Flow<List<CareLog>> = dao.allSolidLogs(childId)
    fun activeSleepLogs(childId: Long): Flow<List<CareLog>> = dao.activeSleep(childId)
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
            if (isEdit && (existing == null || (targetSyncId.isNotBlank() && dao.tombstone(SyncTombstone.CARE, targetSyncId) != null))) {
                return@withTransaction -1L
            }
            // 若用户编辑了基础字段（时间/备注），且并发同步已更新数据库基础版本，拒绝静默覆盖
            if (
                isEdit &&
                existing != null &&
                baseFieldsEdited &&
                expectedBaseUpdatedAt != null &&
                existing.updatedAt > expectedBaseUpdatedAt &&
                (existing.note != log.note || existing.start != log.start || existing.end != log.end)
            ) {
                return@withTransaction SAVE_CARE_SOLID_CONFLICT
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
                            return@withTransaction SAVE_CARE_SOLID_CONFLICT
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
                log.copy(updatedAt = now)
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
            if (targetSyncId.isNotBlank() && dao.tombstone(SyncTombstone.CARE, targetSyncId) != null) {
                return@withTransaction null
            }
            val finished = stored.copy(
                end = maxOf(endMillis, stored.start),
                syncId = newSyncId(targetSyncId),
                updatedAt = now,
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
                dao.putTombstone(SyncTombstone(SyncTombstone.CARE, syncKey, now))
            }
            dao.deleteCare(stored ?: log)
        }
        notifyMutated()
    }

    // ---- 体检就医 ----
    fun medicalWithPhotos(childId: Long): Flow<List<Pair<MedicalRecord, List<Photo>>>> =
        combine(dao.medical(childId), dao.photosOfType(Photo.MEDICAL)) { records, photos ->
            val byOwner = photos.groupBy { it.ownerId }
            records.map { it to (byOwner[it.id] ?: emptyList()) }
        }

    suspend fun saveMedical(record: MedicalRecord, photoPaths: List<String>): Boolean {
        val now = System.currentTimeMillis()
        val isEdit = record.id != 0L
        var oldPhotos: List<Photo> = emptyList()
        val saved = db.withTransaction {
            val existing = if (isEdit) dao.medicalById(record.id) else null
            val targetSyncId = record.syncId.ifBlank { existing?.syncId ?: "" }
            if (isEdit && (existing == null || existing.childId != record.childId || (targetSyncId.isNotBlank() && dao.tombstone(SyncTombstone.MEDICAL, targetSyncId) != null))) {
                return@withTransaction false
            }
            val stamped = record.copy(
                syncId = newSyncId(targetSyncId),
                updatedAt = now,
            )
            oldPhotos = if (stamped.id != 0L) dao.photosOf(Photo.MEDICAL, stamped.id) else emptyList()
            val id = dao.upsertMedical(stamped).let { if (it == -1L) stamped.id else it }
            dao.clearTombstone(SyncTombstone.MEDICAL, stamped.syncId)
            dao.deletePhotosOf(Photo.MEDICAL, id)
            if (photoPaths.isNotEmpty()) {
                dao.insertPhotos(photoPaths.mapIndexed { idx, p ->
                    Photo(ownerType = Photo.MEDICAL, ownerId = id, path = p, sort = idx)
                })
            }
            true
        }
        if (!saved) return false
        val keep = photoPaths.toSet()
        oldPhotos.filter { it.path !in keep }.forEach { photoStore.delete(it.path) }
        notifyMutated()
        return true
    }

    suspend fun deleteMedical(recordId: Long) {
        val now = System.currentTimeMillis()
        val existing = dao.medicalById(recordId)
        val photos = dao.photosOf(Photo.MEDICAL, recordId)
        db.withTransaction {
            if (existing != null && existing.syncId.isNotBlank()) {
                dao.putTombstone(SyncTombstone(SyncTombstone.MEDICAL, existing.syncId, now))
            }
            dao.deletePhotosOf(Photo.MEDICAL, recordId)
            dao.deleteMedical(recordId)
        }
        photos.forEach { photoStore.delete(it.path) }
        notifyMutated()
    }

    fun <T> forActiveChild(block: (Child) -> Flow<T>, empty: T): Flow<T> =
        activeChild.flatMapLatest { child -> if (child == null) flowOf(empty) else block(child) }

    companion object {
        const val SAVE_CARE_SOLID_CONFLICT: Long = -2L
        const val NO_SOLID_REVISION: Long = -1L
    }
}
