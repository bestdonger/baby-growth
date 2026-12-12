package com.family.babygrowth.data.sync

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.IllnessCodec
import com.family.babygrowth.data.IllnessDetails
import com.family.babygrowth.data.SolidDetails
import com.family.babygrowth.data.SolidFoodCodec
import com.family.babygrowth.data.backup.BackupPayload
import com.family.babygrowth.data.backup.CaptureKey
import com.family.babygrowth.data.backup.PendingDiaryData
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryVideo
import com.family.babygrowth.data.CaptureTime
import com.family.babygrowth.data.bestCapture
import com.family.babygrowth.data.db.CareLog
import com.family.babygrowth.data.db.CheckupQuestionEntity
import com.family.babygrowth.data.db.Child
import com.family.babygrowth.data.db.ChildVaccineOption
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.GrowthRecord
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.db.SyncTombstone
import com.family.babygrowth.data.db.ToothRecord
import com.family.babygrowth.data.db.VaccinationRecord
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// 只归并远端状态，本机数据以最终写事务内读取的版本为准。
internal class RemoteHeadMerge {
    private var records: BackupPayload? = null
    private val deletes = mutableMapOf<Pair<String, String>, SyncTombstone>()
    val state: BackupPayload?
        get() = records?.copy(tombstones = deletes.values.toList())
    var needsPublish = false
        private set
    val omittedMedia = mutableSetOf<String>()

    // 本机为重试暂留的日记不可覆盖云端删除意图；按完整墓碑重新决胜后再发布。
    fun forPublication(local: BackupPayload, incomplete: Boolean): BackupPayload {
        val remote = state ?: return local
        return if (incomplete) FamilySyncMerger.merge(local, remote).merged else local
    }

    fun add(remote: BackupPayload) {
        omittedMedia.addAll(remote.omittedPhotos)
        // 子记录和独立字段需先参与所有版本的决胜，删除只在合入事务内本机版本时应用一次。
        for (t in remote.tombstones) {
            val key = t.entityType to t.syncKey
            if (t.deletedAt > (deletes[key]?.deletedAt ?: -1L)) deletes[key] = t
        }
        val incoming = remote.copy(tombstones = emptyList())
        val previous = records
        if (previous == null) {
            records = incoming
        } else {
            val merge = FamilySyncMerger.merge(previous, incoming)
            if (merge.remoteNeedsUpdate) needsPublish = true
            records = merge.merged
        }
    }
}

data class FamilyMergeResult(
    val merged: BackupPayload,
    /** 是否需要把合并后的结果写回本机数据库 */
    val localNeedsUpdate: Boolean,
    /** 是否需要把合并后的结果上传到云端 */
    val remoteNeedsUpdate: Boolean,
)

/**
 * 多家人无冲突双向合并引擎（纯函数，完整可单测）：
 * - 不同家人并发新增的喂奶、睡眠、尿布、日记、生长、体检记录全部保留，互不覆盖；
 * - 同一条记录被多人修改时按 updatedAt 最新者胜出（Last-Write-Wins）；
 * - 删除操作通过 SyncTombstone 传播，避免已删除记录在下次同步时“复活”；
 * - 保留本机已有记录的数据库主键 ID，避免同步期间正在编辑的弹窗写错行；
 * - 同一设备内的不同宝宝（如双胞胎）永不按指纹误合并；两部手机各自建了同一位唯一宝宝时，
 *   使用确定性主 syncId（取字典序较小者）收敛并保留双向墓碑别名。
 */
object FamilySyncMerger {

    private fun childFingerprint(c: Child): String =
        "${c.name.trim().lowercase()}|${c.gender.uppercase()}|${c.birthDay}"

    private fun effectiveSyncId(syncId: String, fallback: String): String =
        syncId.ifBlank { fallback }

    private class IdAllocator(existingLocalIds: Collection<Long>) {
        private val used = existingLocalIds.filter { it > 0L }.toMutableSet()
        private var next = (used.maxOrNull() ?: 0L) + 1L

        fun keepOrAllocate(localId: Long?): Long {
            if (localId != null && localId > 0L) {
                used.add(localId)
                if (localId >= next) next = localId + 1L
                return localId
            }
            while (next in used) next++
            val allocated = next++
            used.add(allocated)
            return allocated
        }
    }

