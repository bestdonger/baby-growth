package com.family.babygrowth.ui.diary

import com.family.babygrowth.data.FamilyRole
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.MediaSourceMeta
import com.family.babygrowth.data.db.DiaryComment
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.DiaryVideo
import com.family.babygrowth.data.db.FamilyMember
import com.family.babygrowth.data.db.Photo
import com.family.babygrowth.data.validCapture
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.YearMonth
import java.time.ZoneId

/**
 * 照片的稳定业务身份键：
 * 不依赖随编辑或同步重建而变化的 Photo.id，并区分同一条日记或跨日记中重复引用的同一路径。
 */
data class PhotoIdentity(
    val entryId: Long,
    val path: String,
    val occurrenceInEntry: Int,
)

data class DiaryGalleryPhoto(
    val identity: PhotoIdentity,
    val entrySyncId: String = "",
    val date: LocalDate,
    val monthKey: String,
    val caption: String,
    val displayTime: Long,
    val isVideo: Boolean = false,
    val videoPath: String? = null,
    val durationMs: Long = 0L,
) {
    val path: String get() = identity.path
    val entryId: Long get() = identity.entryId
}

sealed interface WallRow {
    val key: String

    data class MonthHeader(
        val monthKey: String,
        val count: Int,
    ) : WallRow {
        override val key: String = "month_$monthKey"
    }

    data class PhotoRow(
        override val key: String,
        val photos: List<DiaryGalleryPhoto>,
    ) : WallRow
}

data class WallMonthJump(
    val monthKey: String,
    val count: Int,
    val lazyIndex: Int,
)

data class WallLayout(
    val photos: List<DiaryGalleryPhoto>,
    val rows: List<WallRow>,
    val photoToRowIndex: Map<PhotoIdentity, Int>,
    val months: List<WallMonthJump>,
)

data class WallReturnTarget(
    val rowIndex: Int,
    val highlightIdentity: PhotoIdentity,
)

/**
 * 杂志画册风时间轴行模型（Tab 0 全部手记 / Tab 1 里程碑 共用）：
 * - 按月聚合为月龄章节头（MonthChapter），再按同日归组渲染极细时间轴与条目（EntryItem）
 * - 每个条目仍是独立 LazyColumn 项，保持大列表 100% 虚拟化与 O(1) 精准定位
 */
sealed interface DiaryTimelineRow {
    val key: String

    data class MonthChapter(
        val yearMonthKey: String,
        val ageChapterLabel: String,
        val yearMonthLabel: String,
        val entryCount: Int,
        val photoCount: Int,
        val videoCount: Int,
        val isFirstChapter: Boolean,
    ) : DiaryTimelineRow {
        override val key: String = "chapter_$yearMonthKey"
        val mediaCount: Int get() = photoCount + videoCount
    }

    data class EntryItem(
        val entry: DiaryEntry,
        val photos: List<Photo>,
        val dayDate: LocalDate,
        val isFirstInDay: Boolean,
        val isLastInDay: Boolean,
        val isFirstInMonth: Boolean,
        val isLastInMonth: Boolean,
        val isLastOverall: Boolean,
        val dayHasMilestone: Boolean,
        val dayEntryCount: Int = 1,
    ) : DiaryTimelineRow {
        override val key: String = "entry_${entry.id}"
    }
}

data class DiaryTimelineLayout(
    val rows: List<DiaryTimelineRow>,
    val entryIdToRowIndex: Map<Long, Int>,
    val entrySyncIdToRowIndex: Map<String, Int>,
)

data class TimelineEntryTarget(
    val entryId: Long,
    val rowIndex: Int,
)

object DiaryGalleryHelper {

    /**
     * 计算指定日期落入宝宝第几个完整月龄周期（与 birth.plusMonths(m) 边界严格对齐，零重叠零缝隙）：
     * - 出生前返回 -1；
     * - 出生当天起至满 1 个月前返回 0（出生首月），满 1 个月起返回 1，以此类推。
     */
    fun resolveAgeMonthIndex(
        birth: LocalDate,
        date: LocalDate,
    ): Int {
        if (date.isBefore(birth)) return -1
        val p = Period.between(birth, date)
        var m = (p.years * 12 + p.months).coerceAtLeast(0)
        while (!date.isBefore(birth.plusMonths((m + 1).toLong()))) m++
        while (m > 0 && date.isBefore(birth.plusMonths(m.toLong()))) m--
        return m
    }

