package com.family.babygrowth.data.backup

import android.content.Context
import androidx.core.content.edit
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.CaptureTime
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.db.AppDatabase
import com.family.babygrowth.data.withCaptureFrom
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
import com.family.babygrowth.data.sync.FamilySyncMerger
import com.family.babygrowth.data.vaccine.VaccineCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// 重复引用数量改变后，旧序号不能再用于覆盖保留照片的拍摄时间。
data class CaptureKey(val owner: String, val path: String? = null, val ordinal: Int = 0, val count: Int = 1)

// 仅在同一轮设备头合并中保留，父日记最终存活之前不进入数据库或同步包。
data class PendingDiaryData(
    val captures: Map<CaptureKey, CaptureTime> = emptyMap(),
    val videos: List<DiaryVideo> = emptyList(),
    val comments: List<DiaryComment> = emptyList(),
    val entries: List<DiaryEntry> = emptyList(),
)

// 部分读取只推迟有丢失本机独有数据风险的删除和照片替换，发布仍使用原始远端版本。
internal fun BackupPayload.deferLocalDiaryDeletes(local: BackupPayload): BackupPayload {
    val childrenAt = local.children.associate { it.syncId to it.updatedAt }
    val diaryAt = local.diary.associate { it.syncId to it.updatedAt }
    val careAt = local.careLogs.associate { it.syncId to maxOf(it.updatedAt, it.solidDetails?.revisedAt ?: 0L) }
    val deletedChildren = tombstones.filter {
        it.entityType == SyncTombstone.CHILD && it.deletedAt > (childrenAt[it.syncKey] ?: Long.MAX_VALUE)
    }.map { it.syncKey }.toSet()
    val childIds = local.children.filter { it.syncId in deletedChildren }.map { it.id }.toSet()
    val ids = local.diary.filter { it.childId in childIds }.map { it.syncId }.toMutableSet()
    tombstones.filter { it.entityType == SyncTombstone.DIARY && it.deletedAt > (diaryAt[it.syncKey] ?: Long.MAX_VALUE) }
        .mapTo(ids) { it.syncKey }
    val videos = local.diaryVideos.filter { it.diarySyncId in ids }.map { it.syncId }.toSet()
    val comments = local.diaryComments.filter { it.diarySyncId in ids }.map { it.syncId }.toSet()

    // 跨轮不能依赖 transient 的拍摄时间。等设备头齐全后再应用移除照片的日记版本。
    val existing = local.diary.associate { it.id to it.syncId }
    val incoming = diary.associate { it.syncId to it.id }
    val counts = photos.filter { it.ownerType == Photo.DIARY }.groupingBy { it.ownerId to it.path }.eachCount().toMutableMap()
    val postpone = mutableSetOf<Long>()
    for (photo in local.photos) {
        if (photo.ownerType != Photo.DIARY) continue
        val owner = incoming[existing[photo.ownerId]] ?: continue
        val key = owner to photo.path
        val count = counts[key] ?: 0
        if (count == 0) postpone.add(owner) else counts[key] = count - 1
    }
    return copy(
        diary = diary.filterNot { it.id in postpone },
        photos = photos.filterNot { it.ownerType == Photo.DIARY && it.ownerId in postpone },
        tombstones = tombstones.filterNot {
            when (it.entityType) {
                SyncTombstone.CHILD -> it.syncKey in deletedChildren
                SyncTombstone.CARE -> it.deletedAt > (careAt[it.syncKey] ?: Long.MAX_VALUE)
                SyncTombstone.DIARY -> it.syncKey in ids
                SyncTombstone.DIARY_VIDEO -> it.syncKey in videos
                SyncTombstone.DIARY_COMMENT -> it.syncKey in comments
                else -> false
            }
        },
        pendingDiary = pendingDiary.copy(entries = pendingDiary.entries.filterNot { it.syncId in ids }),
    )
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class BackupPayload(
    val version: Int,
    val exportedAt: Long,
    val children: List<Child>,
    val growth: List<GrowthRecord>,
    val vaccinations: List<VaccinationRecord>,
    val vaccineOptions: List<ChildVaccineOption>,
    val diary: List<DiaryEntry>,
    val careLogs: List<CareLog>,
    val medical: List<MedicalRecord>,
    val photos: List<Photo>,
    val omittedPhotos: List<String> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
    val mediaMode: String = MEDIA_MODE_FULL,
    val teeth: List<ToothRecord> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val photoChecksums: Map<String, String> = emptyMap(),
    val checkupQuestions: List<CheckupQuestionEntity> = emptyList(),
    val hasCheckupQuestionsSection: Boolean = false,
    val diaryVideos: List<DiaryVideo> = emptyList(),
    val hasDiaryVideosSection: Boolean = false,
    val familyMembers: List<FamilyMember> = emptyList(),
    val hasFamilyMembersSection: Boolean = false,
    val diaryComments: List<DiaryComment> = emptyList(),
    val hasDiaryCommentsSection: Boolean = false,
    @Transient internal val pendingDiary: PendingDiaryData = PendingDiaryData(),
) {
    fun hasV39OnlyData(): Boolean =
        teeth.isNotEmpty() || medical.any { it.illnessDetails != null }

    fun hasV49OnlyData(): Boolean =
        checkupQuestions.isNotEmpty() ||
            medical.any { !it.linkedGrowthSyncId.isNullOrBlank() } ||
            tombstones.any { it.entityType == SyncTombstone.CHECKUP_QUESTION }

    fun hasV50VideoData(): Boolean =
        diaryVideos.isNotEmpty() ||
            tombstones.any { it.entityType == SyncTombstone.DIARY_VIDEO }

    fun hasV51FamilyData(): Boolean =
        children.any { it.avatarUpdatedAt != null } ||
        photos.any { it.ownerType == Photo.DIARY && it.capturedAt != null } ||
            diaryVideos.any { it.capturedAt != null } ||
            familyMembers.isNotEmpty() ||
            diaryComments.isNotEmpty() ||
            diary.any { it.authorUpdatedAt > 0L || !it.authorMemberSyncId.isNullOrBlank() || it.authorLabelSnapshot.isNotBlank() || it.createdAtUpdatedAt > 0L } ||
            medical.any { it.recordedByUpdatedAt > 0L || !it.recordedBySyncId.isNullOrBlank() || it.recordedBySnapshot.isNotBlank() } ||
            checkupQuestions.any { it.askedByUpdatedAt > 0L || !it.askedBySyncId.isNullOrBlank() || it.askedBySnapshot.isNotBlank() } ||
            tombstones.any { it.entityType == SyncTombstone.FAMILY_MEMBER || it.entityType == SyncTombstone.DIARY_COMMENT }

    companion object {
        const val CURRENT_VERSION = 7
        /**
         * 云同步 state.json.gz 维持协议版本 2：
         * v3.5–v4.9 端校验 version in 1..2 且开启 ignoreUnknownKeys，可平滑读取并忽略新字段；
         * WebDAV 另存独立 v39-ext-state.json.gz 与 v50-video-state.json.gz 保护扩展数据不被旧端覆盖；
         * 本地手动 .zip 备份统一写入 CURRENT_VERSION = 6，防止旧版误导入静默丢失高清视频与新字段。
         */
        const val CLOUD_SYNC_VERSION = 2
        const val MEDIA_MODE_FULL = "FULL"
        const val MEDIA_MODE_TEXT_ONLY = "TEXT_ONLY"
    }
}

data class ExportReport(
    val writtenPhotos: Int,
    val missingPhotos: List<String>,
    val mediaMode: String = BackupPayload.MEDIA_MODE_FULL,
    val totalBytesWritten: Long = 0L,
)

data class RestoreReport(
    val mediaMode: String,
    val summary: String,
    val childCount: Int,
    val diaryCount: Int,
    val extractedPhotoCount: Int,
    val preservedLocalPhotoCount: Int = 0,
    val unresolvedPhotoCount: Int = 0,
    val verifiedPhotoCount: Int = 0,
    val corruptedPhotoCount: Int = 0,
)

data class StagedRestore(
    val payload: BackupPayload,
    val stagedPhotosDir: File,
    val extractedPhotoCount: Int,
    val verifiedPhotoCount: Int = 0,
    val corruptedPhotos: List<String> = emptyList(),
)

data class BackupPreviewInfo(
    val previewToken: String,
    val exportedAt: Long,
    val mediaMode: String,
    val childNames: List<String>,
    val childCount: Int,
    val careCount: Int,
    val diaryCount: Int,
    val growthCount: Int,
    val vaccineCount: Int,
    val medicalCount: Int,
    val toothCount: Int,
    val questionCount: Int,
    val videoCount: Int = 0,
    val memberCount: Int = 0,
    val commentCount: Int = 0,
    val extractedPhotoCount: Int,
    val verifiedPhotoCount: Int,
    val corruptedPhotoCount: Int,
    val hasPhotoChecksums: Boolean,
    val preservedLocalPhotoCount: Int,
    val missingPhotoCount: Int,
    val preservedLocalQuestionCount: Int,
)

object BackupCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val compactJson = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    const val MAX_MANIFEST_BYTES = 20L * 1024 * 1024
    const val DEFAULT_MAX_PHOTO_BYTES = 25L * 1024 * 1024
    const val DEFAULT_MAX_ENTRIES = StorageBudgetPolicy.MAX_ZIP_ENTRIES

    fun referencedPhotoPaths(payload: BackupPayload): List<String> =
        (payload.photos.map { it.path } + payload.children.mapNotNull { it.avatarPath }).distinct()

    fun referencedVideoPaths(payload: BackupPayload): List<String> =
        payload.diaryVideos.flatMap { v ->
            listOfNotNull(
                v.videoPath.takeIf { it.isNotBlank() },
                v.posterPath.takeIf { it.isNotBlank() },
            )
        }.distinct()

    fun referencedAvatarPaths(payload: BackupPayload): List<String> =
        payload.familyMembers.mapNotNull { it.avatarPath?.takeIf { p -> p.isNotBlank() } }.distinct()

    fun referencedMediaPaths(payload: BackupPayload): List<String> =
        (referencedPhotoPaths(payload) + referencedVideoPaths(payload) + referencedAvatarPaths(payload)).distinct()

    internal fun unreferencedMedia(
        candidates: Set<String>,
        photos: List<Photo>,
        children: List<Child>,
        videos: List<DiaryVideo>,
        members: List<FamilyMember>,
    ): Set<String> = candidates.toMutableSet().apply {
        photos.forEach { remove(it.path) }
        children.forEach { remove(it.avatarPath) }
        videos.forEach { video ->
            remove(video.videoPath)
            remove(video.posterPath)
        }
        members.forEach { remove(it.avatarPath) }
    }

    /** 恢复前校验主键唯一性与外键引用完整性，防止损坏包在 Room 事务阶段才回滚 */
    fun validatePayloadIntegrity(payload: BackupPayload) {
        val childIds = HashSet<Long>(payload.children.size)
        val childSyncIds = HashSet<String>(payload.children.size)
        for (c in payload.children) {
            require(c.syncId.isBlank() || childSyncIds.add(c.syncId)) { "备份包包含重复的宝宝同步标识" }
            if (!childIds.add(c.id)) {
                throw IllegalArgumentException("备份包包含重复的宝宝主键 (${c.id})")
            }
        }
        fun requireValidChild(owner: String, childId: Long) {
            if (childId !in childIds) {
                throw IllegalArgumentException("备份包 $owner 引用了不存在的宝宝 ($childId)")
            }
        }
        payload.growth.forEach { requireValidChild("生长记录", it.childId) }
        payload.vaccinations.forEach { requireValidChild("疫苗记录", it.childId) }
        payload.vaccineOptions.forEach { requireValidChild("自费疫苗配置", it.childId) }
        payload.diary.forEach { requireValidChild("成长日记", it.childId) }
        payload.careLogs.forEach { requireValidChild("照护记录", it.childId) }
        payload.medical.forEach { requireValidChild("体检就医记录", it.childId) }
        payload.teeth.forEach { requireValidChild("乳牙记录", it.childId) }
        payload.checkupQuestions.forEach { requireValidChild("待问问题", it.childId) }
        val questionSyncIds = HashSet<String>(payload.checkupQuestions.size)
        for (q in payload.checkupQuestions) {
            if (q.syncId.isNotBlank() && !questionSyncIds.add(q.syncId)) {
                throw IllegalArgumentException("备份包包含重复的待问问题标识 (${q.syncId})")
            }
        }
        payload.diaryVideos.forEach { requireValidChild("日记视频", it.childId) }
        val videoSyncIds = HashSet<String>(payload.diaryVideos.size)
        for (v in payload.diaryVideos) {
            if (v.syncId.isNotBlank() && !videoSyncIds.add(v.syncId)) {
                throw IllegalArgumentException("备份包包含重复的视频标识 (${v.syncId})")
            }
            if (!PhotoStore.isValidVideoPath(v.videoPath)) {
                throw IllegalArgumentException("备份包包含非法视频路径 (${v.videoPath})")
            }
            if (v.posterPath.isNotBlank() && !PhotoStore.isValidMediaPath(v.posterPath)) {
                throw IllegalArgumentException("备份包包含非法视频封面路径 (${v.posterPath})")
            }
        }
        val memberSyncIds = HashSet<String>(payload.familyMembers.size)
        for (m in payload.familyMembers) {
            if (m.syncId.isBlank() || !memberSyncIds.add(m.syncId)) {
                throw IllegalArgumentException("备份包包含非法或重复的家庭成员标识 (${m.syncId})")
            }
            if (!m.avatarPath.isNullOrBlank() && !PhotoStore.isValidAvatarPath(m.avatarPath)) {
                throw IllegalArgumentException("备份包包含非法成员头像路径 (${m.avatarPath})")
            }
        }
        payload.diaryComments.forEach { requireValidChild("日记评论", it.childId) }
        val diaryChildBySyncId = payload.diary
            .filter { it.syncId.isNotBlank() }
            .associate { it.syncId to it.childId }
        val commentSyncIds = HashSet<String>(payload.diaryComments.size)
        for (c in payload.diaryComments) {
            if (c.syncId.isNotBlank() && !commentSyncIds.add(c.syncId)) {
                throw IllegalArgumentException("备份包包含重复的评论标识 (${c.syncId})")
            }
            if (c.diarySyncId.isBlank() || diaryChildBySyncId[c.diarySyncId] != c.childId) {
                throw IllegalArgumentException("备份包包含无效的日记评论引用 (${c.diarySyncId})")
            }
        }
    }

    /** 将纯结构化数据编码为紧凑 gzip 字节流（用于分离增量云同步，体积通常仅 5–30 KB，保持 CLOUD_SYNC_VERSION 兼容 v3.5 混合同步） */
    fun encodePayloadGzip(payload: BackupPayload): ByteArray {
        val normalized = payload.copy(
            version = BackupPayload.CLOUD_SYNC_VERSION,
            mediaMode = BackupPayload.MEDIA_MODE_FULL,
            photoChecksums = emptyMap(),
        )
        val rawBytes = compactJson.encodeToString(normalized).toByteArray(Charsets.UTF_8)
        if (rawBytes.size > MAX_MANIFEST_BYTES) {
            throw IllegalArgumentException("同步数据清单超出大小限制 (${rawBytes.size} bytes)")
        }
        val baos = ByteArrayOutputStream(minOf(rawBytes.size, 32 * 1024))
        GZIPOutputStream(baos).use { it.write(rawBytes) }
        return baos.toByteArray()
    }

    /** 解码并校验纯数据 gzip 流（强制限制解压后最大字节数，防御异常压缩包，且拒收仅文字手动备份语义） */
    fun decodePayloadGzip(input: InputStream, maxBytes: Long = MAX_MANIFEST_BYTES): BackupPayload {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        GZIPInputStream(input).use { gzis ->
            while (true) {
                val n = gzis.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    throw IllegalArgumentException("同步数据清单超出大小限制")
                }
                baos.write(buf, 0, n)
            }
        }
        val parsed = compactJson.decodeFromString<BackupPayload>(baos.toString(Charsets.UTF_8.name()))
        if (parsed.version !in 1..BackupPayload.CURRENT_VERSION) {
            throw IllegalArgumentException("不支持的同步数据版本 (${parsed.version})")
        }
        if (parsed.mediaMode != BackupPayload.MEDIA_MODE_FULL) {
            throw IllegalArgumentException("云同步不支持仅文字备份格式 (${parsed.mediaMode})")
        }
        for (path in referencedPhotoPaths(parsed)) {
            if (!PhotoStore.isValidRelativePath(path)) {
                throw IllegalArgumentException("同步清单包含非法照片路径: $path")
            }
        }
        validatePayloadIntegrity(parsed)
        return parsed
    }

    fun writeZip(
        payload: BackupPayload,
        photoReader: (String) -> File?,
        output: OutputStream,
        includePhotos: Boolean = true,
        maxPhotoBytes: Long = DEFAULT_MAX_PHOTO_BYTES,
        maxTotalBytes: Long? = null,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
    ): ExportReport {
        val allRefs = referencedMediaPaths(payload)
        val validFiles = mutableListOf<Pair<String, File>>()
        val missing = mutableListOf<String>()
        var totalPhotoBytes = 0L

        if (includePhotos) {
            for (path in allRefs) {
                val isVideo = PhotoStore.isValidVideoPath(path)
                if (!PhotoStore.isValidMediaPath(path)) {
                    missing.add(path)
                    continue
                }
                val file = photoReader(path)
                if (file == null || !file.exists() || !file.isFile) {
                    missing.add(path)
                    continue
                }
                val size = file.length()
                val limit = if (isVideo) PhotoStore.MAX_VIDEO_BYTES else maxPhotoBytes
                if (size > limit) {
                    throw IllegalArgumentException("媒体文件过大（${size / 1024 / 1024} MB，上限 ${limit / 1024 / 1024} MB）：$path")
                }
                totalPhotoBytes += size
                validFiles.add(path to file)
            }
        }

        val totalEntries = 1 + validFiles.size
        if (totalEntries > maxEntries) {
            throw IllegalArgumentException("备份压缩包条目数超出上限（$maxEntries），请改用「仅文字轻量备份」或清理冗余附件")
        }

        val mediaMode = if (includePhotos) BackupPayload.MEDIA_MODE_FULL else BackupPayload.MEDIA_MODE_TEXT_ONLY
        val buf = ByteArray(8192)
        var actualWritten = 0L
        val computedChecksums = LinkedHashMap<String, String>(validFiles.size)

        ZipOutputStream(output).use { zos ->
            // 先流式写入全部照片并边写边算 SHA-256，确保清单里的校验和与写入 ZIP 的字节严格一致
            for ((path, file) in validFiles) {
                val md = MessageDigest.getInstance("SHA-256")
                val entryLimit = if (PhotoStore.isValidVideoPath(path)) PhotoStore.MAX_VIDEO_BYTES else maxPhotoBytes
                zos.putNextEntry(ZipEntry(path))
                var fileWritten = 0L
                file.inputStream().use { ins ->
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        fileWritten += n
                        actualWritten += n
                        if (fileWritten > entryLimit) {
                            throw IllegalArgumentException("媒体文件超出单文件大小上限：$path")
                        }
                        if (maxTotalBytes != null && actualWritten > maxTotalBytes) {
                            throw IllegalArgumentException("备份写入超出可用空间预算，已中止导出")
                        }
                        md.update(buf, 0, n)
                        zos.write(buf, 0, n)
                    }
                }
                zos.closeEntry()
                computedChecksums[path] = md.digest().joinToString("") { "%02x".format(it) }
            }

            val finalPayload = payload.copy(
                version = BackupPayload.CURRENT_VERSION,
                omittedPhotos = if (includePhotos) missing else emptyList(),
                mediaMode = mediaMode,
                photoChecksums = if (includePhotos) computedChecksums else emptyMap(),
            )
            val manifestBytes = json.encodeToString(finalPayload).toByteArray(Charsets.UTF_8)
            if (manifestBytes.size > MAX_MANIFEST_BYTES) {
                throw IllegalArgumentException("备份清单超出大小上限（${MAX_MANIFEST_BYTES / 1024 / 1024} MB）")
            }
            actualWritten += manifestBytes.size
            if (maxTotalBytes != null && actualWritten > maxTotalBytes) {
                throw IllegalArgumentException("目标存储剩余空间不足（约需 ${actualWritten / 1024 / 1024} MB），请清理空间或改用「仅文字轻量备份」")
            }
            zos.putNextEntry(ZipEntry("data.json"))
            zos.write(manifestBytes)
            zos.closeEntry()
        }
        return ExportReport(
            writtenPhotos = validFiles.size,
            missingPhotos = if (includePhotos) missing else emptyList(),
            mediaMode = mediaMode,
            totalBytesWritten = actualWritten,
        )
    }

    fun extractZipToStaging(
        input: InputStream,
        stagingRoot: File,
        maxPhotoBytes: Long = DEFAULT_MAX_PHOTO_BYTES,
        maxTotalBytes: Long? = null,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        availableSpaceProvider: () -> Long = { StorageBudgetPolicy.usableSpaceBytes(stagingRoot) },
    ): StagedRestore {
        val stagedPhotosDir = File(stagingRoot, "photos").apply { mkdirs() }
        val canonicalPhotosDir = stagedPhotosDir.canonicalFile
        val stagedVideosDir = File(stagingRoot, "videos").apply { mkdirs() }
        val canonicalVideosDir = stagedVideosDir.canonicalFile
        val stagedAvatarsDir = File(stagingRoot, "avatars").apply { mkdirs() }
        val canonicalAvatarsDir = stagedAvatarsDir.canonicalFile
        val effectiveBudget = maxTotalBytes ?: StorageBudgetPolicy.computeExtractBudgetBytes(availableSpaceProvider())
        val enforceLiveHeadroom = maxTotalBytes == null
        if (effectiveBudget <= 0L) {
            throw IllegalArgumentException("本机可用存储空间不足（需至少保留 160 MB 安全余量），已取消恢复")
        }

        var payload: BackupPayload? = null
        var totalBytes = 0L
        var lastSpaceCheckAt = 0L
        var entryCount = 0
        val seenEntries = HashSet<String>()
        val extractedPaths = mutableSetOf<String>()
        val extractedHashes = HashMap<String, String>()
        val buffer = ByteArray(8192)

        fun accountBytes(delta: Int) {
            totalBytes += delta
            if (totalBytes > effectiveBudget) {
                throw IllegalArgumentException("备份解压体积超出本机可用空间预算，已取消恢复")
            }
            if (enforceLiveHeadroom && totalBytes - lastSpaceCheckAt >= StorageBudgetPolicy.RECHECK_INTERVAL_BYTES) {
                lastSpaceCheckAt = totalBytes
                if (!StorageBudgetPolicy.hasMinimumHeadroom(availableSpaceProvider())) {
                    throw IllegalArgumentException("恢复过程中本机可用存储空间不足，已安全中止")
                }
            }
        }

        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > maxEntries) {
                    throw IllegalArgumentException("备份压缩包条目数超出上限（$maxEntries）")
                }
                val name = entry.name
                if (!seenEntries.add(name)) {
                    throw IllegalArgumentException("备份压缩包包含重复条目: $name")
                }
                if (entry.isDirectory) {
                    // 目录条目不得夹带数据，且同样计入解压字节上限，防止畸形压缩包绕过体积限制
                    while (true) {
                        val n = zis.read(buffer)
                        if (n <= 0) break
                        accountBytes(n)
                        throw IllegalArgumentException("备份目录条目包含异常数据: $name")
                    }
                } else {
                    when {
                        name == "data.json" -> {
                            val baos = ByteArrayOutputStream()
                            var entryBytes = 0L
                            while (true) {
                                val n = zis.read(buffer)
                                if (n <= 0) break
                                entryBytes += n
                                accountBytes(n)
                                if (entryBytes > MAX_MANIFEST_BYTES) {
                                    throw IllegalArgumentException("备份清单超出大小限制")
                                }
                                baos.write(buffer, 0, n)
                            }
                            payload = json.decodeFromString<BackupPayload>(baos.toString(Charsets.UTF_8.name()))
                        }

                        name.startsWith("photos/") -> {
                            if (!PhotoStore.isValidRelativePath(name)) {
                                throw IllegalArgumentException("备份中包含非法附件路径: $name")
                            }
                            val target = File(stagingRoot, name).canonicalFile
                            if (target.parentFile != canonicalPhotosDir) {
                                throw IllegalArgumentException("附件路径越界: $name")
                            }
                            var entryBytes = 0L
                            val md = MessageDigest.getInstance("SHA-256")
                            target.outputStream().use { fos ->
                                while (true) {
                                    val n = zis.read(buffer)
                                    if (n <= 0) break
                                    entryBytes += n
                                    accountBytes(n)
                                    if (entryBytes > maxPhotoBytes) {
                                        throw IllegalArgumentException("备份附件超出大小限制")
                                    }
                                    md.update(buffer, 0, n)
                                    fos.write(buffer, 0, n)
                                }
                            }
                            extractedPaths.add(name)
                            extractedHashes[name] = md.digest().joinToString("") { "%02x".format(it) }
                        }

                        name.startsWith("videos/") -> {
                            if (!PhotoStore.isValidVideoPath(name)) {
                                throw IllegalArgumentException("备份中包含非法视频路径: $name")
                            }
                            val target = File(stagingRoot, name).canonicalFile
                            if (target.parentFile != canonicalVideosDir) {
                                throw IllegalArgumentException("视频路径越界: $name")
                            }
                            var entryBytes = 0L
                            val md = MessageDigest.getInstance("SHA-256")
                            target.outputStream().use { fos ->
                                while (true) {
                                    val n = zis.read(buffer)
                                    if (n <= 0) break
                                    entryBytes += n
                                    accountBytes(n)
                                    if (entryBytes > PhotoStore.MAX_VIDEO_BYTES) {
                                        throw IllegalArgumentException("备份视频超出大小限制（80 MB）")
                                    }
                                    md.update(buffer, 0, n)
                                    fos.write(buffer, 0, n)
                                }
                            }
                            extractedPaths.add(name)
                            extractedHashes[name] = md.digest().joinToString("") { "%02x".format(it) }
                        }

                        name.startsWith("avatars/") -> {
                            if (!PhotoStore.isValidAvatarPath(name)) {
                                throw IllegalArgumentException("备份中包含非法成员头像路径: $name")
                            }
                            val target = File(stagingRoot, name).canonicalFile
                            if (target.parentFile != canonicalAvatarsDir) {
                                throw IllegalArgumentException("成员头像路径越界: $name")
                            }
                            var entryBytes = 0L
                            val md = MessageDigest.getInstance("SHA-256")
                            target.outputStream().use { fos ->
                                while (true) {
                                    val n = zis.read(buffer)
                                    if (n <= 0) break
                                    entryBytes += n
                                    accountBytes(n)
                                    if (entryBytes > PhotoStore.MAX_AVATAR_BYTES) {
                                        throw IllegalArgumentException("备份成员头像超出大小限制（10 MB）")
                                    }
                                    md.update(buffer, 0, n)
                                    fos.write(buffer, 0, n)
                                }
                            }
                            extractedPaths.add(name)
                            extractedHashes[name] = md.digest().joinToString("") { "%02x".format(it) }
                        }

                        else -> {
                            throw IllegalArgumentException("备份压缩包包含未识别的条目: $name")
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val parsed = payload ?: throw IllegalArgumentException("备份文件缺少 data.json")
        if (parsed.version !in 1..BackupPayload.CURRENT_VERSION) {
            throw IllegalArgumentException("不支持的备份版本 (${parsed.version})")
        }
        val mediaMode = if (parsed.version < 3) BackupPayload.MEDIA_MODE_FULL else parsed.mediaMode
        if (mediaMode != BackupPayload.MEDIA_MODE_FULL && mediaMode != BackupPayload.MEDIA_MODE_TEXT_ONLY) {
            throw IllegalArgumentException("不支持的备份媒体模式 ($mediaMode)")
        }
        val normalizedPayload = parsed.copy(mediaMode = mediaMode)
        if (mediaMode == BackupPayload.MEDIA_MODE_TEXT_ONLY && extractedPaths.isNotEmpty()) {
            throw IllegalArgumentException("仅文字备份包不应包含照片文件，已拒绝导入")
        }
        val declaredOmitted = normalizedPayload.omittedPhotos.toSet()
        for (path in referencedMediaPaths(normalizedPayload)) {
            if (!PhotoStore.isValidMediaPath(path)) {
                throw IllegalArgumentException("备份清单包含非法媒体路径: $path")
            }
            if (mediaMode == BackupPayload.MEDIA_MODE_FULL && path !in extractedPaths && path !in declaredOmitted) {
                throw IllegalArgumentException("备份文件不完整，缺少媒体文件：$path（可能传输中断或压缩包已损坏）")
            }
        }
        if (enforceLiveHeadroom && !StorageBudgetPolicy.hasMinimumHeadroom(availableSpaceProvider())) {
            throw IllegalArgumentException("解压完成后本机可用存储空间低于安全余量（160 MB），已取消恢复")
        }
        var verifiedCount = 0
        if (mediaMode == BackupPayload.MEDIA_MODE_FULL && normalizedPayload.photoChecksums.isNotEmpty()) {
            val shaRegex = Regex("^[0-9a-fA-F]{64}$")
            // 若清单携带校验和，则所有解出的照片均须覆盖且 SHA-256 完全匹配，失败即在 staging 阶段中止以保护本机数据
            for ((path, actualHex) in extractedHashes) {
                val expectedHex = normalizedPayload.photoChecksums[path]
                    ?: throw IllegalArgumentException("备份校验清单不完整，缺少照片校验和：$path，已中止恢复以保护本机数据")
                if (!shaRegex.matches(expectedHex)) {
                    throw IllegalArgumentException("备份照片校验和格式无效：$path，已中止恢复")
                }
                if (!actualHex.equals(expectedHex, ignoreCase = true)) {
                    throw IllegalArgumentException("备份照片校验失败：$path（文件可能已损坏或被篡改），已中止恢复以保护本机数据")
                }
                verifiedCount++
            }
        }
        validatePayloadIntegrity(normalizedPayload)
        return StagedRestore(
            payload = normalizedPayload,
            stagedPhotosDir = stagedPhotosDir,
            extractedPhotoCount = extractedPaths.size,
            verifiedPhotoCount = verifiedCount,
            corruptedPhotos = emptyList(),
        )
    }
}

class BackupManager(
    private val context: Context,
    private val db: AppDatabase,
    private val photoStore: PhotoStore,
    private val prefs: AppPrefs,
    private val mediaSourceStore: com.family.babygrowth.data.ImportedMediaSourceStore? = null,
) {
    private val mediaCleanup = context.getSharedPreferences("pending_media_cleanup", Context.MODE_PRIVATE)

    internal fun pendingMediaDeletes(targetKey: String) =
        mediaCleanup.getStringSet(targetKey, null).orEmpty()

    private val pendingPreviews = java.util.concurrent.ConcurrentHashMap<String, StagedRestore>()

    fun hasPendingRestoreMarkersSync(): Boolean =
        RestorePhotoSwapJournal.markerFile(photoStore.rootDir).exists() || cursorResetMarkerFile().exists()

    fun cleanupStalePreviewDirs(maxAgeMillis: Long = 0L) {
        RestorePhotoSwapJournal.cleanupStalePreviewDirs(photoStore.rootDir, maxAgeMillis = maxAgeMillis)
    }

    /** 严格只读快照（不触发任何 DB 写入或旧记录 syncId 补写），供首页判断未同步更改使用 */
    suspend fun buildReadOnlyPayload(): BackupPayload = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val dao = db.dao()
            BackupPayload(
                version = BackupPayload.CURRENT_VERSION,
                exportedAt = now,
                children = dao.childrenNow(),
                growth = dao.allGrowth(),
                vaccinations = dao.allVaccinations(),
                vaccineOptions = dao.allOptions(),
                diary = dao.allDiary(),
                careLogs = dao.allCare(),
                medical = dao.allMedical(),
                photos = dao.allPhotos(),
                tombstones = dao.allTombstones(),
                teeth = dao.allTeeth(),
                checkupQuestions = dao.allCheckupQuestions(),
                hasCheckupQuestionsSection = true,
                diaryVideos = dao.allDiaryVideos(),
                hasDiaryVideosSection = true,
                familyMembers = dao.allFamilyMembers(),
                hasFamilyMembersSection = true,
                diaryComments = dao.allDiaryComments(),
                hasDiaryCommentsSection = true,
            )
        }
    }

    /** 补齐历史旧记录的 syncId，并在单一事务快照中读取全部表 */
    suspend fun buildPayload(): BackupPayload = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.withTransaction { buildPayloadInTransaction(now) }
    }

    private suspend fun buildPayloadInTransaction(now: Long): BackupPayload {
        val dao = db.dao()
        val children = dao.childrenNow().map { c ->
            if (c.syncId.isBlank()) {
                val fixed = c.copy(syncId = UUID.randomUUID().toString(), updatedAt = c.updatedAt.takeIf { it > 0 } ?: now)
                dao.upsertChild(fixed)
                fixed
            } else c
        }
        val growth = dao.allGrowth().map { g ->
            if (g.syncId.isBlank()) {
                val fixed = g.copy(syncId = UUID.randomUUID().toString(), updatedAt = g.updatedAt.takeIf { it > 0 } ?: now)
                dao.upsertGrowth(fixed)
                fixed
            } else g
        }
        val vaccinations = dao.allVaccinations().map { v ->
            if (v.syncId.isBlank()) {
                val fixed = v.copy(syncId = UUID.randomUUID().toString(), updatedAt = v.updatedAt.takeIf { it > 0 } ?: now)
                dao.upsertVaccination(fixed)
                fixed
            } else v
        }
        val diary = dao.allDiary().map { d ->
            val resolvedCreatedAt = d.effectiveCreatedAt()
            if (d.syncId.isBlank() || d.createdAt <= 0L) {
                val fixed = d.copy(
                    syncId = d.syncId.ifBlank { UUID.randomUUID().toString() },
                    time = resolvedCreatedAt,
                    createdAt = resolvedCreatedAt,
                    updatedAt = d.updatedAt.takeIf { it > 0 } ?: now,
                )
                dao.upsertDiary(fixed)
                fixed
            } else d
        }
        val care = dao.allCare().map { c ->
            if (c.syncId.isBlank()) {
                val fixed = c.copy(syncId = UUID.randomUUID().toString(), updatedAt = c.updatedAt.takeIf { it > 0 } ?: now)
                dao.upsertCare(fixed)
                fixed
            } else c
        }
        val medical = dao.allMedical().map { m ->
            if (m.syncId.isBlank()) {
                val fixed = m.copy(syncId = UUID.randomUUID().toString(), updatedAt = m.updatedAt.takeIf { it > 0 } ?: now)
                dao.upsertMedical(fixed)
                fixed
            } else m
        }
        val teeth = dao.allTeeth().map { t ->
            if (t.syncId.isBlank()) {
                val fixed = t.copy(syncId = UUID.randomUUID().toString(), updatedAt = t.updatedAt.takeIf { it > 0 } ?: now)
                dao.upsertTooth(fixed)
                fixed
            } else t
        }
        val checkupQuestions = dao.allCheckupQuestions().map { q ->
            if (q.syncId.isBlank()) {
                val fixed = q.copy(syncId = UUID.randomUUID().toString(), updatedAt = q.updatedAt.takeIf { it > 0 } ?: now)
                dao.upsertCheckupQuestion(fixed)
                fixed
            } else q
        }
        return BackupPayload(
            version = BackupPayload.CURRENT_VERSION,
            exportedAt = now,
            children = children,
            growth = growth,
            vaccinations = vaccinations,
            vaccineOptions = dao.allOptions(),
            diary = diary,
            careLogs = care,
            medical = medical,
            photos = dao.allPhotos(),
            tombstones = dao.allTombstones(),
            teeth = teeth,
            checkupQuestions = checkupQuestions,
            hasCheckupQuestionsSection = true,
            diaryVideos = dao.allDiaryVideos(),
            hasDiaryVideosSection = true,
            familyMembers = dao.allFamilyMembers(),
            hasFamilyMembersSection = true,
            diaryComments = dao.allDiaryComments(),
            hasDiaryCommentsSection = true,
        )
    }

    /** 列出本机实际存在的引用照片，用于计算同步内容指纹与增量上传 */
    fun existingReferencedPhotos(payload: BackupPayload): Set<String> =
        BackupCodec.referencedPhotoPaths(payload).filter { rel ->
            val f = photoStore.fileOfOrNull(rel)
            f != null && f.exists() && f.isFile
        }.toSet()

    /** 列出本机实际存在的引用视频与封面海报路径 */
    fun existingReferencedVideos(payload: BackupPayload): Set<String> =
        BackupCodec.referencedVideoPaths(payload).filter { rel ->
            val f = photoStore.fileOfOrNull(rel)
            f != null && f.exists() && f.isFile && f.length() > 0L
        }.toSet()

    /** 列出本机实际存在的引用家庭成员自定义头像路径 */
    fun existingReferencedAvatars(payload: BackupPayload): Set<String> =
        BackupCodec.referencedAvatarPaths(payload).filter { rel ->
            val f = photoStore.fileOfOrNull(rel)
            f != null && f.exists() && f.isFile && f.length() > 0L
        }.toSet()

    /** 列出数据库已引用但本机尚未落盘的照片路径，用于增量按需下载 */
    fun missingReferencedPhotos(payload: BackupPayload): List<String> =
        BackupCodec.referencedPhotoPaths(payload).filter { rel ->
            val f = photoStore.fileOfOrNull(rel)
            f == null || !f.exists() || !f.isFile || f.length() <= 0L
        }

    /** 列出数据库已引用但本机尚未落盘的视频与海报路径 */
    fun missingReferencedVideos(payload: BackupPayload): List<String> =
        BackupCodec.referencedVideoPaths(payload).filter { rel ->
            val f = photoStore.fileOfOrNull(rel)
            f == null || !f.exists() || !f.isFile || f.length() <= 0L
        }

    /** 列出数据库已引用但本机尚未落盘的家庭成员头像路径 */
    fun missingReferencedAvatars(payload: BackupPayload): List<String> =
        BackupCodec.referencedAvatarPaths(payload).filter { rel ->
            val f = photoStore.fileOfOrNull(rel)
            f == null || !f.exists() || !f.isFile || f.length() <= 0L
        }

    fun photoFileOrNull(relativePath: String): File? = photoStore.fileOfOrNull(relativePath)

    fun notifyAvatarDownloaded() {
        photoStore.notifyAvatarDownloaded()
    }

    fun notifyMediaDownloaded(relativePath: String? = null) {
        photoStore.notifyMediaDownloaded(relativePath)
    }

    fun sha256OfMediaCached(relativePath: String, file: File): String = photoStore.sha256OfCached(relativePath, file)

    fun clearMediaShaCache() = photoStore.clearShaCache()

    /**
     * 在单一写事务内重新读取本机最新数据并与远端合并：
     * 1. 杜绝下载期间的新增本地记录被旧快照覆盖；
     * 2. 无论数据库行是否变更，只要本机缺少云端拥有的照片文件就先补齐，避免后续上传把云端原图冲掉；
     * 3. 仅清理本次合并确实从数据库移除的旧照片，绝不误删正在编辑中的草稿照片。
     */
    suspend fun reconcileAndApplyRemoteMerge(
        remotePayload: BackupPayload,
        remoteStagedPhotosDir: File?,
        onCommitted: ((before: BackupPayload, after: BackupPayload) -> Unit)? = null,
        cleanupTarget: String? = null,
        additionalStagedDirs: List<File> = emptyList(),
        incompleteHeads: Boolean = false,
    ): com.family.babygrowth.data.sync.FamilyMergeResult = withContext(Dispatchers.IO + NonCancellable) {
        val now = System.currentTimeMillis()
        var removedPhotos: Set<String> = emptySet()
        var nextActiveId: Long? = null
        var copiedAnyMedia = false
        var committedBefore: BackupPayload? = null

        val result = try {
            db.withTransaction {
            val freshLocal = buildPayloadInTransaction(now)
            committedBefore = freshLocal
            val currentActiveSyncId = prefs.activeChildId.value?.let { id ->
                freshLocal.children.firstOrNull { it.id == id }?.syncId
            }
            val effectiveRemote = if (incompleteHeads) remotePayload.deferLocalDiaryDeletes(freshLocal) else remotePayload
            val mergeRes = com.family.babygrowth.data.sync.FamilySyncMerger.merge(freshLocal, effectiveRemote, now)
            val mergedNeeded = BackupCodec.referencedMediaPaths(mergeRes.merged).toSet()
            val oldLocalRefs = BackupCodec.referencedMediaPaths(freshLocal).toSet()
            removedPhotos = oldLocalRefs - mergedNeeded
            // 先记录再提交。即使事务回滚，下次完整同步也会核对当前引用再删除。
            if (mergeRes.localNeedsUpdate && cleanupTarget != null && removedPhotos.isNotEmpty()) {
                val pending = pendingMediaDeletes(cleanupTarget) + removedPhotos
                mediaCleanup.edit(commit = true) { putStringSet(cleanupTarget, pending) }
            }

            // 独立补齐本机缺失的云端附件（先写 .part 再原子重命名，防空间不足留下残缺文件）
            val stagedDirs = listOfNotNull(remoteStagedPhotosDir) + additionalStagedDirs
            if (stagedDirs.isNotEmpty()) {
                for (relPath in mergedNeeded) {
                    val localFile = photoStore.fileOfOrNull(relPath) ?: continue
                    val localValid = localFile.exists() && localFile.isFile && localFile.length() > 0L
                    if (!localValid) {
                        val remoteFile = stagedDirs.firstNotNullOfOrNull { dir ->
                            val rootFile = dir.parentFile?.let { File(it, relPath) }
                            val photoFile = if (relPath.startsWith("photos/")) File(dir, relPath.removePrefix("photos/")) else null
                            listOfNotNull(rootFile, photoFile).firstOrNull { it.isFile && it.length() > 0L }
                        }
                        if (remoteFile != null) {
                            localFile.parentFile?.mkdirs()
                            val tmpFile = File(localFile.parentFile, "${localFile.name}.part")
                            try {
                                remoteFile.copyTo(tmpFile, overwrite = true)
                                if (!tmpFile.renameTo(localFile)) {
                                    throw IllegalStateException("无法原子落盘恢复媒体：${localFile.name}")
                                }
                                copiedAnyMedia = true
                            } catch (t: Throwable) {
                                tmpFile.delete()
                                throw t
                            }
                        }
                    }
                }
            }

            if (mergeRes.localNeedsUpdate) {
                db.clearAllTables()
                val dao = db.dao()
                dao.insertChildren(mergeRes.merged.children)
                dao.insertGrowth(mergeRes.merged.growth)
                dao.insertVaccinations(mergeRes.merged.vaccinations)
                dao.insertOptions(mergeRes.merged.vaccineOptions)
                dao.insertDiary(mergeRes.merged.diary)
                dao.insertCare(mergeRes.merged.careLogs)
                dao.insertMedical(mergeRes.merged.medical)
                dao.insertTeeth(mergeRes.merged.teeth)
                dao.insertCheckupQuestions(mergeRes.merged.checkupQuestions)
                dao.insertDiaryVideos(mergeRes.merged.diaryVideos)
                dao.insertFamilyMembers(mergeRes.merged.familyMembers)
                dao.insertDiaryComments(mergeRes.merged.diaryComments)
                dao.insertPhotos(mergeRes.merged.photos)
                dao.insertTombstones(mergeRes.merged.tombstones)
                nextActiveId = mergeRes.merged.children.firstOrNull { it.syncId == currentActiveSyncId }?.id
                    ?: mergeRes.merged.children.firstOrNull()?.id
            }

            // 若云端清单声明了 omittedPhotos 但本机实际拥有这些照片文件，主动回传修复云端
            val localCanHealRemote = remotePayload.omittedPhotos.any { rel ->
                rel in mergedNeeded && photoStore.fileOfOrNull(rel)?.exists() == true
            }
            if (localCanHealRemote && !mergeRes.remoteNeedsUpdate) {
                mergeRes.copy(remoteNeedsUpdate = true)
            } else {
                mergeRes
            }
        }
        } finally {
            if (copiedAnyMedia) {
                photoStore.notifyMediaDownloaded()
            }
        }

        if (result.localNeedsUpdate) {
            prefs.setActiveChildId(nextActiveId)
            // 仅删除本次合并中确实被移除的旧引用照片，不扫描删除未保存的编辑器草稿照片，并同步清理本机来源索引
            if (cleanupTarget == null) deleteRemovedMedia(removedPhotos)
            committedBefore?.let { before ->
                runCatching { onCommitted?.invoke(before, result.merged) }
            }
        }

        result
    }

    private suspend fun deleteRemovedMedia(paths: Set<String>) {
        if (paths.isEmpty()) return
        paths.forEach { photoStore.delete(it) }
        mediaSourceStore?.removePaths(paths)
    }

    // 多设备同步期间用户仍能编辑，删除前在写事务内复核当前引用。
    internal suspend fun finishMediaDeletes(targetKey: String) {
        val candidates = pendingMediaDeletes(targetKey)
        if (candidates.isEmpty()) return
        db.withTransaction {
            val dao = db.dao()
            val remaining = BackupCodec.unreferencedMedia(
                candidates, dao.allPhotos(), dao.childrenNow(), dao.allDiaryVideos(), dao.allFamilyMembers(),
            )
            deleteRemovedMedia(remaining)
            val failed = remaining.filterTo(mutableSetOf()) { photoStore.fileOfOrNull(it)?.exists() == true }
            mediaCleanup.edit { putStringSet(targetKey, failed) }
        }
    }

    private suspend fun pruneUnreferencedLocalVideos() {
        val keep = db.dao().allDiaryVideos()
            .flatMap { listOf(it.videoPath, it.posterPath) }
            .filter { it.isNotBlank() }
            .toSet()
        photoStore.videosDir.listFiles()?.forEach { f ->
            if (f.isFile && "videos/${f.name}" !in keep) {
                runCatching { f.delete() }
            }
        }
        val keepAvatars = db.dao().allFamilyMembers()
            .mapNotNull { it.avatarPath?.takeIf { p -> p.isNotBlank() } }
            .toSet()
        photoStore.avatarsDir.listFiles()?.forEach { f ->
            if (f.isFile && "avatars/${f.name}" !in keepAvatars) {
                runCatching { f.delete() }
            }
        }
    }

    private fun cursorResetMarkerFile(): File = File(photoStore.rootDir, "restore_cursor_reset.pending")

    suspend fun recoverPendingRestoreIfNeeded(
        onRolledForward: (() -> Unit)? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val cursorMarker = cursorResetMarkerFile()
        val hasPhotoMarker = RestorePhotoSwapJournal.markerFile(photoStore.rootDir).exists()
        val recovered = if (!hasPhotoMarker) {
            RestorePhotoSwapJournal.recoverPendingIfNeeded(photoStore.rootDir, { "" })
        } else {
            val snapshot = buildReadOnlyPayload()
            var rolledForwardNow = false
            val res = RestorePhotoSwapJournal.recoverPendingIfNeeded(
                rootDir = photoStore.rootDir,
                currentDbSignatureProvider = { FamilySyncMerger.semanticSignature(snapshot) },
                legacyDbSignatureProvider = {
                    if (!snapshot.hasV39OnlyData()) FamilySyncMerger.legacyV38SemanticSignature(snapshot) else null
                },
                onRolledForward = {
                    rolledForwardNow = true
                    onRolledForward?.invoke()
                },
            )
            if (rolledForwardNow) {
                mediaSourceStore?.clearAll()
                pruneUnreferencedLocalVideos()
                photoStore.notifyMediaDownloaded()
            }
            res
        }
        if (cursorMarker.exists() && onRolledForward != null) {
            mediaSourceStore?.clearAll()
            onRolledForward.invoke()
            runCatching { cursorMarker.delete() }
        }
        recovered
    }

    suspend fun exportPayloadToStream(
        payload: BackupPayload,
        output: OutputStream,
        includePhotos: Boolean = true,
        maxTotalBytes: Long? = null,
    ): Result<ExportReport> = withContext(Dispatchers.IO) {
        runCatching {
            BackupCodec.writeZip(
                payload = payload,
                photoReader = { photoStore.fileOfOrNull(it) },
                output = output,
                includePhotos = includePhotos,
                maxTotalBytes = maxTotalBytes,
            )
        }
    }

    suspend fun exportToStream(
        output: OutputStream,
        includePhotos: Boolean = true,
        maxTotalBytes: Long? = null,
    ): Result<Pair<BackupPayload, ExportReport>> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildPayload()
            val report = BackupCodec.writeZip(
                payload = payload,
                photoReader = { photoStore.fileOfOrNull(it) },
                output = output,
                includePhotos = includePhotos,
                maxTotalBytes = maxTotalBytes,
            )
            payload to report
        }
    }

    suspend fun exportToUri(uri: Uri, includePhotos: Boolean = true): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val exportBudget = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                StorageBudgetPolicy.computeExportBudgetBytes(StorageBudgetPolicy.usableSpaceBytes(File(uri.path!!)))
            } else {
                null
            }
            val os = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("无法写入目标文件")
            val (payload, report) = try {
                os.use { exportToStream(it, includePhotos = includePhotos, maxTotalBytes = exportBudget).getOrThrow() }
            } catch (t: Throwable) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                throw t
            }
            if (!includePhotos) {
                val kb = ((report.totalBytesWritten + 1023L) / 1024L).coerceAtLeast(1L)
                "已导出仅文字轻量备份（${kb} KB）：${payload.children.size} 位宝宝、${payload.careLogs.size} 条照护、${payload.vaccinations.size} 条疫苗、${payload.growth.size} 条生长、${payload.diary.size} 篇日记"
            } else {
                val missingNote = if (report.missingPhotos.isNotEmpty()) {
                    "（注意：${report.missingPhotos.size} 张照片文件已缺失，未能写入）"
                } else {
                    ""
                }
                "已导出完整备份：${payload.children.size} 位宝宝、${payload.vaccinations.size} 条疫苗、${payload.growth.size} 条生长、${payload.diary.size} 篇日记、${report.writtenPhotos} 张照片$missingNote"
            }
        }
    }

    /** 解析并流式落盘到独立预览目录（restore_preview_*），供 UI 展示完整数据统计后再由用户确认覆盖 */
    suspend fun prepareRestorePreviewFromStream(input: InputStream): Result<BackupPreviewInfo> = withContext(Dispatchers.IO) {
        val previewToken = "${RestorePhotoSwapJournal.PREVIEW_PREFIX}${UUID.randomUUID()}"
        val previewRoot = File(photoStore.rootDir, previewToken)
        try {
            previewRoot.mkdirs()
            val staged = BackupCodec.extractZipToStaging(input, previewRoot)
            val p = staged.payload
            val isTextOnly = p.mediaMode == BackupPayload.MEDIA_MODE_TEXT_ONLY
            val referenced = BackupCodec.referencedPhotoPaths(p)
            val preservedLocalPhotos: Int
            val missingPhotos: Int
            if (isTextOnly) {
                preservedLocalPhotos = existingReferencedPhotos(p).size
                missingPhotos = (referenced.size - preservedLocalPhotos).coerceAtLeast(0)
            } else {
                var preserved = 0
                var missing = 0
                for (rel in referenced) {
                    val fileName = rel.removePrefix("photos/")
                    val inStaged = File(staged.stagedPhotosDir, fileName)
                    if (inStaged.exists() && inStaged.isFile) continue
                    val localFile = photoStore.fileOfOrNull(rel)
                    if (localFile != null && localFile.exists() && localFile.isFile) preserved++ else missing++
                }
                preservedLocalPhotos = preserved
                missingPhotos = missing
            }

            val preservedQuestionCount = if (!p.hasCheckupQuestionsSection) {
                computePreservedLegacyQuestions(p).size
            } else {
                0
            }

            pendingPreviews[previewToken] = staged
            try {
                coroutineContext.ensureActive()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                cancelRestorePreviewSync(previewToken)
                throw ce
            }
            Result.success(
                BackupPreviewInfo(
                    previewToken = previewToken,
                    exportedAt = p.exportedAt,
                    mediaMode = p.mediaMode,
                    childNames = p.children.map { it.name },
                    childCount = p.children.size,
                    careCount = p.careLogs.size,
                    diaryCount = p.diary.size,
                    growthCount = p.growth.size,
                    vaccineCount = p.vaccinations.size,
                    medicalCount = p.medical.size,
                    toothCount = p.teeth.size,
                    questionCount = if (p.hasCheckupQuestionsSection) p.checkupQuestions.size else preservedQuestionCount,
                    videoCount = p.diaryVideos.size,
                    memberCount = p.familyMembers.count { !it.archived },
                    commentCount = p.diaryComments.size,
                    extractedPhotoCount = staged.extractedPhotoCount,
                    verifiedPhotoCount = staged.verifiedPhotoCount,
                    corruptedPhotoCount = staged.corruptedPhotos.size,
                    hasPhotoChecksums = p.photoChecksums.isNotEmpty(),
                    preservedLocalPhotoCount = preservedLocalPhotos,
                    missingPhotoCount = missingPhotos,
                    preservedLocalQuestionCount = preservedQuestionCount,
                )
            )
        } catch (t: Throwable) {
            previewRoot.deleteRecursively()
            Result.failure(t)
        }
    }

    suspend fun prepareRestorePreviewFromUri(uri: Uri): Result<BackupPreviewInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val ins = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法读取备份文件")
            ins.use { prepareRestorePreviewFromStream(it).getOrThrow() }
        }
    }

    fun cancelRestorePreviewSync(previewToken: String) {
        val claimed = pendingPreviews.remove(previewToken) ?: return
        if (previewToken.startsWith(RestorePhotoSwapJournal.PREVIEW_PREFIX) && !previewToken.contains('/') && !previewToken.contains("..")) {
            runCatching { File(photoStore.rootDir, previewToken).deleteRecursively() }
        }
        claimed.stagedPhotosDir.parentFile?.let { parent ->
            if (parent.name.startsWith(RestorePhotoSwapJournal.PREVIEW_PREFIX) && parent.exists()) {
                runCatching { parent.deleteRecursively() }
            }
        }
    }

    suspend fun cancelRestorePreview(previewToken: String) = withContext(Dispatchers.IO) {
        cancelRestorePreviewSync(previewToken)
    }

    suspend fun commitPreparedRestore(
        previewToken: String,
        onDbCommitted: ((String) -> Unit)? = null,
    ): Result<RestoreReport> = withContext(Dispatchers.IO) {
        recoverPendingRestoreIfNeeded()
        if (RestorePhotoSwapJournal.hasUnreadableMarker(photoStore.rootDir)) {
            return@withContext Result.failure(IllegalStateException("检测到上次恢复日志异常，已保留暂存媒体目录，暂不允许新恢复覆盖"))
        }
        val staged = pendingPreviews.remove(previewToken)
            ?: return@withContext Result.failure(IllegalStateException("备份预览已过期，请重新选择备份文件"))
        if (!previewToken.startsWith(RestorePhotoSwapJournal.PREVIEW_PREFIX) || previewToken.contains('/') || previewToken.contains("..")) {
            return@withContext Result.failure(IllegalArgumentException("无效的预览句柄"))
        }
        val previewRoot = File(photoStore.rootDir, previewToken)
        val previewPhotosDir = File(previewRoot, "photos")
        if (!previewRoot.exists() || !previewRoot.isDirectory || !previewPhotosDir.exists()) {
            return@withContext Result.failure(IllegalStateException("预览缓存已失效，请重新选择备份文件"))
        }
        if (staged.payload.mediaMode != BackupPayload.MEDIA_MODE_TEXT_ONLY && staged.extractedPhotoCount > 0) {
            val omitted = staged.payload.omittedPhotos.toSet()
            val expectedInPreview = BackupCodec.referencedPhotoPaths(staged.payload).filterNot { it in omitted }
            val anyMissing = expectedInPreview.any { rel ->
                val f = File(previewPhotosDir, rel.removePrefix("photos/"))
                !f.exists() || !f.isFile
            }
            if (anyMissing) {
                runCatching { previewRoot.deleteRecursively() }
                return@withContext Result.failure(IllegalStateException("预览暂存照片不完整，请重新选择备份文件"))
            }
        }
        val stagingName = "${RestorePhotoSwapJournal.STAGED_PREFIX}${UUID.randomUUID()}"
        val stagingRoot = File(photoStore.rootDir, stagingName)
        if (!previewRoot.renameTo(stagingRoot)) {
            previewRoot.deleteRecursively()
            return@withContext Result.failure(IllegalStateException("无法移交备份暂存目录，请重试"))
        }
        val reboundStaged = staged.copy(stagedPhotosDir = File(stagingRoot, "photos"))
        commitStagedRestore(reboundStaged, stagingRoot, stagingName, onDbCommitted = onDbCommitted)
    }

    private suspend fun computePreservedLegacyQuestions(restoredPayload: BackupPayload): List<CheckupQuestionEntity> {
        val restoredChildIdBySyncId = restoredPayload.children
            .filter { it.syncId.isNotBlank() }
            .associate { it.syncId to it.id }
        if (restoredChildIdBySyncId.isEmpty()) return emptyList()
        val dao = db.dao()
        val localChildSyncById = dao.childrenNow()
            .filter { it.syncId.isNotBlank() }
            .associate { it.id to it.syncId }
        return dao.allCheckupQuestions().mapNotNull { q ->
            val childSyncId = localChildSyncById[q.childId] ?: return@mapNotNull null
            val restoredChildId = restoredChildIdBySyncId[childSyncId] ?: return@mapNotNull null
            q.copy(id = 0L, childId = restoredChildId)
        }
    }

    suspend fun importFromStream(
        input: InputStream,
        onDbCommitted: ((String) -> Unit)? = null,
    ): Result<RestoreReport> = withContext(Dispatchers.IO) {
        // 先完成可能残留的上次崩溃恢复
        recoverPendingRestoreIfNeeded()
        if (RestorePhotoSwapJournal.hasUnreadableMarker(photoStore.rootDir)) {
            return@withContext Result.failure(IllegalStateException("检测到上次恢复日志异常，已保留暂存媒体目录，暂不允许新恢复覆盖"))
        }

        val stagingName = "${RestorePhotoSwapJournal.STAGED_PREFIX}${UUID.randomUUID()}"
        val stagingRoot = File(photoStore.rootDir, stagingName)
        try {
            stagingRoot.mkdirs()
            val staged = BackupCodec.extractZipToStaging(input, stagingRoot)
            commitStagedRestore(staged, stagingRoot, stagingName, onDbCommitted = onDbCommitted)
        } catch (t: Throwable) {
            stagingRoot.deleteRecursively()
            Result.failure(t)
        }
    }

    private suspend fun commitStagedRestore(
        staged: StagedRestore,
        stagingRoot: File,
        stagingName: String,
        onDbCommitted: ((String) -> Unit)? = null,
    ): Result<RestoreReport> {
        val oldPhotosName = "${RestorePhotoSwapJournal.OLD_PHOTOS_PREFIX}${UUID.randomUUID()}"
        val oldPhotosBackup = File(photoStore.rootDir, oldPhotosName)
        var keepStagingForCrashRecovery = false

        return try {
            val rawPayload = staged.payload
            val finalQuestions = if (rawPayload.hasCheckupQuestionsSection) {
                rawPayload.checkupQuestions
            } else {
                computePreservedLegacyQuestions(rawPayload)
            }
            val finalTombstones = if (rawPayload.hasCheckupQuestionsSection) {
                rawPayload.tombstones
            } else {
                val localQuestionTombstones = db.dao().allTombstones()
                    .filter { it.entityType == SyncTombstone.CHECKUP_QUESTION }
                if (localQuestionTombstones.isEmpty()) {
                    rawPayload.tombstones
                } else {
                    val merged = linkedMapOf<Pair<String, String>, SyncTombstone>()
                    for (t in rawPayload.tombstones) {
                        val k = t.entityType to t.syncKey
                        val prev = merged[k]
                        if (prev == null || t.deletedAt > prev.deletedAt) merged[k] = t
                    }
                    for (t in localQuestionTombstones) {
                        val k = t.entityType to t.syncKey
                        val prev = merged[k]
                        if (prev == null || t.deletedAt > prev.deletedAt) merged[k] = t
                    }
                    merged.values.toList()
                }
            }
            val p = rawPayload.copy(
                checkupQuestions = finalQuestions,
                hasCheckupQuestionsSection = true,
                tombstones = finalTombstones,
            )
            val isTextOnly = p.mediaMode == BackupPayload.MEDIA_MODE_TEXT_ONLY

            val preservation = if (!isTextOnly) {
                RestorePhotoSwapJournal.preserveOmittedLocalPhotos(
                    referencedPaths = BackupCodec.referencedPhotoPaths(p),
                    stagedPhotosDir = staged.stagedPhotosDir,
                    livePhotoResolver = { photoStore.fileOfOrNull(it) },
                )
            } else {
                OmittedPreservationReport(preservedCount = 0, unresolvedPaths = emptyList())
            }

            // 提交 Room 前最后一次复检安全余量（防止最后 16 MiB 内或小包写入前剩余空间告急）
            if (!StorageBudgetPolicy.hasMinimumHeadroom(StorageBudgetPolicy.usableSpaceBytes(photoStore.rootDir))) {
                throw IllegalArgumentException("本机可用存储空间不足（需至少保留 160 MB 安全余量），已安全取消恢复")
            }

            withContext(NonCancellable) {
                var dbCommitted = false
                val cursorMarker = cursorResetMarkerFile()
                var expectedSig = ""
                try {
                    runCatching { cursorMarker.writeText("pending") }

                    val restoredMemberSyncIds = db.withTransaction {
                        val dao = db.dao()
                        val txFinalQuestions: List<CheckupQuestionEntity>
                        val txFinalVideos: List<DiaryVideo>
                        val txFinalMembers: List<FamilyMember>
                        val txFinalComments: List<DiaryComment>
                        val txFinalTombstones: List<SyncTombstone>
                        val preservedTombstones = mutableListOf<SyncTombstone>()
                        val allLocalTombstones = dao.allTombstones()
                        val restoredChildIdBySyncId = rawPayload.children
                            .filter { it.syncId.isNotBlank() }
                            .associate { it.syncId to it.id }
                        val localChildSyncById = dao.childrenNow()
                            .filter { it.syncId.isNotBlank() }
                            .associate { it.id to it.syncId }
                        val isSameHousehold = localChildSyncById.values.any { it in restoredChildIdBySyncId }

                        // 旧备份缺失拍摄时间时，仅保留同一家庭、同一日记下仍存在的附件信息。
                        val localDiary = if (isSameHousehold) dao.allDiary().filter { it.syncId.isNotBlank() } else emptyList()
                        val localDiaryIds = localDiary.associate { it.syncId to it.id }
                        val restoredToLocal = p.diary.associate { it.id to localDiaryIds[it.syncId] }
                        val knownPhotos = if (isSameHousehold) dao.allPhotos()
                            .filter { it.ownerType == Photo.DIARY && it.capturedAt != null }
                            .associateBy { it.ownerId to it.path } else emptyMap()
                        val txFinalPhotos = p.photos.map { photo ->
                            if (photo.ownerType != Photo.DIARY) photo
                            else photo.withCaptureFrom(knownPhotos[restoredToLocal[photo.ownerId] to photo.path])
                        }

                        // 若恢复的是同一家庭的 v6 及更早备份（无 v5.1 成员/署名段），保留匹配 syncId 的本机署名
                        val localDiaryAttrBySyncId = if (!rawPayload.hasFamilyMembersSection && isSameHousehold) {
                            localDiary.associate {
                                it.syncId to Triple(it.authorMemberSyncId, it.authorLabelSnapshot, it.authorUpdatedAt)
                            }
                        } else emptyMap()
                        val localMedicalAttrBySyncId = if (!rawPayload.hasFamilyMembersSection && isSameHousehold) {
                            dao.allMedical().filter { it.syncId.isNotBlank() }.associate {
                                it.syncId to Triple(it.recordedBySyncId, it.recordedBySnapshot, it.recordedByUpdatedAt)
                            }
                        } else emptyMap()
                        val localQuestionAttrBySyncId = if (!rawPayload.hasFamilyMembersSection && isSameHousehold) {
                            dao.allCheckupQuestions().filter { it.syncId.isNotBlank() }.associate {
                                it.syncId to Triple(it.askedBySyncId, it.askedBySnapshot, it.askedByUpdatedAt)
                            }
                        } else emptyMap()

                        val txFinalDiary = p.diary.map { d ->
                            val resolvedCreatedAt = d.effectiveCreatedAt()
                            val withCreated = if (d.createdAt <= 0L || d.time != resolvedCreatedAt) {
                                d.copy(time = resolvedCreatedAt, createdAt = resolvedCreatedAt)
                            } else d
                            val prevAttr = if (localDiaryAttrBySyncId.isNotEmpty() && withCreated.authorUpdatedAt == 0L && withCreated.authorMemberSyncId.isNullOrBlank() && withCreated.authorLabelSnapshot.isBlank()) {
                                localDiaryAttrBySyncId[withCreated.syncId]
                            } else null
                            if (prevAttr != null && (prevAttr.first != null || prevAttr.second.isNotBlank() || prevAttr.third > 0L)) {
                                withCreated.copy(authorMemberSyncId = prevAttr.first, authorLabelSnapshot = prevAttr.second, authorUpdatedAt = prevAttr.third)
                            } else withCreated
                        }
                        val txFinalMedical = if (localMedicalAttrBySyncId.isEmpty()) p.medical else p.medical.map { m ->
                            val prevAttr = if (m.recordedByUpdatedAt == 0L && m.recordedBySyncId.isNullOrBlank() && m.recordedBySnapshot.isBlank()) {
                                localMedicalAttrBySyncId[m.syncId]
                            } else null
                            if (prevAttr != null && (prevAttr.first != null || prevAttr.second.isNotBlank() || prevAttr.third > 0L)) {
                                m.copy(
                                    recordedBySyncId = prevAttr.first,
                                    recordedBySnapshot = prevAttr.second,
                                    recordedByUpdatedAt = prevAttr.third,
                                    illnessDetails = m.illnessDetails?.let { d ->
                                        if (d.recordedBySyncId.isNullOrBlank() && d.recordedBySnapshot.isBlank()) {
                                            d.copy(recordedBySyncId = prevAttr.first, recordedBySnapshot = prevAttr.second)
                                        } else d
                                    },
                                )
                            } else m
                        }

                        if (rawPayload.hasCheckupQuestionsSection) {
                            txFinalQuestions = if (localQuestionAttrBySyncId.isEmpty()) rawPayload.checkupQuestions else rawPayload.checkupQuestions.map { q ->
                                val prevAttr = if (q.askedByUpdatedAt == 0L && q.askedBySyncId.isNullOrBlank() && q.askedBySnapshot.isBlank()) {
                                    localQuestionAttrBySyncId[q.syncId]
                                } else null
                                if (prevAttr != null && (prevAttr.first != null || prevAttr.second.isNotBlank() || prevAttr.third > 0L)) {
                                    q.copy(askedBySyncId = prevAttr.first, askedBySnapshot = prevAttr.second, askedByUpdatedAt = prevAttr.third)
                                } else q
                            }
                        } else {
                            val localQuestionTombstones = allLocalTombstones
                                .filter { it.entityType == SyncTombstone.CHECKUP_QUESTION }
                            preservedTombstones.addAll(localQuestionTombstones)
                            val tombKeys = localQuestionTombstones.map { it.syncKey }.toSet()
                            txFinalQuestions = if (restoredChildIdBySyncId.isEmpty()) {
                                emptyList()
                            } else {
                                dao.allCheckupQuestions().mapNotNull { q ->
                                    if (q.syncId in tombKeys) return@mapNotNull null
                                    val childSyncId = localChildSyncById[q.childId] ?: return@mapNotNull null
                                    val restoredChildId = restoredChildIdBySyncId[childSyncId] ?: return@mapNotNull null
                                    q.copy(id = 0L, childId = restoredChildId)
                                }
                            }
                        }

                        val restoredDiarySyncIds = rawPayload.diary.map { it.syncId }.filter { it.isNotBlank() }.toSet()
                        if (rawPayload.hasDiaryVideosSection) {
                            val knownVideos = if (isSameHousehold) dao.allDiaryVideos()
                                .filter { it.syncId.isNotBlank() }.associateBy { it.syncId } else emptyMap()
                            txFinalVideos = rawPayload.diaryVideos.map { it.withCaptureFrom(knownVideos[it.syncId]) }
                        } else {
                            val localVideoTombstones = allLocalTombstones
                                .filter { it.entityType == SyncTombstone.DIARY_VIDEO }
                            preservedTombstones.addAll(localVideoTombstones)
                            val videoTombKeys = localVideoTombstones.map { it.syncKey }.toSet()
                            txFinalVideos = if (restoredChildIdBySyncId.isEmpty() || restoredDiarySyncIds.isEmpty()) {
                                emptyList()
                            } else {
                                dao.allDiaryVideos().mapNotNull { v ->
                                    if (v.syncId in videoTombKeys) return@mapNotNull null
                                    if (v.diarySyncId !in restoredDiarySyncIds) return@mapNotNull null
                                    val childSyncId = localChildSyncById[v.childId] ?: return@mapNotNull null
                                    val restoredChildId = restoredChildIdBySyncId[childSyncId] ?: return@mapNotNull null
                                    v.copy(id = 0L, childId = restoredChildId)
                                }
                            }
                        }

                        if (rawPayload.hasFamilyMembersSection) {
                            txFinalMembers = rawPayload.familyMembers
                        } else if (isSameHousehold) {
                            val localMemberTombstones = allLocalTombstones
                                .filter { it.entityType == SyncTombstone.FAMILY_MEMBER }
                            preservedTombstones.addAll(localMemberTombstones)
                            txFinalMembers = dao.allFamilyMembers()
                        } else {
                            txFinalMembers = emptyList()
                        }

                        if (rawPayload.hasDiaryCommentsSection) {
                            txFinalComments = rawPayload.diaryComments
                        } else {
                            val localCommentTombstones = allLocalTombstones
                                .filter { it.entityType == SyncTombstone.DIARY_COMMENT }
                            preservedTombstones.addAll(localCommentTombstones)
                            val commentTombByKey = buildMap<String, Long> {
                                for (t in localCommentTombstones) {
                                    put(t.syncKey, maxOf(get(t.syncKey) ?: 0L, t.deletedAt))
                                }
                                for (t in rawPayload.tombstones) {
                                    if (t.entityType == SyncTombstone.DIARY_COMMENT) {
                                        put(t.syncKey, maxOf(get(t.syncKey) ?: 0L, t.deletedAt))
                                    }
                                }
                            }
                            txFinalComments = if (restoredChildIdBySyncId.isEmpty() || restoredDiarySyncIds.isEmpty()) {
                                emptyList()
                            } else {
                                dao.allDiaryComments().mapNotNull { c ->
                                    val tombAt = commentTombByKey[c.syncId]
                                    if (tombAt != null && tombAt >= c.updatedAt) return@mapNotNull null
                                    if (c.diarySyncId !in restoredDiarySyncIds) return@mapNotNull null
                                    val childSyncId = localChildSyncById[c.childId] ?: return@mapNotNull null
                                    val restoredChildId = restoredChildIdBySyncId[childSyncId] ?: return@mapNotNull null
                                    c.copy(id = 0L, childId = restoredChildId)
                                }
                            }
                        }

                        txFinalTombstones = if (preservedTombstones.isEmpty()) {
                            rawPayload.tombstones
                        } else {
                            val merged = linkedMapOf<Pair<String, String>, SyncTombstone>()
                            for (t in rawPayload.tombstones) {
                                val k = t.entityType to t.syncKey
                                val prev = merged[k]
                                if (prev == null || t.deletedAt > prev.deletedAt) merged[k] = t
                            }
                            for (t in preservedTombstones) {
                                val k = t.entityType to t.syncKey
                                val prev = merged[k]
                                if (prev == null || t.deletedAt > prev.deletedAt) merged[k] = t
                            }
                            merged.values.toList()
                        }

                        // 在事务内按「实际即将提交的最终载荷（含跨旧版保留的待问问题/视频/成员/评论/墓碑）」写入预提交标记，
                        // 确保崩溃发生在 Room 提交与 dbCommitted=true 标记之间时，签名 100% 匹配并正确前滚媒体目录
                        if (!isTextOnly) {
                            val exactCommittedPayload = p.copy(
                                diary = txFinalDiary,
                                photos = txFinalPhotos,
                                medical = txFinalMedical,
                                checkupQuestions = txFinalQuestions,
                                diaryVideos = txFinalVideos,
                                familyMembers = txFinalMembers,
                                diaryComments = txFinalComments,
                                tombstones = txFinalTombstones,
                            )
                            expectedSig = FamilySyncMerger.semanticSignature(exactCommittedPayload)
                            RestorePhotoSwapJournal.writeMarker(
                                rootDir = photoStore.rootDir,
                                marker = PendingRestoreMarker(
                                    stagedDirName = stagingName,
                                    oldDirName = oldPhotosName,
                                    expectedSignature = expectedSig,
                                    dbCommitted = false,
                                ),
                            )
                        }

                        db.clearAllTables()
                        dao.insertChildren(p.children)
                        dao.insertGrowth(p.growth)
                        dao.insertVaccinations(p.vaccinations)
                        dao.insertOptions(p.vaccineOptions)
                        dao.insertDiary(txFinalDiary)
                        dao.insertCare(p.careLogs)
                        dao.insertMedical(txFinalMedical)
                        dao.insertTeeth(p.teeth)
                        dao.insertCheckupQuestions(txFinalQuestions)
                        dao.insertDiaryVideos(txFinalVideos)
                        dao.insertFamilyMembers(txFinalMembers)
                        dao.insertDiaryComments(txFinalComments)
                        dao.insertPhotos(txFinalPhotos)
                        dao.insertTombstones(txFinalTombstones)
                        txFinalMembers.filter { !it.archived }.map { it.syncId }.toSet()
                    }
                    val curMemberId = prefs.currentMemberSyncId.value
                    if (curMemberId != null && curMemberId !in restoredMemberSyncIds) {
                        prefs.setCurrentMemberSyncId(null)
                    }
                    dbCommitted = true
                    if (!isTextOnly) {
                        keepStagingForCrashRecovery = true
                    }

                    // 立刻落盘 dbCommitted=true 标记，防止后续照片切换失败后用户编辑 DB 导致下次启动误删 staging
                    if (!isTextOnly) {
                        RestorePhotoSwapJournal.writeMarker(
                            rootDir = photoStore.rootDir,
                            marker = PendingRestoreMarker(
                                stagedDirName = stagingName,
                                oldDirName = oldPhotosName,
                                expectedSignature = expectedSig,
                                markerVersion = 3,
                                dbCommitted = true,
                            ),
                        )
                    }

                    // 立刻在 NonCancellable 中执行同步游标失效与本机图库映射同步：
                    // 文字恢复按事务后实际落库的全部附件（含旧备份保留的本机视频）保留已验证来源映射，全量媒体恢复因替换照片目录而整表清空
                    if (isTextOnly) {
                        val committedVideoRefs = db.dao().allDiaryVideos()
                            .flatMap { listOf(it.videoPath, it.posterPath) }
                            .filter { it.isNotBlank() }
                        val survivingLocalRefs = (BackupCodec.referencedMediaPaths(p) + committedVideoRefs)
                            .asSequence()
                            .filter { rel -> photoStore.fileOfOrNull(rel)?.exists() == true }
                            .toSet()
                        mediaSourceStore?.retainOnlyPaths(survivingLocalRefs)
                    } else {
                        mediaSourceStore?.clearAll()
                    }
                    onDbCommitted?.invoke(p.mediaMode)
                    runCatching { cursorMarker.delete() }

                    if (!isTextOnly) {
                        RestorePhotoSwapJournal.commitPhotoDirectorySwap(
                            rootDir = photoStore.rootDir,
                            stagedRoot = stagingRoot,
                            oldPhotosBackup = oldPhotosBackup,
                        )
                        pruneUnreferencedLocalVideos()
                        keepStagingForCrashRecovery = false
                    }
                    photoStore.notifyMediaDownloaded()

                    prefs.setActiveChildId(p.children.firstOrNull()?.id)
                    val summary = if (isTextOnly) {
                        val matchedLocal = existingReferencedPhotos(p).size
                        val totalRefs = BackupCodec.referencedPhotoPaths(p).size
                        val photoHint = when {
                            totalRefs == 0 -> "已保留本机照片文件"
                            matchedLocal == totalRefs -> "已保留本机全部 $matchedLocal 张照片"
                            else -> "已保留本机已有照片（命中 $matchedLocal/$totalRefs 张，其余可由云同步补齐）"
                        }
                        "文字备份恢复成功：${p.children.size} 位宝宝、${p.careLogs.size} 条照护、${p.diary.size} 篇日记（$photoHint）"
                    } else {
                        val extras = buildList {
                            if (staged.verifiedPhotoCount > 0) add("SHA-256 校验通过 ${staged.verifiedPhotoCount} 张")
                            if (staged.corruptedPhotos.isNotEmpty()) add("警告：${staged.corruptedPhotos.size} 张照片校验不一致")
                            if (preservation.preservedCount > 0) add("保留本机已有 ${preservation.preservedCount} 张缺失附件")
                            if (preservation.unresolvedPaths.isNotEmpty()) add("${preservation.unresolvedPaths.size} 张缺失照片待补齐")
                        }.joinToString("，")
                        val extraText = if (extras.isNotEmpty()) "（$extras）" else ""
                        "恢复成功：${p.children.size} 位宝宝、${p.diary.size} 篇日记、${staged.extractedPhotoCount} 张照片$extraText"
                    }
                    Result.success(
                        RestoreReport(
                            mediaMode = p.mediaMode,
                            summary = summary,
                            childCount = p.children.size,
                            diaryCount = p.diary.size,
                            extractedPhotoCount = staged.extractedPhotoCount,
                            preservedLocalPhotoCount = preservation.preservedCount,
                            unresolvedPhotoCount = preservation.unresolvedPaths.size,
                            verifiedPhotoCount = staged.verifiedPhotoCount,
                            corruptedPhotoCount = staged.corruptedPhotos.size,
                        )
                    )
                } catch (t: Throwable) {
                    if (!dbCommitted) {
                        runCatching { cursorMarker.delete() }
                        if (!isTextOnly) {
                            RestorePhotoSwapJournal.markerFile(photoStore.rootDir).delete()
                        }
                    }
                    Result.failure(t)
                }
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            if (!keepStagingForCrashRecovery) {
                stagingRoot.deleteRecursively()
            }
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        onDbCommitted: ((String) -> Unit)? = null,
    ): Result<RestoreReport> = withContext(Dispatchers.IO) {
        runCatching {
            val ins = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法读取备份文件")
            ins.use { importFromStream(it, onDbCommitted = onDbCommitted).getOrThrow() }
        }
    }

    suspend fun exportReadableArchiveToUri(
        uri: Uri,
        vaccineCatalog: VaccineCatalog?,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildReadOnlyPayload()
            val os = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("无法写入目标文件")
            val report = try {
                os.use {
                    ReadableArchiveExporter.exportToStream(
                        payload = payload,
                        vaccineCatalog = vaccineCatalog,
                        photoReader = { photoStore.fileOfOrNull(it) },
                        output = it,
                        cancellationCheck = { coroutineContext.ensureActive() },
                    )
                }
            } catch (t: Throwable) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                throw t
            }
            val sizeText = if (report.totalBytesWritten >= 1024L * 1024L) {
                String.format(java.util.Locale.US, "%.1f MB", report.totalBytesWritten / (1024.0 * 1024.0))
            } else {
                "${((report.totalBytesWritten + 1023L) / 1024L).coerceAtLeast(1L)} KB"
            }
            val missingNote = if (report.missingPhotos > 0) "（本机缺失 ${report.missingPhotos} 张照片）" else ""
            "已导出永久可读档案（$sizeText）：7 份 CSV 表格（共 ${report.totalRecords} 条记录）、${report.writtenPhotos} 张按月归档照片$missingNote"
        }
    }
}