    fun merge(
        local: BackupPayload,
        remote: BackupPayload,
        nowMillis: Long = System.currentTimeMillis(),
    ): FamilyMergeResult {
        // 1. 合并删除墓碑（同 key 取最晚删除时间）
        val tombstonesMap = mutableMapOf<Pair<String, String>, Long>()
        for (t in local.tombstones + remote.tombstones) {
            val k = t.entityType to t.syncKey
            tombstonesMap[k] = maxOf(tombstonesMap[k] ?: 0L, t.deletedAt)
        }
        fun isDeleted(type: String, key: String, updatedAt: Long): Boolean =
            (tombstonesMap[type to key] ?: -1L) > updatedAt

        // 2. 合并宝宝档案：严格按 syncId 匹配，绝不未经确认按（姓名+性别+生日）指纹跨手机合并，
        // 避免同默认名双胞胎病史混档或旧别名引发已删宝宝复活。
        data class ChildGroup(
            val canonicalSyncId: String,
            val localChild: Child?,
            val remoteChild: Child?,
        )

        fun childTieBreaker(c: Child): String = Json.encodeToString(
            listOf(c.name, c.gender, c.birthDay.toString(), c.avatarPath.orEmpty())
        )

        val localBySid = linkedMapOf<String, Child>()
        for (c in local.children) {
            val sid = effectiveSyncId(c.syncId, "local-child-${c.id}")
            val prev = localBySid[sid]
            if (prev == null || isStrictlyPreferred(c, prev, { it.updatedAt }, ::childTieBreaker)) {
                localBySid[sid] = c
            }
        }
        val remoteBySid = linkedMapOf<String, Child>()
        for (c in remote.children) {
            val sid = effectiveSyncId(c.syncId, "remote-child-${c.id}")
            val prev = remoteBySid[sid]
            if (prev == null || isStrictlyPreferred(c, prev, { it.updatedAt }, ::childTieBreaker)) {
                remoteBySid[sid] = c
            }
        }

        val groups = mutableListOf<ChildGroup>()
        val allChildSids = linkedSetOf<String>().apply {
            addAll(localBySid.keys)
            addAll(remoteBySid.keys)
        }
        for (sid in allChildSids) {
            groups.add(ChildGroup(sid, localBySid[sid], remoteBySid[sid]))
        }

        val childIdAlloc = IdAllocator(local.children.map { it.id })
        val mergedChildren = mutableListOf<Child>()
        val localChildIdToResolved = mutableMapOf<Long, Pair<Long, String>>() // oldLocalId -> (newId, canonicalSyncId)
        val remoteChildIdToResolved = mutableMapOf<Long, Pair<Long, String>>()

        // 部分同步暂留的宝宝下可能已有新记录。只在删除冲突时检查关联数据时钟。
        fun BackupPayload.lastActivity(id: Long?): Long {
            if (id == null) return 0L
            var latest = 0L
            fun consider(childId: Long, time: Long) {
                if (childId == id) latest = maxOf(latest, time)
            }
            diary.forEach { consider(it.childId, it.updatedAt) }
            diaryVideos.forEach { consider(it.childId, it.updatedAt) }
            diaryComments.forEach { consider(it.childId, it.updatedAt) }
            careLogs.forEach { consider(it.childId, maxOf(it.updatedAt, it.solidDetails?.revisedAt ?: 0L)) }
            growth.forEach { consider(it.childId, it.updatedAt) }
            medical.forEach { consider(it.childId, it.updatedAt) }
            vaccinations.forEach { consider(it.childId, it.updatedAt) }
            teeth.forEach { consider(it.childId, it.updatedAt) }
            checkupQuestions.forEach { consider(it.childId, it.updatedAt) }
            return latest
        }

        // 先为含本地记录的组保留原有 id，再为纯远端新宝宝分配新 id
        val orderedGroups = groups.sortedBy { if (it.localChild != null) 0 else 1 }
        for (g in orderedGroups) {
            val winner = pickWinner(g.localChild, g.remoteChild, { it.updatedAt }, ::childTieBreaker) ?: continue
            val sid = g.canonicalSyncId
            var version = winner.updatedAt
            if (isDeleted(SyncTombstone.CHILD, sid, version)) {
                version = maxOf(version, local.lastActivity(g.localChild?.id), remote.lastActivity(g.remoteChild?.id))
                if (isDeleted(SyncTombstone.CHILD, sid, version)) continue
            }

            // 旧端未携带头像时，继承的头像不能借用档案时间戳覆盖另一端更新的头像。
            // 旧端重新编码会丢掉头像时钟。独立时钟优先，只有双方均为旧格式才按档案时间决胜。
            fun explicit(c: Child?) = c?.avatarUpdatedAt != null && !c.avatarTimeEstimated
            val explicitAvatar = explicit(g.localChild) || explicit(g.remoteChild)
            val avatarOwner = pickWinner(g.localChild, g.remoteChild, {
                if (explicitAvatar && !explicit(it)) -1L else it.avatarTime()
            }, { it.avatarPath.orEmpty() })
            val avatarTime = avatarOwner?.avatarTime()?.takeIf { it >= 0L }
                ?.takeUnless { it == version && !explicitAvatar }
            val newId = childIdAlloc.keepOrAllocate(g.localChild?.id)
            val resolved = newId to g.canonicalSyncId
            g.localChild?.let { localChildIdToResolved[it.id] = resolved }
            g.remoteChild?.let { remoteChildIdToResolved[it.id] = resolved }
            mergedChildren.add(winner.copy(
                id = newId, syncId = sid, avatarPath = avatarOwner?.avatarPath, updatedAt = version,
                avatarUpdatedAt = avatarTime,
                avatarTimeEstimated = avatarTime != null && !explicitAvatar,
            ))
        }

        // 同时补齐 local/remote 中可能引用同 sid 的所有原始 childId 映射
        for (c in local.children) {
            if (c.id !in localChildIdToResolved) {
                val sid = effectiveSyncId(c.syncId, "local-child-${c.id}")
                localBySid[sid]?.let { rep -> localChildIdToResolved[rep.id]?.let { localChildIdToResolved[c.id] = it } }
            }
        }
        for (c in remote.children) {
            if (c.id !in remoteChildIdToResolved) {
                val sid = effectiveSyncId(c.syncId, "remote-child-${c.id}")
                remoteBySid[sid]?.let { rep -> remoteChildIdToResolved[rep.id]?.let { remoteChildIdToResolved[c.id] = it } }
            }
        }

        // 3. 合并生长记录（保留本地 id，同时间戳按确定性内容排序防双端震荡）
        val mergedGrowth = mergeSimpleEntities(
            localItems = local.growth.mapNotNull { g -> localChildIdToResolved[g.childId]?.let { r -> g to r } },
            remoteItems = remote.growth.mapNotNull { g -> remoteChildIdToResolved[g.childId]?.let { r -> g to r } },
            idOf = { it.id },
            keyOf = { item, (_, ck) -> effectiveSyncId(item.syncId, "$ck|${item.day}|${item.weightKg}|${item.heightCm}|${item.headCm}") },
            updatedAtOf = { it.updatedAt },
            tieBreakerOf = { "${it.day}|${it.weightKg}|${it.heightCm}|${it.headCm}|${it.note}" },
            isDeleted = { k, ts -> isDeleted(SyncTombstone.GROWTH, k, ts) },
            rebind = { item, newId, cid, key -> item.copy(id = newId, childId = cid, syncId = key) },
        )

        // 4. 合并日常照护（保留本地 id；基础字段按 updatedAt 决胜，辅食结构 solidDetails 按 revisedAt 独立决胜且旧端 null 不覆盖已知结构）
        val mergedCare = mergeCareLogs(
            localItems = local.careLogs.mapNotNull { c -> localChildIdToResolved[c.childId]?.let { r -> c to r } },
            remoteItems = remote.careLogs.mapNotNull { c -> remoteChildIdToResolved[c.childId]?.let { r -> c to r } },
            isDeleted = { k, ts -> isDeleted(SyncTombstone.CARE, k, ts) },
        )

        // 5. 合并自费疫苗选项（按 canonicalChildSyncId + optionKey）
        val optionWinners = linkedMapOf<Pair<String, String>, Pair<Long, ChildVaccineOption>>()
        for (o in local.vaccineOptions) {
            val (cid, ck) = localChildIdToResolved[o.childId] ?: continue
            val k = ck to o.optionKey
            val prev = optionWinners[k]
            if (prev == null || o.updatedAt >= prev.second.updatedAt) {
                optionWinners[k] = cid to o
            }
        }
        for (o in remote.vaccineOptions) {
            val (cid, ck) = remoteChildIdToResolved[o.childId] ?: continue
            val k = ck to o.optionKey
            val prev = optionWinners[k]
            if (prev == null || o.updatedAt > prev.second.updatedAt) {
                optionWinners[k] = cid to o
            }
        }
        val mergedOptions = optionWinners.entries.mapNotNull { (keyPair, valPair) ->
            val tombKey = "${keyPair.first}:${keyPair.second}"
            if (isDeleted(SyncTombstone.OPTION, tombKey, valPair.second.updatedAt)) null
            else valPair.second.copy(childId = valPair.first)
        }

        // 照片索引（按 ownerType + oldOwnerId，保留本地照片 id）
        val localPhotosByOwner = local.photos.groupBy { it.ownerType to it.ownerId }
        val remotePhotosByOwner = remote.photos.groupBy { it.ownerType to it.ownerId }
        val photoIdAlloc = IdAllocator(local.photos.map { it.id })
        val mergedPhotos = mutableListOf<Photo>()

        // 某个设备头暂时移除了附件，后续头仍可能以更高版本保留该附件。时间不参与附件存亡决策。
        val captures = mutableMapOf<CaptureKey, CaptureTime>()
        fun rememberCapture(key: CaptureKey, time: CaptureTime) {
            bestCapture(captures[key], time)?.let { captures[key] = it }
        }
        for (payload in listOf(local, remote)) {
            payload.pendingDiary.captures.forEach { (key, time) -> rememberCapture(key, time) }
        }
        fun appendPhotos(
            ownerType: String, newOwnerId: Long, sourcePhotos: List<Photo>, fromLocal: Boolean, diaryKey: String? = null,
        ) {
            val occurrences = mutableMapOf<String, Int>()
            val counts = sourcePhotos.groupingBy { it.path }.eachCount()
            sourcePhotos.sortedBy { it.sort }.forEachIndexed { idx, p ->
                val pid = photoIdAlloc.keepOrAllocate(if (fromLocal) p.id else null)
                val capture = diaryKey?.let {
                    val ordinal = occurrences.getOrDefault(p.path, 0)
                    occurrences[p.path] = ordinal + 1
                    captures.remove(CaptureKey(it, p.path, ordinal, counts.getValue(p.path)))
                }
                mergedPhotos.add(p.copy(
                    id = pid, ownerType = ownerType, ownerId = newOwnerId, sort = idx,
                    capturedAt = if (diaryKey == null) p.capturedAt else capture?.millis,
                    captureSource = if (diaryKey == null) p.captureSource else capture?.source ?: 0,
                ))
            }
        }

        // 6. 合并疫苗记录（天然键：canonicalChildSyncId:doseKey，保留本地 id）+ 照片
        val vacMap = linkedMapOf<String, Pair<Pair<Long, VaccinationRecord>?, Pair<Long, VaccinationRecord>?>>()
        for (v in local.vaccinations) {
            val (cid, ck) = localChildIdToResolved[v.childId] ?: continue
            val k = "$ck:${v.doseKey}"
            vacMap[k] = (cid to v) to vacMap[k]?.second
        }
        for (v in remote.vaccinations) {
            val (cid, ck) = remoteChildIdToResolved[v.childId] ?: continue
            val k = "$ck:${v.doseKey}"
            vacMap[k] = vacMap[k]?.first to (cid to v)
        }
        val vacIdAlloc = IdAllocator(local.vaccinations.map { it.id })
        val mergedVaccinations = mutableListOf<VaccinationRecord>()
        fun vacTieBreaker(v: VaccinationRecord, photos: List<Photo>): String {
            val orderedPhotos = photos.sortedBy { it.sort }.map { it.path }
            return Json.encodeToString(
                listOf(
                    v.status,
                    v.doneDay?.toString().orEmpty(),
                    v.plannedDay?.toString().orEmpty(),
                    v.location,
                    v.batchNo,
                    v.note,
                    Json.encodeToString(orderedPhotos),
                )
            )
        }
        for ((k, pair) in vacMap.entries.sortedBy { if (it.value.first != null) 0 else 1 }) {
            val (lp, rp) = pair
            val pickRemote = when {
                rp == null -> false
                lp == null -> true
                else -> isStrictlyPreferred(
                    candidate = rp.second to remotePhotosByOwner[Photo.VACCINE to rp.second.id].orEmpty(),
                    current = lp.second to localPhotosByOwner[Photo.VACCINE to lp.second.id].orEmpty(),
                    updatedAtOf = { it.first.updatedAt },
                    tieBreakerOf = { vacTieBreaker(it.first, it.second) },
                )
            }
            val chosen = (if (pickRemote) rp else lp) ?: continue
            if (isDeleted(SyncTombstone.VACCINATION, k, chosen.second.updatedAt)) continue
            val newId = vacIdAlloc.keepOrAllocate(lp?.second?.id)
            mergedVaccinations.add(chosen.second.copy(id = newId, childId = chosen.first, syncId = effectiveSyncId(chosen.second.syncId, k)))
            val srcPhotos = if (pickRemote) {
                remotePhotosByOwner[Photo.VACCINE to chosen.second.id]
            } else {
                localPhotosByOwner[Photo.VACCINE to chosen.second.id]
            } ?: emptyList()
            appendPhotos(Photo.VACCINE, newId, srcPhotos, fromLocal = !pickRemote)
        }

        // 7. 合并日记（保留本地 id）+ 照片
        val diaryMap = linkedMapOf<String, Pair<Pair<Long, DiaryEntry>?, Pair<Long, DiaryEntry>?>>()
        fun rememberPhotos(key: String, photos: List<Photo>?) {
            val occurrences = mutableMapOf<String, Int>()
            if (photos.isNullOrEmpty()) return
            val counts = photos.groupingBy { it.path }.eachCount()
            photos.sortedBy { it.sort }.forEach { p ->
                val ordinal = occurrences.getOrDefault(p.path, 0)
                occurrences[p.path] = ordinal + 1
                p.capturedAt?.let { rememberCapture(CaptureKey(key, p.path, ordinal, counts.getValue(p.path)), CaptureTime(it, p.captureSource)) }
            }
        }
        for (d in local.pendingDiary.entries.asSequence() + local.diary) {
            val (cid, ck) = localChildIdToResolved[d.childId] ?: continue
            val k = effectiveSyncId(d.syncId, "$ck|${d.effectiveCreatedAt()}|${d.title}")
            rememberPhotos(k, localPhotosByOwner[Photo.DIARY to d.id])
            diaryMap[k] = (cid to d) to diaryMap[k]?.second
        }
        for (d in remote.pendingDiary.entries.asSequence() + remote.diary) {
            val (cid, ck) = remoteChildIdToResolved[d.childId] ?: continue
            val k = effectiveSyncId(d.syncId, "$ck|${d.effectiveCreatedAt()}|${d.title}")
            rememberPhotos(k, remotePhotosByOwner[Photo.DIARY to d.id])
            diaryMap[k] = diaryMap[k]?.first to (cid to d)
        }
        val diaryIdAlloc = IdAllocator(local.diary.map { it.id })
        val mergedDiary = mutableListOf<DiaryEntry>()
        val pendingEntries = mutableListOf<DiaryEntry>()
        // createdAt / createdAtUpdatedAt 与 author* 均走独立字段级合并，决胜串必须排除它们以维持三方合并结合律
        fun diaryTieBreaker(d: DiaryEntry, photos: List<Photo>): String {
            val orderedPhotos = photos.sortedBy { it.sort }.map { it.path }
            return Json.encodeToString(
                listOf(
                    d.title,
                    d.content,
                    d.milestone.orEmpty(),
                    Json.encodeToString(orderedPhotos),
                )
            )
        }
        for ((k, pair) in diaryMap.entries.sortedBy { if (it.value.first != null) 0 else 1 }) {
            val (lp, rp) = pair
            val pickRemote = when {
                rp == null -> false
                lp == null -> true
                else -> isStrictlyPreferred(
                    candidate = rp.second to remotePhotosByOwner[Photo.DIARY to rp.second.id].orEmpty(),
                    current = lp.second to localPhotosByOwner[Photo.DIARY to lp.second.id].orEmpty(),
                    updatedAtOf = { it.first.updatedAt },
                    tieBreakerOf = { diaryTieBreaker(it.first, it.second) },
                )
            }
            val chosen = (if (pickRemote) rp else lp) ?: continue
            val (authSid, authLabel, authTs) = mergeAttribution(
                lSid = lp?.second?.authorMemberSyncId,
                lSnap = lp?.second?.authorLabelSnapshot.orEmpty(),
                lTs = lp?.second?.authorUpdatedAt ?: 0L,
                rSid = rp?.second?.authorMemberSyncId,
                rSnap = rp?.second?.authorLabelSnapshot.orEmpty(),
                rTs = rp?.second?.authorUpdatedAt ?: 0L,
            )
            val deleted = isDeleted(SyncTombstone.DIARY, k, chosen.second.updatedAt)
            val newId = if (deleted) 0L else diaryIdAlloc.keepOrAllocate(lp?.second?.id)
            val (resolvedCreatedAt, resolvedCreatedAtUpdatedAt) = mergeDiaryCreatedAt(
                local = lp?.second,
                remote = rp?.second,
                chosen = chosen.second,
            )
            // 中间删除不能丢失独立改期、署名时钟，后续设备可能带回较新的正文。
            val target = if (deleted) pendingEntries else mergedDiary
            target.add(
                chosen.second.copy(
                    id = newId,
                    childId = chosen.first,
                    time = resolvedCreatedAt,
                    createdAt = resolvedCreatedAt,
                    createdAtUpdatedAt = resolvedCreatedAtUpdatedAt,
                    syncId = k,
                    authorMemberSyncId = authSid,
                    authorLabelSnapshot = authLabel,
                    authorUpdatedAt = authTs,
                )
            )
            if (deleted) continue
            val photos = if (pickRemote) remotePhotosByOwner else localPhotosByOwner
            val surviving = photos[Photo.DIARY to chosen.second.id].orEmpty()
            appendPhotos(Photo.DIARY, newId, surviving, fromLocal = !pickRemote, diaryKey = k)
        }

        // 8. 合并体检就医与生病发烧时间线（保留本地 id；基础字段按 updatedAt 决胜并含附件路径决胜；illnessDetails 按 revisedAt 独立决胜且旧端 null 不覆盖已知结构；MEDICAL 墓碑对该 syncId 终结生效防删后复活）+ 照片
        val medMap = linkedMapOf<String, Pair<Pair<Long, MedicalRecord>?, Pair<Long, MedicalRecord>?>>()
        for (m in local.medical) {
            val (cid, ck) = localChildIdToResolved[m.childId] ?: continue
            val k = effectiveSyncId(m.syncId, "$ck|${m.day}|${m.kind}|${m.title}")
            medMap[k] = (cid to m) to medMap[k]?.second
        }
        for (m in remote.medical) {
            val (cid, ck) = remoteChildIdToResolved[m.childId] ?: continue
            val k = effectiveSyncId(m.syncId, "$ck|${m.day}|${m.kind}|${m.title}")
            medMap[k] = medMap[k]?.first to (cid to m)
        }
        val medIdAlloc = IdAllocator(local.medical.map { it.id })
        val mergedMedical = mutableListOf<MedicalRecord>()
        for ((k, pair) in medMap.entries.sortedBy { if (it.value.first != null) 0 else 1 }) {
            // 体检/病程记录均使用独立 UUID syncId，一旦进入墓碑则对该 syncId 终结删除，杜绝合并顺序差异或时钟倒退引发复活
            if (tombstonesMap.containsKey(SyncTombstone.MEDICAL to k)) continue
            val (lp, rp) = pair
            val lpPhotos = lp?.second?.let { localPhotosByOwner[Photo.MEDICAL to it.id] }.orEmpty()
            val rpPhotos = rp?.second?.let { remotePhotosByOwner[Photo.MEDICAL to it.id] }.orEmpty()
            val pickRemote = rp != null && (
                lp == null || isStrictlyPreferred(
                    candidate = rp.second to rpPhotos,
                    current = lp.second to lpPhotos,
                    updatedAtOf = { it.first.updatedAt },
                    tieBreakerOf = { (rec, photos) -> medicalBaseTieBreaker(rec, photos) },
                )
            )
            val chosen = (if (pickRemote) rp else lp) ?: continue
            val mergedIllness = mergeIllnessDetails(lp?.second?.illnessDetails, rp?.second?.illnessDetails)
            val mergedLinkedGrowth = chosen.second.linkedGrowthSyncId?.takeIf { it.isNotBlank() }
                ?: (if (pickRemote) lp?.second?.linkedGrowthSyncId else rp?.second?.linkedGrowthSyncId)?.takeIf { it.isNotBlank() }
            val (recSid, recLabel, recTs) = mergeAttribution(
                lSid = lp?.second?.recordedBySyncId,
                lSnap = lp?.second?.recordedBySnapshot.orEmpty(),
                lTs = lp?.second?.recordedByUpdatedAt ?: 0L,
                rSid = rp?.second?.recordedBySyncId,
                rSnap = rp?.second?.recordedBySnapshot.orEmpty(),
                rTs = rp?.second?.recordedByUpdatedAt ?: 0L,
            )
            val newId = medIdAlloc.keepOrAllocate(lp?.second?.id)
            mergedMedical.add(
                chosen.second.copy(
                    id = newId,
                    childId = chosen.first,
                    syncId = k,
                    illnessDetails = mergedIllness?.copy(
                        recordedBySyncId = mergedIllness.recordedBySyncId ?: recSid,
                        recordedBySnapshot = mergedIllness.recordedBySnapshot.ifBlank { recLabel },
                    ),
                    linkedGrowthSyncId = mergedLinkedGrowth,
                    recordedBySyncId = recSid,
                    recordedBySnapshot = recLabel,
                    recordedByUpdatedAt = recTs,
                )
            )
            val srcPhotos = if (pickRemote) rpPhotos else lpPhotos
            appendPhotos(Photo.MEDICAL, newId, srcPhotos, fromLocal = !pickRemote)
        }

        // 9. 合并 20 颗乳牙萌出记录（天然键：canonicalChildSyncId:toothKey，删除在同时间戳时胜出，显式重新标记时以更高 updatedAt 覆盖旧墓碑）
        val toothMap = linkedMapOf<String, Pair<Pair<Long, ToothRecord>?, Pair<Long, ToothRecord>?>>()
        for (t in local.teeth) {
            val (cid, ck) = localChildIdToResolved[t.childId] ?: continue
            val k = "$ck:${t.toothKey}"
            toothMap[k] = (cid to t) to toothMap[k]?.second
        }
        for (t in remote.teeth) {
            val (cid, ck) = remoteChildIdToResolved[t.childId] ?: continue
            val k = "$ck:${t.toothKey}"
            toothMap[k] = toothMap[k]?.first to (cid to t)
        }
        val toothIdAlloc = IdAllocator(local.teeth.map { it.id })
        val mergedTeeth = mutableListOf<ToothRecord>()
        for ((k, pair) in toothMap.entries.sortedBy { if (it.value.first != null) 0 else 1 }) {
            val (lp, rp) = pair
            val pickRemote = rp != null && (
                lp == null || isStrictlyPreferred(
                    candidate = rp.second,
                    current = lp.second,
                    updatedAtOf = { it.updatedAt },
                    tieBreakerOf = { Json.encodeToString(listOf(it.toothKey, it.eruptedDay.toString(), it.note)) },
                )
            )
            val chosen = (if (pickRemote) rp else lp) ?: continue
            val toothTombAt = tombstonesMap[SyncTombstone.TOOTH to k]
            if (toothTombAt != null && toothTombAt >= chosen.second.updatedAt) continue
            val newId = toothIdAlloc.keepOrAllocate(lp?.second?.id)
            mergedTeeth.add(
                chosen.second.copy(
                    id = newId,
                    childId = chosen.first,
                    syncId = effectiveSyncId(chosen.second.syncId, k),
                )
            )
        }

        // 10. 合并儿保待问医生问题（按 UUID syncId 合并；CHECKUP_QUESTION 墓碑终结生效防删后复活；保留较早 createdAt 维持勾选排序稳定）
        val questionMap = linkedMapOf<String, Pair<Pair<Long, CheckupQuestionEntity>?, Pair<Long, CheckupQuestionEntity>?>>()
        for (q in local.checkupQuestions) {
            val (cid, ck) = localChildIdToResolved[q.childId] ?: continue
            val k = effectiveSyncId(q.syncId, "$ck|question|${q.id}")
            questionMap[k] = (cid to q) to questionMap[k]?.second
        }
        for (q in remote.checkupQuestions) {
            val (cid, ck) = remoteChildIdToResolved[q.childId] ?: continue
            val k = effectiveSyncId(q.syncId, "$ck|question|${q.id}")
            questionMap[k] = questionMap[k]?.first to (cid to q)
        }
        val questionIdAlloc = IdAllocator(local.checkupQuestions.map { it.id })
        val mergedQuestions = mutableListOf<CheckupQuestionEntity>()
        for ((k, pair) in questionMap.entries.sortedBy { if (it.value.first != null) 0 else 1 }) {
            if (tombstonesMap.containsKey(SyncTombstone.CHECKUP_QUESTION to k)) continue
            val (lp, rp) = pair
            val pickRemote = rp != null && (
                lp == null || isStrictlyPreferred(
                    candidate = rp.second,
                    current = lp.second,
                    updatedAtOf = { it.updatedAt },
                    tieBreakerOf = {
                        Json.encodeToString(listOf(it.text, it.checked.toString(), it.createdAt.toString()))
                    },
                )
            )
            val chosen = (if (pickRemote) rp else lp) ?: continue
            val mergedCreatedAt = listOfNotNull(
                lp?.second?.createdAt?.takeIf { it > 0L },
                rp?.second?.createdAt?.takeIf { it > 0L },
            ).minOrNull() ?: chosen.second.createdAt
            val (askedSid, askedLabel, askedTs) = mergeAttribution(
                lSid = lp?.second?.askedBySyncId,
                lSnap = lp?.second?.askedBySnapshot.orEmpty(),
                lTs = lp?.second?.askedByUpdatedAt ?: 0L,
                rSid = rp?.second?.askedBySyncId,
                rSnap = rp?.second?.askedBySnapshot.orEmpty(),
                rTs = rp?.second?.askedByUpdatedAt ?: 0L,
            )
            val newId = questionIdAlloc.keepOrAllocate(lp?.second?.id)
            mergedQuestions.add(
                chosen.second.copy(
                    id = newId,
                    childId = chosen.first,
                    syncId = k,
                    createdAt = mergedCreatedAt,
                    askedBySyncId = askedSid,
                    askedBySnapshot = askedLabel,
                    askedByUpdatedAt = askedTs,
                )
            )
        }

        // 11. 合并日记高清短视频（通过 diarySyncId 独立关联与合并，绝不因旧版 v4.9 同步日记而丢失；DIARY_VIDEO / DIARY 墓碑终结删除）
        val videoMap = linkedMapOf<String, Pair<Pair<Long, com.family.babygrowth.data.db.DiaryVideo>?, Pair<Long, com.family.babygrowth.data.db.DiaryVideo>?>>()
        for (v in local.pendingDiary.videos.asSequence() + local.diaryVideos) {
            val (cid, ck) = localChildIdToResolved[v.childId] ?: continue
            val k = effectiveSyncId(v.syncId, "$ck|video|${v.diarySyncId}|${v.videoPath}")
            v.capturedAt?.let { rememberCapture(CaptureKey(k), CaptureTime(it, v.captureSource)) }
            videoMap[k] = (cid to v) to videoMap[k]?.second
        }
        for (v in remote.pendingDiary.videos.asSequence() + remote.diaryVideos) {
            val (cid, ck) = remoteChildIdToResolved[v.childId] ?: continue
            val k = effectiveSyncId(v.syncId, "$ck|video|${v.diarySyncId}|${v.videoPath}")
            v.capturedAt?.let { rememberCapture(CaptureKey(k), CaptureTime(it, v.captureSource)) }
            videoMap[k] = videoMap[k]?.first to (cid to v)
        }
        val survivingDiaryChildBySyncId = mergedDiary.associate { it.syncId to it.childId }
        val videoIdAlloc = IdAllocator(local.diaryVideos.map { it.id })
        val mergedVideos = mutableListOf<DiaryVideo>()
        val pendingVideos = mutableListOf<DiaryVideo>()
        for ((k, pair) in videoMap.entries.sortedBy { if (it.value.first != null) 0 else 1 }) {
            if (tombstonesMap.containsKey(SyncTombstone.DIARY_VIDEO to k)) continue
            val (lp, rp) = pair
            val pickRemote = rp != null && (
                lp == null || isStrictlyPreferred(
                    candidate = rp.second,
                    current = lp.second,
                    updatedAtOf = { it.updatedAt },
                    tieBreakerOf = {
                        Json.encodeToString(listOf(it.diarySyncId, it.videoPath, it.posterPath, it.durationMs.toString(), it.sort.toString()))
                    },
                )
            )
            val chosen = (if (pickRemote) rp else lp) ?: continue
            val parent = chosen.second.diarySyncId
            if (parent.isBlank()) continue
            if (survivingDiaryChildBySyncId[parent] != chosen.first) {
                if (parent !in survivingDiaryChildBySyncId && (SyncTombstone.DIARY to parent) in tombstonesMap) {
                    pendingVideos.add(chosen.second.copy(id = 0L, childId = chosen.first, syncId = k))
                }
                continue
            }
            val newId = videoIdAlloc.keepOrAllocate(lp?.second?.id)
            val capture = captures.remove(CaptureKey(k))
            mergedVideos.add(
                chosen.second.copy(
                    capturedAt = capture?.millis,
                    captureSource = capture?.source ?: 0,
                    id = newId,
                    childId = chosen.first,
                    syncId = k,
                )
            )
        }

        // 12. 合并家庭成员身份（全家庭共享；固定角色使用确定性 role_* syncId 自动去重；头像清空由 avatarClearedAt 防复活）
        val memberMap = linkedMapOf<String, Pair<com.family.babygrowth.data.db.FamilyMember?, com.family.babygrowth.data.db.FamilyMember?>>()
        for (m in local.familyMembers) {
            if (m.syncId.isBlank()) continue
            memberMap[m.syncId] = m to memberMap[m.syncId]?.second
        }
        for (m in remote.familyMembers) {
            if (m.syncId.isBlank()) continue
            memberMap[m.syncId] = memberMap[m.syncId]?.first to m
        }
        val mergedMembers = mutableListOf<com.family.babygrowth.data.db.FamilyMember>()
        for ((sid, pair) in memberMap) {
            val (lm, rm) = pair
            val pickRemote = rm != null && (
                lm == null || isStrictlyPreferred(
                    candidate = rm,
                    current = lm,
                    updatedAtOf = { it.updatedAt },
                    tieBreakerOf = {
                        Json.encodeToString(listOf(it.roleCode, it.displayName, it.archived.toString(), it.sort.toString()))
                    },
                )
            )
            val chosen = (if (pickRemote) rm else lm) ?: continue
            val tombAt = tombstonesMap[SyncTombstone.FAMILY_MEMBER to sid]
            if (tombAt != null && tombAt >= chosen.updatedAt) continue
            val mergedClearedAt = maxOf(lm?.avatarClearedAt ?: 0L, rm?.avatarClearedAt ?: 0L)
            val avatarCandidates = listOfNotNull(
                lm?.takeIf { !it.avatarPath.isNullOrBlank() },
                rm?.takeIf { !it.avatarPath.isNullOrBlank() },
            )
            // 使用独立 avatarUpdatedAt（兼容早期未填 avatarUpdatedAt 的旧快照回退 updatedAt）与 avatarClearedAt 严格比较，
            // 并按 avatarPath 字典序破平，确保改名/停用绝不复活已清除头像且满足交换律与结合律
            fun effectiveAvatarTime(m: com.family.babygrowth.data.db.FamilyMember): Long =
                if (m.avatarUpdatedAt > 0L) m.avatarUpdatedAt else m.updatedAt
            val bestAvatarOwner = avatarCandidates.maxWithOrNull(
                compareBy<com.family.babygrowth.data.db.FamilyMember> { effectiveAvatarTime(it) }
                    .thenBy { it.avatarPath.orEmpty() }
            )
            val bestAvatarTime = bestAvatarOwner?.let { effectiveAvatarTime(it) } ?: 0L
            val mergedAvatarPath = if (bestAvatarOwner != null && bestAvatarTime > mergedClearedAt) {
                bestAvatarOwner.avatarPath
            } else {
                null
            }
            val mergedAvatarUpdatedAt = maxOf(lm?.avatarUpdatedAt ?: 0L, rm?.avatarUpdatedAt ?: 0L, if (mergedAvatarPath != null) bestAvatarTime else 0L)
            mergedMembers.add(
                chosen.copy(
                    avatarPath = mergedAvatarPath,
                    avatarUpdatedAt = mergedAvatarUpdatedAt,
                    avatarClearedAt = mergedClearedAt,
                )
            )
        }

        // 13. 合并日记家庭评论（按 syncId 独立合并；DIARY_COMMENT 墓碑终结删除；按最终存活父日记归属过滤）
        val commentMap = linkedMapOf<String, Pair<Pair<Long, com.family.babygrowth.data.db.DiaryComment>?, Pair<Long, com.family.babygrowth.data.db.DiaryComment>?>>()
        for (c in local.pendingDiary.comments.asSequence() + local.diaryComments) {
            val (cid, ck) = localChildIdToResolved[c.childId] ?: continue
            val k = effectiveSyncId(c.syncId, "$ck|comment|${c.diarySyncId}|${c.createdAt}|${c.id}")
            commentMap[k] = (cid to c) to commentMap[k]?.second
        }
        for (c in remote.pendingDiary.comments.asSequence() + remote.diaryComments) {
            val (cid, ck) = remoteChildIdToResolved[c.childId] ?: continue
            val k = effectiveSyncId(c.syncId, "$ck|comment|${c.diarySyncId}|${c.createdAt}|${c.id}")
            commentMap[k] = commentMap[k]?.first to (cid to c)
        }
        val commentIdAlloc = IdAllocator(local.diaryComments.map { it.id })
        val mergedComments = mutableListOf<DiaryComment>()
        val pendingComments = mutableListOf<DiaryComment>()
        for ((k, pair) in commentMap.entries.sortedBy { if (it.value.first != null) 0 else 1 }) {
            val (lp, rp) = pair
            val pickRemote = rp != null && (
                lp == null || isStrictlyPreferred(
                    candidate = rp.second,
                    current = lp.second,
                    updatedAtOf = { it.updatedAt },
                    tieBreakerOf = {
                        Json.encodeToString(listOf(it.diarySyncId, it.body, it.authorLabelSnapshot, it.replyToSyncId.orEmpty()))
                    },
                )
            )
            val chosen = (if (pickRemote) rp else lp) ?: continue
            val commentTombAt = tombstonesMap[SyncTombstone.DIARY_COMMENT to k]
            if (commentTombAt != null && commentTombAt >= chosen.second.updatedAt) continue
            val parent = chosen.second.diarySyncId
            if (parent.isBlank()) continue
            val mergedCreatedAt = listOfNotNull(
                lp?.second?.createdAt?.takeIf { it > 0L },
                rp?.second?.createdAt?.takeIf { it > 0L },
            ).minOrNull() ?: chosen.second.createdAt
            if (survivingDiaryChildBySyncId[parent] != chosen.first) {
                if (parent !in survivingDiaryChildBySyncId && (SyncTombstone.DIARY to parent) in tombstonesMap) {
                    pendingComments.add(chosen.second.copy(id = 0L, childId = chosen.first, syncId = k, createdAt = mergedCreatedAt))
                }
                continue
            }
            val newId = commentIdAlloc.keepOrAllocate(lp?.second?.id)
            mergedComments.add(
                chosen.second.copy(
                    id = newId,
                    childId = chosen.first,
                    syncId = k,
                    createdAt = mergedCreatedAt,
                )
            )
        }

        val mergedTombstones = tombstonesMap.entries
            .map { (k, ts) -> SyncTombstone(k.first, k.second, ts) }
            .sortedWith(compareBy({ it.entityType }, { it.syncKey }))

        val merged = BackupPayload(
            pendingDiary = PendingDiaryData(captures, pendingVideos, pendingComments, pendingEntries),
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = nowMillis,
            children = mergedChildren,
            growth = mergedGrowth,
            vaccinations = mergedVaccinations,
            vaccineOptions = mergedOptions,
            diary = mergedDiary,
            careLogs = mergedCare,
            medical = mergedMedical,
            photos = mergedPhotos,
            tombstones = mergedTombstones,
            teeth = mergedTeeth,
            checkupQuestions = mergedQuestions.sortedWith(compareBy({ it.childId }, { it.createdAt }, { it.id })),
            hasCheckupQuestionsSection = true,
            diaryVideos = mergedVideos.sortedWith(compareBy({ it.childId }, { it.diarySyncId }, { it.sort }, { it.id })),
            hasDiaryVideosSection = true,
            familyMembers = mergedMembers.sortedWith(compareBy({ it.sort }, { it.syncId })),
            hasFamilyMembersSection = true,
            diaryComments = mergedComments.sortedWith(compareBy({ it.childId }, { it.diarySyncId }, { it.createdAt }, { it.id })),
            hasDiaryCommentsSection = true,
        )

        val localSig = semanticSignature(local)
        val remoteSig = semanticSignature(remote)
        val mergedSig = semanticSignature(merged)

        return FamilyMergeResult(
            merged = merged,
            localNeedsUpdate = mergedSig != localSig,
            remoteNeedsUpdate = mergedSig != remoteSig,
        )
    }

