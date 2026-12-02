package com.family.babygrowth.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.family.babygrowth.data.AppPrefs
import com.family.babygrowth.data.PhotoStore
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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
) {
    companion object {
        const val CURRENT_VERSION = 2
    }
}

data class ExportReport(
    val writtenPhotos: Int,
    val missingPhotos: List<String>,
)

data class StagedRestore(
    val payload: BackupPayload,
    val stagedPhotosDir: File,
    val extractedPhotoCount: Int,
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
    const val DEFAULT_MAX_TOTAL_BYTES = 512L * 1024 * 1024

    fun referencedPhotoPaths(payload: BackupPayload): List<String> =
        (payload.photos.map { it.path } + payload.children.mapNotNull { it.avatarPath }).distinct()

    /** 将纯结构化数据编码为紧凑 gzip 字节流（用于分离增量云同步，体积通常仅 5–30 KB） */
    fun encodePayloadGzip(payload: BackupPayload): ByteArray {
        val rawBytes = compactJson.encodeToString(payload).toByteArray(Charsets.UTF_8)
        if (rawBytes.size > MAX_MANIFEST_BYTES) {
            throw IllegalArgumentException("同步数据清单超出大小限制 (${rawBytes.size} bytes)")
        }
        val baos = ByteArrayOutputStream(minOf(rawBytes.size, 32 * 1024))
        GZIPOutputStream(baos).use { it.write(rawBytes) }
        return baos.toByteArray()
    }

    /** 解码并校验纯数据 gzip 流（强制限制解压后最大字节数，防御异常压缩包） */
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
        for (path in referencedPhotoPaths(parsed)) {
            if (!PhotoStore.isValidRelativePath(path)) {
                throw IllegalArgumentException("同步清单包含非法照片路径: $path")
            }
        }
        return parsed
    }

    fun writeZip(
        payload: BackupPayload,
        photoReader: (String) -> File?,
        output: OutputStream,
        maxPhotoBytes: Long = DEFAULT_MAX_PHOTO_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): ExportReport {
        val allRefs = referencedPhotoPaths(payload)
        val validFiles = mutableListOf<Pair<String, File>>()
        val missing = mutableListOf<String>()
        var totalPhotoBytes = 0L

        for (path in allRefs) {
            if (!PhotoStore.isValidRelativePath(path)) {
                missing.add(path)
                continue
            }
            val file = photoReader(path)
            if (file == null || !file.exists() || !file.isFile) {
                missing.add(path)
                continue
            }
            val size = file.length()
            if (size > maxPhotoBytes) {
                throw IllegalArgumentException("照片文件过大（${size / 1024 / 1024} MB，上限 ${maxPhotoBytes / 1024 / 1024} MB）：$path")
            }
            totalPhotoBytes += size
            validFiles.add(path to file)
        }

        val finalPayload = payload.copy(omittedPhotos = missing)
        val manifestBytes = json.encodeToString(finalPayload).toByteArray(Charsets.UTF_8)
        if (manifestBytes.size > MAX_MANIFEST_BYTES || manifestBytes.size + totalPhotoBytes > maxTotalBytes) {
            throw IllegalArgumentException("备份总大小超出上限（${maxTotalBytes / 1024 / 1024} MB），请清理部分大图后再导出")
        }

        ZipOutputStream(output).use { zos ->
            zos.putNextEntry(ZipEntry("data.json"))
            zos.write(manifestBytes)
            zos.closeEntry()

            for ((path, file) in validFiles) {
                zos.putNextEntry(ZipEntry(path))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        return ExportReport(writtenPhotos = validFiles.size, missingPhotos = missing)
    }

    fun extractZipToStaging(
        input: InputStream,
        stagingRoot: File,
        maxPhotoBytes: Long = DEFAULT_MAX_PHOTO_BYTES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    ): StagedRestore {
        val stagedPhotosDir = File(stagingRoot, "photos").apply { mkdirs() }
        val canonicalPhotosDir = stagedPhotosDir.canonicalFile
        var payload: BackupPayload? = null
        var totalBytes = 0L
        val extractedPaths = mutableSetOf<String>()
        val buffer = ByteArray(8192)

        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                if (entry.isDirectory) {
                    // 目录条目不得夹带数据，且同样计入解压字节上限，防止畸形压缩包绕过体积限制
                    while (true) {
                        val n = zis.read(buffer)
                        if (n <= 0) break
                        totalBytes += n
                        if (totalBytes > maxTotalBytes) {
                            throw IllegalArgumentException("备份文件总大小超出限制")
                        }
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
                                totalBytes += n
                                if (entryBytes > MAX_MANIFEST_BYTES || totalBytes > maxTotalBytes) {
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
                            target.outputStream().use { fos ->
                                while (true) {
                                    val n = zis.read(buffer)
                                    if (n <= 0) break
                                    entryBytes += n
                                    totalBytes += n
                                    if (entryBytes > maxPhotoBytes || totalBytes > maxTotalBytes) {
                                        throw IllegalArgumentException("备份附件超出大小限制")
                                    }
                                    fos.write(buffer, 0, n)
                                }
                            }
                            extractedPaths.add(name)
                        }

                        else -> {
                            // 未识别条目同样计入解压字节上限，防止伪装条目绕过体积限制
                            while (true) {
                                val n = zis.read(buffer)
                                if (n <= 0) break
                                totalBytes += n
                                if (totalBytes > maxTotalBytes) {
                                    throw IllegalArgumentException("备份文件总大小超出限制")
                                }
                            }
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
        val declaredOmitted = parsed.omittedPhotos.toSet()
        for (path in referencedPhotoPaths(parsed)) {
            if (!PhotoStore.isValidRelativePath(path)) {
                throw IllegalArgumentException("备份清单包含非法照片路径: $path")
            }
            if (path !in extractedPaths && path !in declaredOmitted) {
                throw IllegalArgumentException("备份文件不完整，缺少照片：$path（可能传输中断或压缩包已损坏）")
            }
        }
        return StagedRestore(
            payload = parsed,
            stagedPhotosDir = stagedPhotosDir,
            extractedPhotoCount = extractedPaths.size,
        )
    }
}

class BackupManager(
    private val context: Context,
    private val db: AppDatabase,
    private val photoStore: PhotoStore,
    private val prefs: AppPrefs,
) {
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
            if (d.syncId.isBlank()) {
                val fixed = d.copy(syncId = UUID.randomUUID().toString(), updatedAt = d.updatedAt.takeIf { it > 0 } ?: now)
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
        )
    }

    /** 列出本机实际存在的引用照片，用于计算同步内容指纹与增量上传 */
    fun existingReferencedPhotos(payload: BackupPayload): Set<String> =
        BackupCodec.referencedPhotoPaths(payload).filter { rel ->
            val f = photoStore.fileOfOrNull(rel)
            f != null && f.exists() && f.isFile
        }.toSet()

    /** 列出数据库已引用但本机尚未落盘的照片路径，用于增量按需下载 */
    fun missingReferencedPhotos(payload: BackupPayload): List<String> =
        BackupCodec.referencedPhotoPaths(payload).filter { rel ->
            val f = photoStore.fileOfOrNull(rel)
            f == null || !f.exists() || !f.isFile || f.length() <= 0L
        }

    fun photoFileOrNull(relativePath: String): File? = photoStore.fileOfOrNull(relativePath)

    /**
     * 在单一写事务内重新读取本机最新数据并与远端合并：
     * 1. 杜绝下载期间的新增本地记录被旧快照覆盖；
     * 2. 无论数据库行是否变更，只要本机缺少云端拥有的照片文件就先补齐，避免后续上传把云端原图冲掉；
     * 3. 仅清理本次合并确实从数据库移除的旧照片，绝不误删正在编辑中的草稿照片。
     */
    suspend fun reconcileAndApplyRemoteMerge(
        remotePayload: BackupPayload,
        remoteStagedPhotosDir: File?,
    ): com.family.babygrowth.data.sync.FamilyMergeResult = withContext(Dispatchers.IO + NonCancellable) {
        val now = System.currentTimeMillis()
        var removedPhotos: Set<String> = emptySet()
        var nextActiveId: Long? = null

        val result = db.withTransaction {
            val freshLocal = buildPayloadInTransaction(now)
            val currentActiveSyncId = prefs.activeChildId.value?.let { id ->
                freshLocal.children.firstOrNull { it.id == id }?.syncId
            }
            val mergeRes = com.family.babygrowth.data.sync.FamilySyncMerger.merge(freshLocal, remotePayload, now)
            val mergedNeeded = BackupCodec.referencedPhotoPaths(mergeRes.merged).toSet()
            val oldLocalRefs = BackupCodec.referencedPhotoPaths(freshLocal).toSet()
            removedPhotos = oldLocalRefs - mergedNeeded

            // 独立补齐本机缺失的云端附件（先写 .part 再原子重命名，防空间不足留下残缺文件）
            if (remoteStagedPhotosDir != null && remoteStagedPhotosDir.exists()) {
                for (relPath in mergedNeeded) {
                    val localFile = photoStore.fileOfOrNull(relPath) ?: continue
                    if (!localFile.exists()) {
                        val fileName = relPath.removePrefix("photos/")
                        val remoteFile = File(remoteStagedPhotosDir, fileName)
                        if (remoteFile.exists()) {
                            val tmpFile = File(localFile.parentFile, "${localFile.name}.part")
                            try {
                                remoteFile.copyTo(tmpFile, overwrite = true)
                                if (!tmpFile.renameTo(localFile)) {
                                    throw IllegalStateException("无法原子落盘恢复照片：${localFile.name}")
                                }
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

        if (result.localNeedsUpdate) {
            prefs.setActiveChildId(nextActiveId)
            // 仅删除本次合并中确实被移除的旧引用照片，不扫描删除未保存的编辑器草稿照片
            removedPhotos.forEach { photoStore.delete(it) }
        }

        result
    }

    suspend fun exportPayloadToStream(payload: BackupPayload, output: OutputStream): Result<ExportReport> = withContext(Dispatchers.IO) {
        runCatching {
            BackupCodec.writeZip(payload, { photoStore.fileOfOrNull(it) }, output)
        }
    }

    suspend fun exportToStream(output: OutputStream): Result<Pair<BackupPayload, ExportReport>> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildPayload()
            val report = BackupCodec.writeZip(payload, { photoStore.fileOfOrNull(it) }, output)
            payload to report
        }
    }

    suspend fun exportToUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val os = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("无法写入目标文件")
            val (payload, report) = os.use { exportToStream(it).getOrThrow() }
            val missingNote = if (report.missingPhotos.isNotEmpty()) {
                "（注意：${report.missingPhotos.size} 张照片文件已缺失，未能写入）"
            } else {
                ""
            }
            "已备份 ${payload.children.size} 位宝宝、${payload.vaccinations.size} 条疫苗、${payload.growth.size} 条生长、${payload.diary.size} 篇日记、${report.writtenPhotos} 张照片$missingNote"
        }
    }

    suspend fun importFromStream(input: InputStream): Result<String> = withContext(Dispatchers.IO) {
        val stagingRoot = File(photoStore.rootDir, "restore_staging_${UUID.randomUUID()}")
        val oldPhotosBackup = File(photoStore.rootDir, "photos_old_${UUID.randomUUID()}")

        try {
            stagingRoot.mkdirs()
            val staged = BackupCodec.extractZipToStaging(input, stagingRoot)
            val p = staged.payload

            withContext(NonCancellable) {
                var photosSwapped = false
                var dbCommitted = false
                try {
                    val livePhotosDir = photoStore.photosDir
                    if (livePhotosDir.exists()) {
                        if (!livePhotosDir.renameTo(oldPhotosBackup)) {
                            throw IllegalStateException("无法暂存现有照片目录，已取消恢复")
                        }
                    }
                    if (!staged.stagedPhotosDir.renameTo(livePhotosDir)) {
                        if (oldPhotosBackup.exists()) oldPhotosBackup.renameTo(livePhotosDir)
                        throw IllegalStateException("无法写入恢复的照片目录，旧数据保持完好")
                    }
                    photosSwapped = true

                    db.withTransaction {
                        db.clearAllTables()
                        val dao = db.dao()
                        dao.insertChildren(p.children)
                        dao.insertGrowth(p.growth)
                        dao.insertVaccinations(p.vaccinations)
                        dao.insertOptions(p.vaccineOptions)
                        dao.insertDiary(p.diary)
                        dao.insertCare(p.careLogs)
                        dao.insertMedical(p.medical)
                        dao.insertPhotos(p.photos)
                        dao.insertTombstones(p.tombstones)
                    }
                    dbCommitted = true

                    oldPhotosBackup.deleteRecursively()
                    prefs.setActiveChildId(p.children.firstOrNull()?.id)
                    Result.success("恢复成功：${p.children.size} 位宝宝、${p.diary.size} 篇日记、${staged.extractedPhotoCount} 张照片")
                } catch (t: Throwable) {
                    if (photosSwapped && !dbCommitted) {
                        val live = File(photoStore.rootDir, "photos")
                        live.deleteRecursively()
                        if (oldPhotosBackup.exists()) oldPhotosBackup.renameTo(live)
                    }
                    Result.failure(t)
                }
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            stagingRoot.deleteRecursively()
        }
    }

    suspend fun importFromUri(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val ins = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法读取备份文件")
            ins.use { importFromStream(it).getOrThrow() }
        }
    }
}
