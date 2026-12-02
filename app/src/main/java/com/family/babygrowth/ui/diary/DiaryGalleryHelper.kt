package com.family.babygrowth.ui.diary

import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import java.time.Instant
import java.time.LocalDate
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

object DiaryGalleryHelper {

    fun buildCaption(
        entry: DiaryEntry,
        date: LocalDate,
        birthDayEpoch: Long,
    ): String = buildString {
        append(Formatters.date(date)).append(" · ").append(Formatters.ageText(birthDayEpoch, date))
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
    ): List<DiaryGalleryPhoto> {
        if (photos.isEmpty()) return emptyList()
        val date = Instant.ofEpochMilli(entry.time).atZone(zone).toLocalDate()
        val monthKey = "${date.year}年${date.monthValue}月"
        val caption = buildCaption(entry, date, birthDayEpoch)
        val seenCount = mutableMapOf<String, Int>()
        return photos.map { photo ->
            val occ = seenCount[photo.path] ?: 0
            seenCount[photo.path] = occ + 1
            DiaryGalleryPhoto(
                identity = PhotoIdentity(
                    entryId = entry.id,
                    path = photo.path,
                    occurrenceInEntry = occ,
                ),
                entrySyncId = entry.syncId,
                date = date,
                monthKey = monthKey,
                caption = caption,
            )
        }
    }

    fun buildWallLayout(
        entries: List<Pair<DiaryEntry, List<Photo>>>,
        birthDayEpoch: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): WallLayout {
        val allPhotos = entries.flatMap { (entry, photos) ->
            buildEntryGallery(entry, photos, birthDayEpoch, zone)
        }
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