    private fun <T> pickWinner(
        local: T?,
        remote: T?,
        updatedAtOf: (T) -> Long,
        tieBreakerOf: (T) -> String,
    ): T? = when {
        local == null -> remote
        remote == null -> local
        isStrictlyPreferred(remote, local, updatedAtOf, tieBreakerOf) -> remote
        else -> local
    }

    private fun <T> mergeSimpleEntities(
        localItems: List<Pair<T, Pair<Long, String>>>,
        remoteItems: List<Pair<T, Pair<Long, String>>>,
        idOf: (T) -> Long,
        keyOf: (T, Pair<Long, String>) -> String,
        updatedAtOf: (T) -> Long,
        tieBreakerOf: (T) -> String,
        isDeleted: (String, Long) -> Boolean,
        rebind: (T, Long, Long, String) -> T,
    ): List<T> {
        val localEntries = linkedMapOf<String, Pair<T, Long>>()
        for ((item, childInfo) in localItems) {
            val k = keyOf(item, childInfo)
            val prev = localEntries[k]
            if (prev == null || isStrictlyPreferred(item, prev.first, updatedAtOf, tieBreakerOf)) {
                localEntries[k] = item to childInfo.first
            }
        }
        val mergedEntries = linkedMapOf<String, Triple<T, Long, Long?>>() // key -> (winner, newChildId, localId?)
        for ((k, pair) in localEntries) {
            mergedEntries[k] = Triple(pair.first, pair.second, idOf(pair.first))
        }
        for ((item, childInfo) in remoteItems) {
            val k = keyOf(item, childInfo)
            val prev = mergedEntries[k]
            if (prev == null) {
                mergedEntries[k] = Triple(item, childInfo.first, null)
            } else if (isStrictlyPreferred(item, prev.first, updatedAtOf, tieBreakerOf)) {
                // 即使远端内容胜出，仍保留本机原有行 id
                mergedEntries[k] = Triple(item, childInfo.first, prev.third)
            }
        }
        val idAlloc = IdAllocator(localItems.map { idOf(it.first) })
        return mergedEntries.entries
            .sortedBy { if (it.value.third != null) 0 else 1 }
            .mapNotNull { (k, triple) ->
                if (isDeleted(k, updatedAtOf(triple.first))) null
                else rebind(triple.first, idAlloc.keepOrAllocate(triple.third), triple.second, k)
            }
    }