    /** 按完整月龄周期索引格式化章节主标题（例如「即将到来」「出生首月」「1个月」「4个月」「1岁」「1岁3个月」） */
    fun formatAgeMonthIndexLabel(ageMonthIndex: Int): String = when {
        ageMonthIndex < 0 -> "即将到来"
        ageMonthIndex == 0 -> "出生首月"
        ageMonthIndex < 12 -> "${ageMonthIndex}个月"
        ageMonthIndex % 12 == 0 -> "${ageMonthIndex / 12}岁"
        else -> "${ageMonthIndex / 12}岁${ageMonthIndex % 12}个月"
    }

    /** 格式化月龄周期对应的起止日期区间（同年 `2026.11.25–12.24`，跨年 `2026.12.25–2027.1.24`） */
    fun formatAgeMonthPeriodRange(
        birth: LocalDate,
        ageMonthIndex: Int,
    ): String {
        if (ageMonthIndex < 0) return "出生前"
        val start = birth.plusMonths(ageMonthIndex.toLong())
        val endInclusive = birth.plusMonths((ageMonthIndex + 1).toLong()).minusDays(1)
        return if (start.year == endInclusive.year) {
            "${start.year}.${start.monthValue}.${start.dayOfMonth}–${endInclusive.monthValue}.${endInclusive.dayOfMonth}"
        } else {
            "${start.year}.${start.monthValue}.${start.dayOfMonth}–${endInclusive.year}.${endInclusive.monthValue}.${endInclusive.dayOfMonth}"
        }
    }

    /** 与月龄章节（birth.plusMonths(m)）严格对齐的精确月龄文本，消除月末生日/闰日跨界与章节标题冲突 */
    fun formatAgeConsistentWithChapter(
        birthDayEpoch: Long,
        date: LocalDate,
        birthDayText: String = "今天出生",
    ): String {
        val birth = LocalDate.ofEpochDay(birthDayEpoch)
        if (date.isBefore(birth)) return "即将到来"
        val totalDays = java.time.temporal.ChronoUnit.DAYS.between(birth, date)
        if (totalDays == 0L) return birthDayText
        val months = resolveAgeMonthIndex(birth, date)
        if (months <= 0) return "出生第${totalDays}天"
        val monthAnchor = birth.plusMonths(months.toLong())
        val remDays = java.time.temporal.ChronoUnit.DAYS.between(monthAnchor, date).coerceAtLeast(0L)
        val years = months / 12
        val remMonths = months % 12
        return when {
            years == 0 -> "${remMonths}个月${if (remDays > 0L) "${remDays}天" else ""}"
            remMonths == 0 -> "${years}岁${if (remDays > 0L) "${remDays}天" else ""}"
            else -> "${years}岁${remMonths}个月"
        }
    }

    /** 格式化月龄章节主标题（例如「即将到来」「出生首月」「4个月」「1岁」「1岁3个月」） */
    fun formatAgeChapterLabel(
        childBirthDay: Long,
        referenceDate: LocalDate,
    ): String {
        val birth = LocalDate.ofEpochDay(childBirthDay)
        return formatAgeMonthIndexLabel(resolveAgeMonthIndex(birth, referenceDate))
    }

