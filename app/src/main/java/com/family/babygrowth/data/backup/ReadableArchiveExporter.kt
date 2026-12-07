package com.family.babygrowth.data.backup

import com.family.babygrowth.data.CareKind
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.PhotoStore
import com.family.babygrowth.data.SolidReaction
import com.family.babygrowth.data.ToothCatalog
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.MedicalRecord
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.vaccine.VaccineCatalog
import java.io.BufferedWriter
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ReadableArchiveReport(
    val writtenPhotos: Int,
    val missingPhotos: Int,
    val totalRecords: Int,
    val totalBytesWritten: Long,
)

/**
 * 脱离 App 也能永久打开阅读的年度归档包导出器：
 * - README.md（中文总览与字段说明）
 * - csv/（7 张 UTF-8 BOM 流式写入 CSV 表格，Excel / Numbers 双击直开零乱码）
 * - photos/YYYY-MM/（按月归档的普通照片文件）+ photos/avatar/
 */
object ReadableArchiveExporter {
    private const val UTF8_BOM = "\uFEFF"
    private val MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)
    private val DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
    private val SAFE_SEGMENT_REGEX = Regex("^[\\p{L}\\p{N}._-]+$")

    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var count: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }
    }

    fun exportToStream(
        payload: BackupPayload,
        vaccineCatalog: VaccineCatalog?,
        photoReader: (String) -> File?,
        output: OutputStream,
        zoneId: ZoneId = ZoneId.systemDefault(),
        cancellationCheck: () -> Unit = {},
    ): ReadableArchiveReport {
        val childNameById = payload.children.associate { it.id to it.name }
        val vaccineNameById = vaccineCatalog?.vaccines?.associate { it.id to it.name }.orEmpty()

        val diaryDateById = payload.diary.associate { entry ->
            entry.id to Instant.ofEpochMilli(entry.effectiveCreatedAt()).atZone(zoneId).toLocalDate()
        }
        val medicalDateById = payload.medical.associate { rec ->
            rec.id to LocalDate.ofEpochDay(rec.day)
        }
        val vaccineDateById = payload.vaccinations.associate { rec ->
            rec.id to (rec.doneDay ?: rec.plannedDay)?.let(LocalDate::ofEpochDay)
        }

        val usedArchiveNames = HashSet<String>()
        val archivePathByRawPath = LinkedHashMap<String, String>()
        val photoFilesToWrite = ArrayList<Pair<String, File>>()
        var missingPhotos = 0

        fun allocateArchivePath(folder: String, prefix: String, rawPath: String): String {
            val ext = sanitizeFileToken(rawPath.substringAfterLast('.', "jpg").lowercase(Locale.US)).ifBlank { "jpg" }
            val shortId = sanitizeFileToken(rawPath.substringAfterLast('/').substringBeforeLast('.')).take(8).ifBlank { "img" }
            val safePrefix = sanitizeFileToken(prefix).ifBlank { "photo" }
            var candidate = "$folder/${safePrefix}_$shortId.$ext"
            var seq = 2
            while (!usedArchiveNames.add(candidate)) {
                candidate = "$folder/${safePrefix}_${shortId}_$seq.$ext"
                seq++
            }
            require(isSafeArchiveEntry(candidate)) { "非法的归档路径: $candidate" }
            return candidate
        }

        fun registerPhoto(rawPath: String, folder: String, prefix: String): String? {
            archivePathByRawPath[rawPath]?.let { return it }
            if (!PhotoStore.isValidMediaPath(rawPath)) {
                missingPhotos++
                return null
            }
            val file = photoReader(rawPath)
            if (file == null || !file.exists() || !file.isFile) {
                missingPhotos++
                return null
            }
            val archived = allocateArchivePath(folder, prefix, rawPath)
            archivePathByRawPath[rawPath] = archived
            photoFilesToWrite.add(archived to file)
            return archived
        }

        payload.children.forEach { child ->
            val avatar = child.avatarPath ?: return@forEach
            val safeName = sanitizeFileToken(child.name).ifBlank { "baby_${child.id}" }
            registerPhoto(avatar, "photos/avatar", safeName)
        }

        val photosByOwner = payload.photos.groupBy { it.ownerType to it.ownerId }
        payload.photos.sortedWith(compareBy<Photo> { it.ownerType }.thenBy { it.ownerId }.thenBy { it.sort }).forEach { photo ->
            cancellationCheck()
            val ownerDate = when (photo.ownerType) {
                Photo.DIARY -> diaryDateById[photo.ownerId]
                Photo.MEDICAL -> medicalDateById[photo.ownerId]
                Photo.VACCINE -> vaccineDateById[photo.ownerId]
                else -> null
            }
            val fixedOwnerPrefix = when (photo.ownerType) {
                Photo.DIARY -> "diary"
                Photo.MEDICAL -> "medical"
                Photo.VACCINE -> "vaccine"
                else -> "photo"
            }
            val folder = if (ownerDate != null) "photos/${ownerDate.format(MONTH_FMT)}" else "photos/other"
            val prefix = ownerDate?.toString() ?: fixedOwnerPrefix
            registerPhoto(photo.path, folder, prefix)
        }

        val diaryDateBySyncId = payload.diary
            .filter { it.syncId.isNotBlank() }
            .associate { entry -> entry.syncId to Instant.ofEpochMilli(entry.effectiveCreatedAt()).atZone(zoneId).toLocalDate() }
        payload.diaryVideos.sortedWith(compareBy({ it.diarySyncId }, { it.sort }, { it.id })).forEach { vid ->
            cancellationCheck()
            val ownerDate = diaryDateBySyncId[vid.diarySyncId]
            val folder = if (ownerDate != null) "videos/${ownerDate.format(MONTH_FMT)}" else "videos/other"
            val prefix = ownerDate?.toString() ?: "video"
            registerPhoto(vid.videoPath, folder, prefix)
        }

        val counting = CountingOutputStream(output)
        val buf = ByteArray(8192)
        ZipOutputStream(counting).use { zos ->
            fun streamTextEntry(name: String, block: (BufferedWriter) -> Unit) {
                require(isSafeArchiveEntry(name)) { "非法的归档路径: $name" }
                cancellationCheck()
                zos.putNextEntry(ZipEntry(name))
                val writer = BufferedWriter(OutputStreamWriter(zos, Charsets.UTF_8), 8192)
                block(writer)
                writer.flush()
                zos.closeEntry()
            }

            streamTextEntry("README.md") { w -> writeReadme(w, payload, photoFilesToWrite.size, missingPhotos, zoneId) }
            streamTextEntry("csv/care_logs.csv") { w -> writeCareCsv(w, payload, childNameById, zoneId, cancellationCheck) }
            streamTextEntry("csv/growth_records.csv") { w -> writeGrowthCsv(w, payload, childNameById, cancellationCheck) }
            streamTextEntry("csv/vaccinations.csv") { w -> writeVaccineCsv(w, payload, childNameById, vaccineNameById, cancellationCheck) }
            streamTextEntry("csv/diary_entries.csv") { w -> writeDiaryCsv(w, payload, childNameById, photosByOwner, archivePathByRawPath, zoneId, cancellationCheck) }
            streamTextEntry("csv/diary_comments.csv") { w -> writeDiaryCommentsCsv(w, payload, childNameById, zoneId, cancellationCheck) }
            streamTextEntry("csv/medical_records.csv") { w -> writeMedicalCsv(w, payload, childNameById, photosByOwner, archivePathByRawPath, zoneId, cancellationCheck) }
            streamTextEntry("csv/teeth.csv") { w -> writeTeethCsv(w, payload, childNameById, cancellationCheck) }

            for ((archivePath, file) in photoFilesToWrite) {
                require(isSafeArchiveEntry(archivePath)) { "非法的归档路径: $archivePath" }
                cancellationCheck()
                zos.putNextEntry(ZipEntry(archivePath))
                file.inputStream().use { ins ->
                    while (true) {
                        cancellationCheck()
                        val n = ins.read(buf)
                        if (n <= 0) break
                        zos.write(buf, 0, n)
                    }
                }
                zos.closeEntry()
            }
        }

        val totalRecords = payload.careLogs.size +
            payload.growth.size +
            payload.vaccinations.size +
            payload.diary.size +
            payload.diaryComments.size +
            payload.medical.size +
            payload.teeth.size

        return ReadableArchiveReport(
            writtenPhotos = photoFilesToWrite.size,
            missingPhotos = missingPhotos,
            totalRecords = totalRecords,
            totalBytesWritten = counting.count,
        )
    }

    private fun writeReadme(
        w: BufferedWriter,
        payload: BackupPayload,
        writtenPhotos: Int,
        missingPhotos: Int,
        zoneId: ZoneId,
    ) {
        val exportedTime = Instant.ofEpochMilli(payload.exportedAt).atZone(zoneId).format(DATETIME_FMT)
        w.write("# 宝宝成长记 · 永久可读成长档案\n\n")
        w.write("- **导出时间**：$exportedTime\n")
        val babies = payload.children.joinToString("、") {
            "${it.name}（${if (it.gender == "F") "女宝" else "男宝"}，出生 ${LocalDate.ofEpochDay(it.birthDay)}）"
        }
        w.write("- **宝宝档案**：$babies\n")
        w.write("- **数据汇总**：照护 ${payload.careLogs.size} 条 · 生长 ${payload.growth.size} 条 · 疫苗 ${payload.vaccinations.size} 条 · 日记 ${payload.diary.size} 篇 · 评论 ${payload.diaryComments.size} 条 · 就医/病程 ${payload.medical.size} 条 · 乳牙 ${payload.teeth.size} 颗\n")
        w.write("- **照片汇总**：已归档 $writtenPhotos 张" + if (missingPhotos > 0) "（本机缺失 $missingPhotos 张）\n\n" else "\n\n")
        w.write("## 目录说明\n")
        w.write("- `csv/care_logs.csv`：喂奶、睡眠、尿布、辅食与排敏记录（UTF-8 BOM，Excel / Numbers 双击直开）\n")
        w.write("- `csv/growth_records.csv`：身高、体重、头围测量记录\n")
        w.write("- `csv/vaccinations.csv`：疫苗接种记录与预约日期\n")
        w.write("- `csv/diary_entries.csv`：成长日记、里程碑、发布人与关联照片/视频相对路径\n")
        w.write("- `csv/diary_comments.csv`：日记家庭评论与回复记录\n")
        w.write("- `csv/medical_records.csv`：体检、就医与发烧/给药病程时间线（含记录人）\n")
        w.write("- `csv/teeth.csv`：20 颗乳牙萌出日期与备注\n")
        w.write("- `photos/YYYY-MM/`：按记录月份整理的普通图片文件\n\n")
        w.write("> 说明：本压缩包专为长期保存与跨设备直接阅读设计；如需在「宝宝成长记」新手机一键完整恢复，请使用应用内的「备份恢复 .zip」。\n")
    }

    private fun writeCareCsv(
        w: BufferedWriter,
        payload: BackupPayload,
        childNameById: Map<Long, String>,
        zoneId: ZoneId,
        cancellationCheck: () -> Unit,
    ) {
        w.write(UTF8_BOM)
        w.write(csvRow("宝宝", "开始时间", "结束时间", "类型", "数值/毫升", "详情(辅食/反应/方向)", "备注"))
        w.newLine()
        payload.careLogs.sortedBy { it.start }.forEach { log ->
            cancellationCheck()
            val startText = Instant.ofEpochMilli(log.start).atZone(zoneId).format(DATETIME_FMT)
            val endText = log.end?.let { Instant.ofEpochMilli(it).atZone(zoneId).format(DATETIME_FMT) } ?: ""
            val kindLabel = when (log.kind) {
                CareKind.BREAST -> "亲喂"
                CareKind.FORMULA, CareKind.BOTTLE -> "瓶喂"
                CareKind.SLEEP -> "睡眠"
                CareKind.DIAPER -> "尿布"
                CareKind.SOLID -> "辅食"
                else -> log.kind
            }
            val valueStr = log.amountMl?.let { "${it}ml" }
                ?: log.end?.let { "${((it - log.start) / 60_000L).coerceAtLeast(0L)}分钟" }
                ?: ""
            val detailStr = when {
                log.kind == CareKind.SOLID && log.solidDetails != null -> {
                    val items = log.solidDetails.items.joinToString("、") { item ->
                        if (item.firstTry) "${item.name}(首尝)" else item.name
                    }
                    val reactLabel = SolidReaction.label(log.solidDetails.reaction)
                    val react = if (reactLabel.isNotBlank()) " | 反应:$reactLabel" else ""
                    items + react
                }
                else -> listOfNotNull(log.side, log.diaper).joinToString(" / ")
            }
            w.write(csvRow(childNameById[log.childId] ?: "", startText, endText, kindLabel, valueStr, detailStr, log.note))
            w.newLine()
        }
    }

    private fun writeGrowthCsv(
        w: BufferedWriter,
        payload: BackupPayload,
        childNameById: Map<Long, String>,
        cancellationCheck: () -> Unit,
    ) {
        w.write(UTF8_BOM)
        w.write(csvRow("宝宝", "日期", "体重(kg)", "身长/身高(cm)", "头围(cm)", "备注"))
        w.newLine()
        payload.growth.sortedBy { it.day }.forEach { rec ->
            cancellationCheck()
            w.write(
                csvRow(
                    childNameById[rec.childId] ?: "",
                    LocalDate.ofEpochDay(rec.day).toString(),
                    rec.weightKg?.let { String.format(Locale.US, "%.2f", it) } ?: "",
                    rec.heightCm?.let { String.format(Locale.US, "%.1f", it) } ?: "",
                    rec.headCm?.let { String.format(Locale.US, "%.1f", it) } ?: "",
                    rec.note,
                )
            )
            w.newLine()
        }
    }

    private fun writeVaccineCsv(
        w: BufferedWriter,
        payload: BackupPayload,
        childNameById: Map<Long, String>,
        vaccineNameById: Map<String, String>,
        cancellationCheck: () -> Unit,
    ) {
        w.write(UTF8_BOM)
        w.write(csvRow("宝宝", "疫苗", "剂次标识", "状态", "接种日期", "预约日期", "接种机构", "批号", "备注"))
        w.newLine()
        payload.vaccinations.sortedBy { it.doneDay ?: it.plannedDay ?: Long.MAX_VALUE }.forEach { rec ->
            cancellationCheck()
            val vId = rec.doseKey.substringBefore('#')
            val vName = vaccineNameById[vId] ?: vId
            val statusLabel = when (rec.status) {
                "DONE" -> "已接种"
                "SKIPPED" -> "已跳过"
                else -> rec.status
            }
            w.write(
                csvRow(
                    childNameById[rec.childId] ?: "",
                    vName,
                    rec.doseKey,
                    statusLabel,
                    rec.doneDay?.let { LocalDate.ofEpochDay(it).toString() } ?: "",
                    rec.plannedDay?.let { LocalDate.ofEpochDay(it).toString() } ?: "",
                    rec.location,
                    rec.batchNo,
                    rec.note,
                )
            )
            w.newLine()
        }
    }

    private fun writeDiaryCsv(
        w: BufferedWriter,
        payload: BackupPayload,
        childNameById: Map<Long, String>,
        photosByOwner: Map<Pair<String, Long>, List<Photo>>,
        archivePathByRawPath: Map<String, String>,
        zoneId: ZoneId,
        cancellationCheck: () -> Unit,
    ) {
        w.write(UTF8_BOM)
        w.write(csvRow("宝宝", "时间", "发布人", "标题", "里程碑", "内容", "关联照片", "关联视频"))
        w.newLine()
        val membersBySyncId = payload.familyMembers.associateBy { it.syncId }
        val videosByDiarySyncId = payload.diaryVideos.groupBy { it.diarySyncId }
        payload.diary
            .sortedWith(compareBy<DiaryEntry>({ it.effectiveCreatedAt() }, { it.syncId }, { it.id }))
            .forEach { entry ->
                cancellationCheck()
                val timeText = com.family.babygrowth.data.Formatters.dateTimeWithSeconds(entry.effectiveCreatedAt(), zoneId)
            val authorName = com.family.babygrowth.data.FamilyRole.resolveDisplayName(
                member = entry.authorMemberSyncId?.let { membersBySyncId[it] },
                snapshotLabel = entry.authorLabelSnapshot,
            )
            val photos = photosByOwner[Photo.DIARY to entry.id]
                .orEmpty()
                .sortedBy { it.sort }
                .mapNotNull { archivePathByRawPath[it.path] }
                .joinToString(" ; ")
            val videos = videosByDiarySyncId[entry.syncId]
                .orEmpty()
                .sortedBy { it.sort }
                .mapNotNull { vid ->
                    archivePathByRawPath[vid.videoPath]?.let { arch ->
                        if (vid.durationMs > 0L) "$arch (${(vid.durationMs / 1000L).coerceAtLeast(1L)}s)" else arch
                    }
                }
                .joinToString(" ; ")
            w.write(csvRow(childNameById[entry.childId] ?: "", timeText, authorName, entry.title, entry.milestone.orEmpty(), entry.content, photos, videos))
            w.newLine()
        }
    }

    private fun writeDiaryCommentsCsv(
        w: BufferedWriter,
        payload: BackupPayload,
        childNameById: Map<Long, String>,
        zoneId: ZoneId,
        cancellationCheck: () -> Unit,
    ) {
        w.write(UTF8_BOM)
        w.write(csvRow("宝宝", "日记ID", "评论时间", "评论人", "回复对象", "评论内容"))
        w.newLine()
        val membersBySyncId = payload.familyMembers.associateBy { it.syncId }
        val commentsBySyncId = payload.diaryComments.associateBy { it.syncId }
        payload.diaryComments.sortedWith(compareBy({ it.diarySyncId }, { it.createdAt }, { it.id })).forEach { c ->
            cancellationCheck()
            val timeText = com.family.babygrowth.data.Formatters.dateTimeWithSeconds(c.createdAt, zoneId)
            val authorName = com.family.babygrowth.data.FamilyRole.resolveDisplayName(
                member = c.authorMemberSyncId?.let { membersBySyncId[it] },
                snapshotLabel = c.authorLabelSnapshot,
            )
            val replyTarget = c.replyToSyncId?.let { parentId ->
                val parent = commentsBySyncId[parentId]
                if (parent == null) {
                    "原评论已删除"
                } else {
                    com.family.babygrowth.data.FamilyRole.resolveDisplayName(
                        member = parent.authorMemberSyncId?.let { membersBySyncId[it] },
                        snapshotLabel = parent.authorLabelSnapshot,
                    )
                }
            }.orEmpty()
            w.write(csvRow(childNameById[c.childId] ?: "", c.diarySyncId, timeText, authorName, replyTarget, c.body))
            w.newLine()
        }
    }

    private fun writeMedicalCsv(
        w: BufferedWriter,
        payload: BackupPayload,
        childNameById: Map<Long, String>,
        photosByOwner: Map<Pair<String, Long>, List<Photo>>,
        archivePathByRawPath: Map<String, String>,
        zoneId: ZoneId,
        cancellationCheck: () -> Unit,
    ) {
        w.write(UTF8_BOM)
        w.write(csvRow("宝宝", "日期", "类型", "记录人", "标题/医院", "体温(℃)", "用药与症状", "医生建议/备注", "关联照片"))
        w.newLine()
        val membersBySyncId = payload.familyMembers.associateBy { it.syncId }
        payload.medical.sortedBy { it.day }.forEach { rec ->
            cancellationCheck()
            val kindLabel = when (rec.kind) {
                MedicalRecord.CHECKUP -> "儿保体检"
                MedicalRecord.ILLNESS -> "发烧/病程"
                else -> "就医"
            }
            val recorderName = com.family.babygrowth.data.FamilyRole.resolveDisplayName(
                member = (rec.recordedBySyncId ?: rec.illnessDetails?.recordedBySyncId)?.let { membersBySyncId[it] },
                snapshotLabel = rec.recordedBySnapshot.ifBlank { rec.illnessDetails?.recordedBySnapshot.orEmpty() },
            )
            val ill = rec.illnessDetails
            val tempStr = ill?.tempC?.let { String.format(Locale.US, "%.1f", it) } ?: ""
            val illSummary = if (ill != null) {
                buildList {
                    if (ill.eventTime > 0L) add(Instant.ofEpochMilli(ill.eventTime).atZone(zoneId).format(DATETIME_FMT))
                    if (!ill.medName.isNullOrBlank()) add("用药:${ill.medName} ${ill.medDose.orEmpty()}".trim())
                    if (ill.symptoms.isNotEmpty()) add("症状:${ill.symptoms.joinToString("、")}")
                }.joinToString(" | ")
            } else ""
            val photos = photosByOwner[Photo.MEDICAL to rec.id]
                .orEmpty()
                .sortedBy { it.sort }
                .mapNotNull { archivePathByRawPath[it.path] }
                .joinToString(" ; ")
            w.write(
                csvRow(
                    childNameById[rec.childId] ?: "",
                    LocalDate.ofEpochDay(rec.day).toString(),
                    kindLabel,
                    recorderName,
                    listOf(rec.title, rec.hospital).filter { it.isNotBlank() }.joinToString(" / "),
                    tempStr,
                    illSummary,
                    rec.note,
                    photos,
                )
            )
            w.newLine()
        }
    }

    private fun writeTeethCsv(
        w: BufferedWriter,
        payload: BackupPayload,
        childNameById: Map<Long, String>,
        cancellationCheck: () -> Unit,
    ) {
        w.write(UTF8_BOM)
        w.write(csvRow("宝宝", "牙位编码", "乳牙名称", "萌出日期", "备注"))
        w.newLine()
        payload.teeth.sortedBy { it.eruptedDay }.forEach { rec ->
            cancellationCheck()
            val def = ToothCatalog.byKey(rec.toothKey)
            w.write(
                csvRow(
                    childNameById[rec.childId] ?: "",
                    rec.toothKey,
                    def?.fullName ?: rec.toothKey,
                    Formatters.date(rec.eruptedDay),
                    rec.note,
                )
            )
            w.newLine()
        }
    }

    internal fun csvCell(raw: String): String {
        val neutralized = if (needsFormulaGuard(raw)) "'$raw" else raw
        val escaped = neutralized.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    private fun csvRow(vararg cols: String): String = cols.joinToString(",") { csvCell(it) }

    internal fun needsFormulaGuard(value: String): Boolean {
        if (value.isEmpty()) return false
        val firstRaw = value[0]
        if (firstRaw == '\t' || firstRaw == '\r' || firstRaw == '\n') return true
        val trimmedStart = value.dropWhile { it == ' ' || it == '\t' || it == '\r' || it == '\n' }
        if (trimmedStart.isEmpty()) return false
        val first = trimmedStart[0]
        if (first == '=' || first == '@' || first == '＝' || first == '＠' || first == '＋' || first == '－') return true
        if (first == '+' || first == '-') {
            // 仅当整个字符串不含前导空白且是合法有限数值（如 -1.2）时才放行，其余均加单引号防公式注入
            val parsed = value.toDoubleOrNull()
            if (value != trimmedStart || parsed == null || !parsed.isFinite()) return true
        }
        return false
    }

    internal fun isSafeArchiveEntry(name: String): Boolean {
        if (name.isBlank() || name.startsWith("/") || name.contains("\\")) return false
        val segments = name.split('/')
        if (segments.isEmpty()) return false
        return segments.all { seg ->
            seg.isNotEmpty() && seg != "." && seg != ".." && SAFE_SEGMENT_REGEX.matches(seg)
        }
    }

    private fun sanitizeFileToken(raw: String): String =
        raw.trim().replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').take(24)
}