    private fun mergeIllnessDetails(a: IllnessDetails?, b: IllnessDetails?): IllnessDetails? {
        if (a == null && b == null) return null
        if (a == null) return IllnessCodec.sanitize(b!!)
        if (b == null) return IllnessCodec.sanitize(a)
        val sa = IllnessCodec.sanitize(a)
        val sb = IllnessCodec.sanitize(b)
        val (winner, loser) = when {
            sb.revisedAt > sa.revisedAt -> sb to sa
            sa.revisedAt > sb.revisedAt -> sa to sb
            IllnessCodec.canonicalSignature(sb) > IllnessCodec.canonicalSignature(sa) -> sb to sa
            else -> sa to sb
        }
        // 兼容 v5.0 端编辑症状推进 revisedAt 时不认识 medRecordedBy* 字段：若药品与剂量未变且旧侧有明确用药归因，则完整保留
        return if (!winner.hasMedAttribution &&
            loser.hasMedAttribution &&
            !winner.medName.isNullOrBlank() &&
            winner.medName == loser.medName &&
            winner.medDose == loser.medDose
        ) {
            winner.copy(
                medRecordedBySyncId = loser.medRecordedBySyncId,
                medRecordedBySnapshot = loser.medRecordedBySnapshot,
                hasMedAttribution = true,
            )
        } else {
            winner
        }
    }