    /**
     * 将已排序的手记列表构造成「按宝宝真实月龄周期归组 + 同日归组时间轴」扁平行列表，
     * 同时生成 entryId / entrySyncId -> rowIndex 映射，供全屏看图飞回与照片墙「看原日记」精准定位。
     */
    fun buildTimelineLayout(
        entries: List<Pair<DiaryEntry, List<Photo>>>,
        childBirthDay: Long,
        videosByDiarySyncId: Map<String, List<DiaryVideo>> = emptyMap(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): DiaryTimelineLayout {
        if (entries.isEmpty()) {
            return DiaryTimelineLayout(
                rows = emptyList(),
                entryIdToRowIndex = emptyMap(),
                entrySyncIdToRowIndex = emptyMap(),
            )
        }

        val birth = LocalDate.ofEpochDay(childBirthDay)

        data class DatedEntry(
            val entry: DiaryEntry,
            val photos: List<Photo>,
            val date: LocalDate,
            val ageMonthIndex: Int,
            val photoCount: Int,
            val videoCount: Int,
        )

        val byAgeMonth = LinkedHashMap<Int, MutableList<DatedEntry>>()
        for ((entry, photos) in entries) {
            val date = Instant.ofEpochMilli(entry.effectiveCreatedAt()).atZone(zone).toLocalDate()
            val ageMonthIdx = resolveAgeMonthIndex(birth, date)
            val videoCount = if (entry.syncId.isNotBlank()) videosByDiarySyncId[entry.syncId].orEmpty().size else 0
            byAgeMonth.getOrPut(ageMonthIdx) { mutableListOf() }.add(
                DatedEntry(
                    entry = entry,
                    photos = photos,
                    date = date,
                    ageMonthIndex = ageMonthIdx,
                    photoCount = photos.size,
                    videoCount = videoCount,
                ),
            )
        }

        val rows = ArrayList<DiaryTimelineRow>(entries.size + byAgeMonth.size)
        val entryIdToRowIndex = HashMap<Long, Int>(entries.size)
        val entrySyncIdToRowIndex = HashMap<String, Int>(entries.size)

        val chapterList = byAgeMonth.entries.toList()
        chapterList.forEachIndexed { chapterIdx, (ageMonthIdx, monthEntries) ->
            val chapterKey = if (ageMonthIdx < 0) "age_pre" else "age_$ageMonthIdx"
            rows.add(
                DiaryTimelineRow.MonthChapter(
                    yearMonthKey = chapterKey,
                    ageChapterLabel = formatAgeMonthIndexLabel(ageMonthIdx),
                    yearMonthLabel = formatAgeMonthPeriodRange(birth, ageMonthIdx),
                    entryCount = monthEntries.size,
                    photoCount = monthEntries.sumOf { it.photoCount },
                    videoCount = monthEntries.sumOf { it.videoCount },
                    isFirstChapter = chapterIdx == 0,
                ),
            )

            // 同月龄周期内按自然日归组（保持同日内原始时间顺序，避免非严格单调数据把同日拆成两段）
            val byDay = LinkedHashMap<LocalDate, MutableList<DatedEntry>>()
            for (item in monthEntries) {
                byDay.getOrPut(item.date) { mutableListOf() }.add(item)
            }

            val dayGroups = byDay.entries.toList()
            val isLastMonth = chapterIdx == chapterList.lastIndex
            var monthEntryCursor = 0
            val monthEntryTotal = monthEntries.size

            dayGroups.forEachIndexed { dayIdx, (dayDate, dayEntries) ->
                val dayHasMilestone = dayEntries.any { !it.entry.milestone.isNullOrBlank() }
                val isLastDayInMonth = dayIdx == dayGroups.lastIndex
                val dayEntryCount = dayEntries.size
                dayEntries.forEachIndexed { inDayIdx, dated ->
                    val isFirstInMonth = monthEntryCursor == 0
                    val isLastInMonth = monthEntryCursor == monthEntryTotal - 1
                    val rowIdx = rows.size
                    rows.add(
                        DiaryTimelineRow.EntryItem(
                            entry = dated.entry,
                            photos = dated.photos,
                            dayDate = dayDate,
                            isFirstInDay = inDayIdx == 0,
                            isLastInDay = inDayIdx == dayEntries.lastIndex,
                            isFirstInMonth = isFirstInMonth,
                            isLastInMonth = isLastInMonth,
                            isLastOverall = isLastMonth && isLastDayInMonth && inDayIdx == dayEntries.lastIndex,
                            dayHasMilestone = dayHasMilestone,
                            dayEntryCount = dayEntryCount,
                        ),
                    )
                    entryIdToRowIndex[dated.entry.id] = rowIdx
                    if (dated.entry.syncId.isNotBlank()) {
                        entrySyncIdToRowIndex.putIfAbsent(dated.entry.syncId, rowIdx)
                    }
                    monthEntryCursor++
                }
            }
        }

        return DiaryTimelineLayout(
            rows = rows,
            entryIdToRowIndex = entryIdToRowIndex,
            entrySyncIdToRowIndex = entrySyncIdToRowIndex,
        )
    }

    /**
     * 在时间轴布局中按「syncId 优先、防 local id 复用误跳、再退回 entryId」精准定位条目行索引；
     * 即使恢复数据中存在重复 syncId，也始终返回 resolveEntryIndex 选定条目的真实行索引，确保滚动行与高亮条目严格一致。
     */
    fun resolveTimelineTarget(
        layout: DiaryTimelineLayout,
        entries: List<Pair<DiaryEntry, List<Photo>>>,
        entryId: Long,
        entrySyncId: String = "",
    ): TimelineEntryTarget? {
        val matchedIdx = resolveEntryIndex(entries, entryId, entrySyncId) ?: return null
        val matchedEntry = entries[matchedIdx].first
        val rowIndex = layout.entryIdToRowIndex[matchedEntry.id] ?: return null
        return TimelineEntryTarget(entryId = matchedEntry.id, rowIndex = rowIndex)
    }

    /**
     * 格式化时间轴卡片右上角时间标签：
     * 每张卡片统一展示轻量日期 + 精确时分秒（同年 `12月7日 09:12:04`，跨年 `2025-12-07 09:12:04`），
     * 保证同日首条与后续卡片视觉整齐协调，且下滑浏览或单卡截屏都自带完整日期。
     */
    fun formatTimelineCardTimestamp(
        epochMillis: Long,
        todayYear: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val timePart = Formatters.timeWithSeconds(epochMillis, zone)
        val date = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
        val datePrefix = if (date.year != todayYear) {
            Formatters.date(date)
        } else {
            "${date.monthValue}月${date.dayOfMonth}日"
        }
        return "$datePrefix $timePart"
    }

    /** 格式化成长手记页头日期附注（星期 + 当天月龄，补录出生当天显示「出生当天」而非「今天出生」） */
    fun formatEditorDateHeader(
        date: LocalDate,
        childBirthDay: Long,
    ): Pair<String, String> {
        val weekday = when (date.dayOfWeek) {
            java.time.DayOfWeek.MONDAY -> "周一"
            java.time.DayOfWeek.TUESDAY -> "周二"
            java.time.DayOfWeek.WEDNESDAY -> "周三"
            java.time.DayOfWeek.THURSDAY -> "周四"
            java.time.DayOfWeek.FRIDAY -> "周五"
            java.time.DayOfWeek.SATURDAY -> "周六"
            java.time.DayOfWeek.SUNDAY -> "周日"
        }
        val ageLabel = formatAgeConsistentWithChapter(
            birthDayEpoch = childBirthDay,
            date = date,
            birthDayText = "出生当天",
        )
        return weekday to ageLabel
    }

    private fun buildCaption(
        entry: DiaryEntry,
        displayTime: Long,
        date: LocalDate,
        birthDayEpoch: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = buildString {
        append(Formatters.dateTimeWithSeconds(displayTime, zone))
            .append(" · ")
            .append(formatAgeConsistentWithChapter(birthDayEpoch, date))
        if (!entry.milestone.isNullOrBlank()) {
            append(" · ★ ").append(entry.milestone)
        } else if (entry.title.isNotBlank()) {
            append(" · ").append(entry.title)
        }
    }

    fun buildEntryGallery(
        entry: DiaryEntry,
        photos: List<Photo>,
        birthDayEpoch: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        videos: List<DiaryVideo> = emptyList(),
        useCaptureTime: Boolean = false,
    ): List<DiaryGalleryPhoto> {
        val seenCount = mutableMapOf<String, Int>()
        fun item(path: String, capturedAt: Long?, source: Int, video: DiaryVideo? = null): DiaryGalleryPhoto {
            val occ = seenCount[path] ?: 0
            seenCount[path] = occ + 1
            val displayTime = capturedAt?.takeIf { useCaptureTime && validCapture(it, source) }
                ?: entry.effectiveCreatedAt()
            val date = Instant.ofEpochMilli(displayTime).atZone(zone).toLocalDate()
            return DiaryGalleryPhoto(
                identity = PhotoIdentity(entry.id, path, occ),
                entrySyncId = entry.syncId,
                date = date,
                monthKey = "${date.year}年${date.monthValue}月",
                caption = buildCaption(entry, displayTime, date, birthDayEpoch, zone),
                displayTime = displayTime,
                isVideo = video != null,
                videoPath = video?.videoPath,
                durationMs = video?.durationMs ?: 0L,
            )
        }
        return buildList(photos.size + videos.size) {
            for (photo in photos) add(item(photo.path, photo.capturedAt, photo.captureSource))
            for (video in videos) {
                add(item(video.posterPath.ifBlank { video.videoPath }, video.capturedAt, video.captureSource, video))
            }
        }
    }

    fun buildWallLayout(
        entries: List<Pair<DiaryEntry, List<Photo>>>,
        birthDayEpoch: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        videosByDiarySyncId: Map<String, List<DiaryVideo>> = emptyMap(),
    ): WallLayout {
        val allPhotos = entries.flatMap { (entry, photos) ->
            val vids = if (entry.syncId.isNotBlank()) videosByDiarySyncId[entry.syncId].orEmpty() else emptyList()
            buildEntryGallery(entry, photos, birthDayEpoch, zone, videos = vids, useCaptureTime = true)
        }.sortedByDescending { Math.floorDiv(it.displayTime, 1_000L) }
        if (allPhotos.isEmpty()) {
            return WallLayout(
                photos = emptyList(),
                rows = emptyList(),
                photoToRowIndex = emptyMap(),
                months = emptyList(),
            )
        }

        val byMonth = linkedMapOf<String, MutableList<DiaryGalleryPhoto>>()
        for (item in allPhotos) {
            byMonth.getOrPut(item.monthKey) { mutableListOf() }.add(item)
        }

        val orderedPhotos = mutableListOf<DiaryGalleryPhoto>()
        val rows = mutableListOf<WallRow>()
        val photoToRowIndex = mutableMapOf<PhotoIdentity, Int>()
        val months = mutableListOf<WallMonthJump>()

        for ((monthKey, monthPhotos) in byMonth) {
            val headerIdx = rows.size
            months.add(WallMonthJump(monthKey = monthKey, count = monthPhotos.size, lazyIndex = headerIdx))
            rows.add(WallRow.MonthHeader(monthKey = monthKey, count = monthPhotos.size))
            orderedPhotos.addAll(monthPhotos)

            monthPhotos.chunked(3).forEachIndexed { chunkIdx, chunk ->
                val rowIdx = rows.size
                val rowKey = buildString {
                    append("row_").append(monthKey).append('_').append(chunkIdx).append('_')
                    chunk.forEachIndexed { i, photo ->
                        if (i > 0) append('|')
                        append(photo.identity.entryId)
                        append(':')
                        append(photo.identity.occurrenceInEntry)
                        append(':')
                        append(photo.identity.path)
                    }
                }
                rows.add(WallRow.PhotoRow(key = rowKey, photos = chunk))
                chunk.forEach { photo ->
                    photoToRowIndex[photo.identity] = rowIdx
                }
            }
        }

        return WallLayout(
            photos = orderedPhotos,
            rows = rows,
            photoToRowIndex = photoToRowIndex,
            months = months,
        )
    }

    /**
     * 关闭照片墙大图时，按「原身份精确匹配 → 同日记存活照片 → 原相册最近存活照片」顺序定位回最新照片墙行索引。
     */
    fun resolveWallReturnTarget(
        layout: WallLayout,
        snapshotGallery: List<DiaryGalleryPhoto>,
        dismissedIndex: Int,
    ): WallReturnTarget? {
        if (snapshotGallery.isEmpty() || layout.rows.isEmpty()) return null
        val safeIdx = dismissedIndex.coerceIn(0, snapshotGallery.lastIndex)
        val dismissed = snapshotGallery[safeIdx]

        // 1. 精确身份匹配（同步移动月份也能精准定位到新行）
        layout.photoToRowIndex[dismissed.identity]?.let { rowIdx ->
            return WallReturnTarget(rowIndex = rowIdx, highlightIdentity = dismissed.identity)
        }

        // 2. 当前附件已被删时，回退到同一条日记的其他存活照片
        layout.photos.firstOrNull { it.entryId == dismissed.entryId }?.let { sibling ->
            layout.photoToRowIndex[sibling.identity]?.let { rowIdx ->
                return WallReturnTarget(rowIndex = rowIdx, highlightIdentity = sibling.identity)
            }
        }

        // 3. 整条日记已删时，回退到原相册快照中距离最近的存活照片
        for (delta in 1 until snapshotGallery.size) {
            val nextIdx = safeIdx + delta
            if (nextIdx <= snapshotGallery.lastIndex) {
                val candidate = snapshotGallery[nextIdx].identity
                layout.photoToRowIndex[candidate]?.let { rowIdx ->
                    return WallReturnTarget(rowIndex = rowIdx, highlightIdentity = candidate)
                }
            }
            val prevIdx = safeIdx - delta
            if (prevIdx >= 0) {
                val candidate = snapshotGallery[prevIdx].identity
                layout.photoToRowIndex[candidate]?.let { rowIdx ->
                    return WallReturnTarget(rowIndex = rowIdx, highlightIdentity = candidate)
                }
            }
        }

        return null
    }

    fun resolveEntryIndex(
        entries: List<Pair<DiaryEntry, List<Photo>>>,
        entryId: Long,
        entrySyncId: String = "",
    ): Int? {
        if (entrySyncId.isNotBlank()) {
            // 若存在重复 syncId，优先命中 (id + syncId) 双匹配的精确条目
            val exactPair = entries.indexOfFirst { it.first.id == entryId && it.first.syncId == entrySyncId }
            if (exactPair >= 0) return exactPair
            val bySync = entries.indexOfFirst { it.first.syncId == entrySyncId }
            if (bySync >= 0) return bySync
            // 已有 syncId 但未命中且该 local id 已被不同 syncId 复用，不误跳到无关日记
            val sameIdEntry = entries.firstOrNull { it.first.id == entryId }
            if (sameIdEntry != null && sameIdEntry.first.syncId.isNotBlank()) return null
        }
        return entries.indexOfFirst { it.first.id == entryId }.takeIf { it >= 0 }
    }

    fun hasEditorUnsavedChanges(
        initialDate: LocalDate,
        currentDate: LocalDate,
        initialTitle: String,
        currentTitle: String,
        initialContent: String,
        currentContent: String,
        initialMilestone: String,
        currentMilestone: String,
        initialPhotos: List<String>,
        currentPhotos: List<String>,
    ): Boolean = initialDate != currentDate ||
        initialTitle != currentTitle ||
        initialContent != currentContent ||
        initialMilestone != currentMilestone ||
        initialPhotos != currentPhotos
}

data class DiaryMemoryItem(
    val label: String,
    val entry: DiaryEntry,
    val photos: List<Photo>,
    val date: LocalDate,
)

/**
 * 日记全文关键词过滤（支持空格分词 AND 匹配标题/正文/里程碑/日期）。
 */
object DiarySearchHelper {
    fun filter(
        entries: List<Pair<DiaryEntry, List<Photo>>>,
        rawQuery: String,
        zone: ZoneId = ZoneId.systemDefault(),
        commentsByDiarySyncId: Map<String, List<DiaryComment>> = emptyMap(),
        membersBySyncId: Map<String, FamilyMember> = emptyMap(),
    ): List<Pair<DiaryEntry, List<Photo>>> {
        val tokens = rawQuery.trim()
            .split(Regex("\\s+"))
            .map { it.lowercase() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return entries
        return entries.filter { (entry, _) ->
            val date = Instant.ofEpochMilli(entry.effectiveCreatedAt()).atZone(zone).toLocalDate()
            val authorName = FamilyRole.resolveDisplayName(
                member = entry.authorMemberSyncId?.let { membersBySyncId[it] },
                snapshotLabel = entry.authorLabelSnapshot,
            )
            val entryComments = if (entry.syncId.isNotBlank()) commentsByDiarySyncId[entry.syncId].orEmpty() else emptyList()
            val haystack = buildString {
                append(entry.title).append('\n')
                append(entry.content).append('\n')
                append(entry.milestone.orEmpty()).append('\n')
                append(authorName).append('\n')
                append(entry.authorLabelSnapshot).append('\n')
                append(Formatters.date(date)).append('\n')
                append("${date.monthValue}月${date.dayOfMonth}日").append('\n')
                for (c in entryComments) {
                    val cAuthor = FamilyRole.resolveDisplayName(
                        member = c.authorMemberSyncId?.let { membersBySyncId[it] },
                        snapshotLabel = c.authorLabelSnapshot,
                    )
                    append(cAuthor).append(' ').append(c.authorLabelSnapshot).append(' ').append(c.body).append('\n')
                }
            }.lowercase()
            tokens.all { token -> haystack.contains(token) }
        }
    }
}

/**
 * 「那年今日 / 整月回顾」纯逻辑：
 * 匹配 1 个月前、3 个月前、半年前、以及 1..5 年前的同日日记（仅当实际存在记录时浮现，零打扰）。
 */
object DiaryMemoryHelper {
    fun findMemories(
        entries: List<Pair<DiaryEntry, List<Photo>>>,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<DiaryMemoryItem> {
        if (entries.isEmpty()) return emptyList()
        val milestones: List<Pair<LocalDate, String>> = buildList {
            add(today.minusMonths(1) to "1 个月前的今天")
            add(today.minusMonths(3) to "3 个月前的今天")
            add(today.minusMonths(6) to "半年前的今天")
            for (y in 1..5) {
                add(today.minusYears(y.toLong()) to "${y} 年前的今天")
            }
        }
        val labelByDate = LinkedHashMap<LocalDate, String>()
        for ((d, label) in milestones) {
            if (d.isBefore(today) && !labelByDate.containsKey(d)) {
                labelByDate[d] = label
            }
        }

        val results = mutableListOf<DiaryMemoryItem>()
        val seenIds = HashSet<Long>()
        for ((entry, photos) in entries) {
            val date = Instant.ofEpochMilli(entry.effectiveCreatedAt()).atZone(zone).toLocalDate()
            val label = labelByDate[date] ?: continue
            if (seenIds.add(entry.id)) {
                results.add(DiaryMemoryItem(label = label, entry = entry, photos = photos, date = date))
            }
        }
        return results.sortedWith(
            compareByDescending<DiaryMemoryItem> { it.entry.effectiveCreatedAt() }
                .thenByDescending { it.entry.syncId }
                .thenByDescending { it.entry.id },
        )
    }
}

/** 编辑器主线程内跨批次共享。只等待不依赖自己的快路径或已占位的同内容任务。 */
internal class DiaryImportDeduper {
    private val fastRows = mutableMapOf<Job, String>()
    private val owners = mutableMapOf<String, Job>()
    private val backfillLock = Mutex()
    val hasReservations get() = owners.isNotEmpty()

    suspend fun resolve(
        fastRow: MediaSourceMeta?,
        crossPicker: Boolean,
        readHashedMeta: suspend () -> MediaSourceMeta,
        backfillDrafts: suspend (String) -> Unit,
        alreadyUsed: (MediaSourceMeta) -> Boolean,
    ): MediaSourceMeta? {
        val job = currentCoroutineContext().job
        if (fastRow != null) {
            fastRows[job] = fastRow.mediaKind
            return fastRow
        }
        val meta = readHashedMeta()
        val key = meta.verifiedContentKey()
        if (key != null) {
            if (crossPicker) {
                fastRows.filterValues { it == meta.mediaKind }.keys.joinAll()
                backfillLock.withLock { backfillDrafts(meta.mediaKind) }
            }
            // 占位者取消或失败时允许后续任务接手，成功时由最新草稿拦截重复。
            while (true) {
                val owner = owners[key] ?: break
                owner.join()
            }
        }
        if (alreadyUsed(meta)) return null
        if (key != null) owners[key] = job
        return meta
    }

    fun release(job: Job) {
        fastRows.remove(job)
        owners.values.remove(job)
    }
}

/**
 * 日记编辑器流式并发导入与“等待媒体就绪后自动保存”的纯逻辑辅助器（纯 JVM 可单测）。
 */
object DiaryMediaImportHelper {
    internal suspend fun <T : Any> backfillDrafts(
        kind: String,
        pending: MutableMap<String, T>,
        drafts: MutableMap<String, MediaSourceMeta>,
        failedThisBatch: MutableSet<String>,
        computeHash: suspend (T) -> String?,
    ) {
        for ((path, target) in pending.toMap()) {
            val meta = drafts[path] ?: continue
            if (meta.mediaKind != kind || path in failedThisBatch) continue
            val sha = computeHash(target)
            if (pending[path] != target) continue
            if (sha == null) {
                // 本批跳过，保留目标供下一次选择或保存后的后台补算重试。
                failedThisBatch.add(path)
                continue
            }
            drafts[path] = meta.copy(contentSha256 = sha)
            pending.remove(path)
        }
    }

    fun editorColumns(mediaCount: Int): Int = when {
        mediaCount <= 2 -> mediaCount
        mediaCount <= 9 -> 3
        else -> 4
    }

    fun formatImportingStatus(
        pendingPhotoCount: Int,
        pendingVideoCount: Int,
        activeVideoProgress: Float = 0f,
    ): String {
        val pct = (activeVideoProgress * 100f).toInt().coerceIn(0, 99)
        return when {
            pendingPhotoCount > 0 && pendingVideoCount > 0 ->
                "正在并发导入 $pendingPhotoCount 张照片与 $pendingVideoCount 段视频，可先继续写字"
            pendingPhotoCount > 0 ->
                "正在极速导入 $pendingPhotoCount 张照片，可先继续写字"
            pendingVideoCount > 0 && pct > 0 ->
                "正在硬件转码 $pendingVideoCount 段视频（$pct%），可先继续写字"
            pendingVideoCount > 0 ->
                "正在准备 $pendingVideoCount 段视频，可先继续写字"
            else -> ""
        }
    }

    fun formatImportNotice(
        addedCount: Int,
        failedPhotoCount: Int,
        failedVideoCount: Int,
        skippedDuplicateCount: Int,
        skippedExtraCount: Int,
        maxPerBatch: Int,
        autoSavePausedByFailure: Boolean = false,
    ): String? {
        val extraNote = if (skippedExtraCount > 0) "（单次最多导入 $maxPerBatch 项，已忽略多余 $skippedExtraCount 项）" else ""
        val dupNote = if (skippedDuplicateCount > 0) "已跳过 $skippedDuplicateCount 项已选过的照片或视频" else ""
        val pauseNote = if (autoSavePausedByFailure && (failedPhotoCount > 0 || failedVideoCount > 0)) {
            "已暂停自动保存，请检查后再点保存"
        } else {
            ""
        }
        val base = when {
            failedVideoCount > 0 && failedPhotoCount > 0 ->
                listOf(
                    if (addedCount > 0) "已添加 $addedCount 项" else "",
                    "$failedPhotoCount 张照片与 $failedVideoCount 段视频导入失败$extraNote",
                    dupNote,
                ).filter { it.isNotBlank() }.joinToString("；")
            failedVideoCount > 0 && addedCount > 0 ->
                listOf("已添加 $addedCount 项；$failedVideoCount 段视频超过 80MB 或无法读取$extraNote", dupNote)
                    .filter { it.isNotBlank() }.joinToString("；")
            failedVideoCount > 0 ->
                listOf("视频超过 80MB 或无法读取，请裁剪后重试$extraNote", dupNote)
                    .filter { it.isNotBlank() }.joinToString("；")
            failedPhotoCount > 0 && addedCount > 0 ->
                listOf("已添加 $addedCount 项，$failedPhotoCount 张照片导入失败$extraNote", dupNote)
                    .filter { it.isNotBlank() }.joinToString("；")
            failedPhotoCount > 0 ->
                listOf("所选 $failedPhotoCount 张照片导入失败，请重试$extraNote", dupNote)
                    .filter { it.isNotBlank() }.joinToString("；")
            skippedDuplicateCount > 0 && addedCount > 0 ->
                "已添加 $addedCount 项，$dupNote$extraNote"
            skippedDuplicateCount > 0 ->
                "$dupNote$extraNote"
            skippedExtraCount > 0 ->
                "已添加 $addedCount 项$extraNote"
            else -> ""
        }
        val merged = listOf(base, pauseNote).filter { it.isNotBlank() }.joinToString("；")
        return merged.ifBlank { null }
    }

    fun shouldTriggerAutoSave(
        pendingAutoSave: Boolean,
        activeImportCount: Int,
        isSaving: Boolean,
        isEnsuringAuthor: Boolean,
        hasAnyCommittedContent: Boolean,
    ): Boolean = pendingAutoSave &&
        activeImportCount == 0 &&
        !isSaving &&
        !isEnsuringAuthor &&
        hasAnyCommittedContent

    /**
     * 并发导入完成时按用户原始选择顺序插入新项，避免小图先完成把先选的大图挤到后面。
     * 未记录选择序号的原有已保存项保持最前且相对顺序不变。
     */
    fun <T> insertPreservingSelectionOrder(
        existing: List<T>,
        orderByItem: Map<T, Long>,
        newItem: T,
        newOrder: Long,
    ): List<T> {
        if (existing.isEmpty()) return listOf(newItem)
        val insertAt = existing.indexOfFirst { item ->
            val ord = orderByItem[item]
            ord != null && ord > newOrder
        }
        return if (insertAt < 0) {
            existing + newItem
        } else {
            ArrayList<T>(existing.size + 1).apply {
                addAll(existing.subList(0, insertAt))
                add(newItem)
                addAll(existing.subList(insertAt, existing.size))
            }
        }
    }
}