    private fun medicalBaseTieBreaker(m: MedicalRecord, photos: List<Photo>): String {
        val orderedPhotos = photos.sortedBy { it.sort }.map { it.path }
        return Json.encodeToString(
            listOf(
                m.day.toString(),
                m.kind,
                m.hospital,
                m.title,
                m.note,
                m.linkedGrowthSyncId.orEmpty(),
                Json.encodeToString(orderedPhotos),
            )
        )
    }

    private fun mergeSolidDetails(a: SolidDetails?, b: SolidDetails?): SolidDetails? {
        if (a == null && b == null) return null
        if (a == null) return SolidFoodCodec.sanitize(b!!)
        if (b == null) return SolidFoodCodec.sanitize(a)
        val sa = SolidFoodCodec.sanitize(a)
        val sb = SolidFoodCodec.sanitize(b)
        return when {
            sb.revisedAt > sa.revisedAt -> sb
            sa.revisedAt > sb.revisedAt -> sa
            SolidFoodCodec.canonicalSignature(sb) > SolidFoodCodec.canonicalSignature(sa) -> sb
            else -> sa
        }
    }

    private fun careBaseTieBreaker(c: CareLog): String =
        "${c.kind}|${c.start}|${c.end}|${c.amountMl}|${c.side}|${c.diaper}|${c.note}"

    private fun mergeCareLogs(
        localItems: List<Pair<CareLog, Pair<Long, String>>>,
        remoteItems: List<Pair<CareLog, Pair<Long, String>>>,
        isDeleted: (String, Long) -> Boolean,
    ): List<CareLog> {
        fun keyOf(item: CareLog, ck: String): String =
            effectiveSyncId(item.syncId, "$ck|${item.kind}|${item.start}")

        fun combinePair(current: CareLog, candidate: CareLog): CareLog {
            // 基础字段完全独立按 updatedAt 裁决，不被 solidDetails.revisedAt 污染，保证任意顺序三方合并满足结合律与交换律
            val base = if (isStrictlyPreferred(candidate, current, { it.updatedAt }, ::careBaseTieBreaker)) {
                candidate
            } else {
                current
            }
            val mergedSolid = if (base.kind == CareKind.SOLID) {
                mergeSolidDetails(current.solidDetails, candidate.solidDetails)
            } else {
                null
            }
            return base.copy(solidDetails = mergedSolid)
        }

        val localEntries = linkedMapOf<String, Pair<CareLog, Long>>()
        for ((item, childInfo) in localItems) {
            val k = keyOf(item, childInfo.second)
            val prev = localEntries[k]
            if (prev == null) {
                val clean = if (item.kind == CareKind.SOLID) item.copy(solidDetails = item.solidDetails?.let(SolidFoodCodec::sanitize)) else item
                localEntries[k] = clean to childInfo.first
            } else {
                localEntries[k] = combinePair(prev.first, item) to childInfo.first
            }
        }

        val mergedEntries = linkedMapOf<String, Triple<CareLog, Long, Long?>>()
        for ((k, pair) in localEntries) {
            mergedEntries[k] = Triple(pair.first, pair.second, pair.first.id)
        }
        for ((item, childInfo) in remoteItems) {
            val k = keyOf(item, childInfo.second)
            val prev = mergedEntries[k]
            if (prev == null) {
                val clean = if (item.kind == CareKind.SOLID) item.copy(solidDetails = item.solidDetails?.let(SolidFoodCodec::sanitize)) else item
                mergedEntries[k] = Triple(clean, childInfo.first, null)
            } else {
                mergedEntries[k] = Triple(combinePair(prev.first, item), childInfo.first, prev.third)
            }
        }

        val idAlloc = IdAllocator(localItems.map { it.first.id })
        return mergedEntries.entries
            .sortedBy { if (it.value.third != null) 0 else 1 }
            .mapNotNull { (k, triple) ->
                val winner = triple.first
                val effectiveTs = maxOf(winner.updatedAt, winner.solidDetails?.revisedAt ?: 0L)
                if (isDeleted(k, effectiveTs)) null
                else winner.copy(id = idAlloc.keepOrAllocate(triple.third), childId = triple.second, syncId = k)
            }
    }

    private fun mergeAttribution(
        lSid: String?,
        lSnap: String,
        lTs: Long,
        rSid: String?,
        rSnap: String,
        rTs: Long,
    ): Triple<String?, String, Long> {
        val lHas = !lSid.isNullOrBlank() || lSnap.isNotBlank() || lTs > 0L
        val rHas = !rSid.isNullOrBlank() || rSnap.isNotBlank() || rTs > 0L
        return when {
            !lHas && !rHas -> Triple(null, "", 0L)
            lHas && !rHas -> Triple(lSid, lSnap, lTs)
            !lHas && rHas -> Triple(rSid, rSnap, rTs)
            rTs > lTs -> Triple(rSid, rSnap, rTs)
            lTs > rTs -> Triple(lSid, lSnap, lTs)
            (rSid.orEmpty() + "|" + rSnap) > (lSid.orEmpty() + "|" + lSnap) -> Triple(rSid, rSnap, rTs)
            else -> Triple(lSid, lSnap, lTs)
        }
    }

    private fun <T> isStrictlyPreferred(
        candidate: T,
        current: T,
        updatedAtOf: (T) -> Long,
        tieBreakerOf: (T) -> String,
    ): Boolean {
        val cTs = updatedAtOf(candidate)
        val curTs = updatedAtOf(current)
        return cTs > curTs || (cTs == curTs && tieBreakerOf(candidate) > tieBreakerOf(current))
    }

    /**
     * 日记 createdAt 字段级 LWW 合并（严格满足幂等性、交换律与 N 路 WebDAV 结合律）：
     * - 序关系严格定义为 `(createdAtUpdatedAt, if (createdAtUpdatedAt == 0L) updatedAt else 0L, effectiveCreatedAt())`；
     * - 任一 v5.28+ 端显式改期后（`createdAtUpdatedAt > 0`），仅改文字（含 v5.28 或旧版 v5.27 端）绝不会回滚该日期；
     * - 两端均未记录显式改期时（含旧版 v5.27 改期与未改期 v5.28 同步），按 `updatedAt` 更大者胜出且不产生伪 `createdAtUpdatedAt`；
     * - 已知混版本边界（与 `authorUpdatedAt` 相同）：旧版 v5.27 协议不携带改期时钟，无法区分「改期」与「仅改正文」，
     *   因此在某日记已被 v5.28 显式改期后，需升级至 v5.28+ 才能再次覆盖其日期。
     */
    private fun mergeDiaryCreatedAt(
        local: DiaryEntry?,
        remote: DiaryEntry?,
        chosen: DiaryEntry,
    ): Pair<Long, Long> {
        if (local == null || remote == null) {
            return chosen.effectiveCreatedAt() to chosen.createdAtUpdatedAt.coerceAtLeast(0L)
        }
        val lVal = local.effectiveCreatedAt()
        val rVal = remote.effectiveCreatedAt()
        val lTs = local.createdAtUpdatedAt.coerceAtLeast(0L)
        val rTs = remote.createdAtUpdatedAt.coerceAtLeast(0L)
        return when {
            rTs > lTs -> rVal to rTs
            lTs > rTs -> lVal to lTs
            lTs > 0L -> maxOf(lVal, rVal) to lTs
            remote.updatedAt > local.updatedAt -> rVal to 0L
            local.updatedAt > remote.updatedAt -> lVal to 0L
            else -> maxOf(lVal, rVal) to 0L
        }
    }

    /** 忽略本地自增 id 与 exportedAt，计算稳定的业务语义指纹（同时供同步无变更快速跳过使用） */
    fun semanticSignature(p: BackupPayload): String {
        val childMap = p.children.associate { it.id to effectiveSyncId(it.syncId, childFingerprint(it)) }
        fun ck(id: Long) = childMap[id] ?: id.toString()
        fun captureSuffix(time: Long?, source: Int) = if (time == null) "" else "|CAP=$source:$time"
        val photoMap = p.photos.groupBy { it.ownerType to it.ownerId }
            .mapValues { (_, list) -> list.sortedBy { it.sort }.map { it.path + captureSuffix(it.capturedAt, it.captureSource) } }

        return buildString {
            // 缺少独立头像时间时保留 v5.36 的恢复日志指纹。
            p.children.map {
                val suffix = it.avatarUpdatedAt?.let { time -> "|AV=$time:${it.avatarTimeEstimated}" }.orEmpty()
                "${effectiveSyncId(it.syncId, childFingerprint(it))}|${it.name}|${it.gender}|${it.birthDay}|${it.avatarPath}|${it.updatedAt}$suffix"
            }
                .sorted().forEach { append("C:").append(it).append('\n') }
            p.growth.map { "${ck(it.childId)}|${it.syncId}|${it.day}|${it.weightKg}|${it.heightCm}|${it.headCm}|${it.note}|${it.updatedAt}" }
                .sorted().forEach { append("G:").append(it).append('\n') }
            p.vaccinations.map { "${ck(it.childId)}|${it.doseKey}|${it.status}|${it.doneDay}|${it.plannedDay}|${it.location}|${it.batchNo}|${it.note}|${it.updatedAt}|${photoMap[Photo.VACCINE to it.id]}" }
                .sorted().forEach { append("V:").append(it).append('\n') }
            p.vaccineOptions.map { "${ck(it.childId)}|${it.optionKey}|${it.updatedAt}" }
                .sorted().forEach { append("O:").append(it).append('\n') }
            p.diary.map {
                val createdTsSuffix = if (it.createdAtUpdatedAt > 0L) "|CT=${it.createdAtUpdatedAt}" else ""
                val authSuffix = if (it.authorUpdatedAt > 0L || !it.authorMemberSyncId.isNullOrBlank() || it.authorLabelSnapshot.isNotBlank()) {
                    "|A=${it.authorMemberSyncId.orEmpty()}:${it.authorLabelSnapshot}:${it.authorUpdatedAt}"
                } else ""
                "${ck(it.childId)}|${it.syncId}|${it.effectiveCreatedAt()}$createdTsSuffix|${it.title}|${it.content}|${it.milestone}$authSuffix|${it.updatedAt}|${photoMap[Photo.DIARY to it.id]}"
            }.sorted().forEach { append("D:").append(it).append('\n') }
            p.careLogs.map { "${ck(it.childId)}|${it.syncId}|${it.kind}|${it.start}|${it.end}|${it.amountMl}|${it.side}|${it.diaper}|${it.note}|${SolidFoodCodec.canonicalSignature(it.solidDetails)}|${it.updatedAt}" }
                .sorted().forEach { append("K:").append(it).append('\n') }
            p.medical.map {
                val linkSuffix = it.linkedGrowthSyncId?.takeIf { s -> s.isNotBlank() }?.let { s -> "|L=$s" }.orEmpty()
                val recSuffix = if (it.recordedByUpdatedAt > 0L || !it.recordedBySyncId.isNullOrBlank() || it.recordedBySnapshot.isNotBlank()) {
                    "|R=${it.recordedBySyncId.orEmpty()}:${it.recordedBySnapshot}:${it.recordedByUpdatedAt}"
                } else ""
                "${ck(it.childId)}|${it.syncId}|${it.day}|${it.kind}|${it.hospital}|${it.title}|${it.note}|${IllnessCodec.canonicalSignature(it.illnessDetails)}$linkSuffix$recSuffix|${it.updatedAt}|${photoMap[Photo.MEDICAL to it.id]}"
            }.sorted().forEach { append("M:").append(it).append('\n') }
            p.teeth.map { "${ck(it.childId)}|${it.toothKey}|${it.eruptedDay}|${it.note}|${it.updatedAt}" }
                .sorted().forEach { append("E:").append(it).append('\n') }
            p.checkupQuestions.map {
                val askSuffix = if (it.askedByUpdatedAt > 0L || !it.askedBySyncId.isNullOrBlank() || it.askedBySnapshot.isNotBlank()) {
                    "|U=${it.askedBySyncId.orEmpty()}:${it.askedBySnapshot}:${it.askedByUpdatedAt}"
                } else ""
                "${ck(it.childId)}|${it.syncId}|${it.text}|${it.checked}$askSuffix|${it.createdAt}|${it.updatedAt}"
            }.sorted().forEach { append("Q:").append(it).append('\n') }
            p.diaryVideos.map { "${ck(it.childId)}|${it.syncId}|${it.diarySyncId}|${it.videoPath}|${it.posterPath}|${it.durationMs}|${it.sort}|${it.updatedAt}${captureSuffix(it.capturedAt, it.captureSource)}" }
                .sorted().forEach { append("W:").append(it).append('\n') }
            p.familyMembers.map { "${it.syncId}|${it.roleCode}|${it.displayName}|${it.avatarPath.orEmpty()}|${it.avatarUpdatedAt}|${it.avatarClearedAt}|${it.archived}|${it.sort}|${it.updatedAt}" }
                .sorted().forEach { append("FM:").append(it).append('\n') }
            p.diaryComments.map { "${ck(it.childId)}|${it.syncId}|${it.diarySyncId}|${it.authorMemberSyncId.orEmpty()}|${it.authorLabelSnapshot}|${it.body}|${it.replyToSyncId.orEmpty()}|${it.createdAt}|${it.updatedAt}" }
                .sorted().forEach { append("CM:").append(it).append('\n') }
            p.tombstones.map { "${it.entityType}|${it.syncKey}|${it.deletedAt}" }
                .sorted().forEach { append("T:").append(it).append('\n') }
        }
    }

    /** 兼容 v3.8 崩溃恢复 marker 的旧格式业务签名（用于未带 v3.9 独有数据的升级首启前滚恢复） */
    fun legacyV38SemanticSignature(p: BackupPayload): String {
        val childMap = p.children.associate { it.id to effectiveSyncId(it.syncId, childFingerprint(it)) }
        fun ck(id: Long) = childMap[id] ?: id.toString()
        val photoMap = p.photos.groupBy { it.ownerType to it.ownerId }
            .mapValues { (_, list) -> list.sortedBy { it.sort }.map { it.path } }

        return buildString {
            p.children.map { "${effectiveSyncId(it.syncId, childFingerprint(it))}|${it.name}|${it.gender}|${it.birthDay}|${it.avatarPath}|${it.updatedAt}" }
                .sorted().forEach { append("C:").append(it).append('\n') }
            p.growth.map { "${ck(it.childId)}|${it.syncId}|${it.day}|${it.weightKg}|${it.heightCm}|${it.headCm}|${it.note}|${it.updatedAt}" }
                .sorted().forEach { append("G:").append(it).append('\n') }
            p.vaccinations.map { "${ck(it.childId)}|${it.doseKey}|${it.status}|${it.doneDay}|${it.plannedDay}|${it.location}|${it.batchNo}|${it.note}|${it.updatedAt}|${photoMap[Photo.VACCINE to it.id]}" }
                .sorted().forEach { append("V:").append(it).append('\n') }
            p.vaccineOptions.map { "${ck(it.childId)}|${it.optionKey}|${it.updatedAt}" }
                .sorted().forEach { append("O:").append(it).append('\n') }
            p.diary.map { "${ck(it.childId)}|${it.syncId}|${it.effectiveCreatedAt()}|${it.title}|${it.content}|${it.milestone}|${it.updatedAt}|${photoMap[Photo.DIARY to it.id]}" }
                .sorted().forEach { append("D:").append(it).append('\n') }
            p.careLogs.map { "${ck(it.childId)}|${it.syncId}|${it.kind}|${it.start}|${it.end}|${it.amountMl}|${it.side}|${it.diaper}|${it.note}|${SolidFoodCodec.canonicalSignature(it.solidDetails)}|${it.updatedAt}" }
                .sorted().forEach { append("K:").append(it).append('\n') }
            p.medical.map { "${ck(it.childId)}|${it.syncId}|${it.day}|${it.kind}|${it.hospital}|${it.title}|${it.note}|${it.updatedAt}|${photoMap[Photo.MEDICAL to it.id]}" }
                .sorted().forEach { append("M:").append(it).append('\n') }
            p.tombstones.map { "${it.entityType}|${it.syncKey}|${it.deletedAt}" }
                .sorted().forEach { append("T:").append(it).append('\n') }
        }
    }
}
