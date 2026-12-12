package com.family.babygrowth.data

import com.family.babygrowth.data.db.DiaryVideo
import com.family.babygrowth.data.db.Photo
import kotlinx.coroutines.CancellationException
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.time.temporal.ChronoField
import java.util.Locale

data class CaptureTime(val millis: Long, val source: Int)

private val exifDate = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)
private val videoDate = DateTimeFormatterBuilder().appendPattern("uuuuMMdd'T'HHmmss")
    .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
    .optionalStart().appendOffsetId().optionalEnd()
    .toFormatter(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

internal fun parseCapture(raw: String?, offset: String?, zone: ZoneId = ZoneId.systemDefault()): Long? {
    if (raw.isNullOrBlank()) return null
    return try {
        val format = when (raw.getOrNull(4)) {
            ':' -> exifDate
            '-' -> DateTimeFormatter.ISO_DATE_TIME
            else -> videoDate
        }
        val parsed = format.parse(raw.trim())
        val effectiveZone = when {
            parsed.isSupported(ChronoField.OFFSET_SECONDS) -> ZoneOffset.from(parsed)
            !offset.isNullOrBlank() -> ZoneOffset.of(offset.trim())
            else -> zone
        }
        val local = LocalDateTime.from(parsed)
        if (local.year !in 1..9999) null else local.atZone(effectiveZone).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        null
    }
}

private val validMillis = 1L..253402300799999L // 到公元 9999 年底，排除 0 和明显越界的时间戳

internal fun validCapture(millis: Long?, source: Int): Boolean =
    source in 1..2 && millis != null && millis in validMillis

internal fun bestCapture(a: CaptureTime?, b: CaptureTime?): CaptureTime? {
    if (a == null || !validCapture(a.millis, a.source)) return b?.takeIf { validCapture(it.millis, it.source) }
    if (b == null || !validCapture(b.millis, b.source)) return a
    return if (a.source > b.source || (a.source == b.source && a.millis <= b.millis)) a else b
}

internal fun Photo.withCaptureFrom(other: Photo?): Photo {
    val time = bestCapture(
        capturedAt?.let { CaptureTime(it, captureSource) },
        other?.capturedAt?.let { CaptureTime(it, other.captureSource) },
    )
    return copy(capturedAt = time?.millis, captureSource = time?.source ?: 0)
}

internal fun DiaryVideo.withCaptureFrom(other: DiaryVideo?): DiaryVideo {
    val time = bestCapture(
        capturedAt?.let { CaptureTime(it, captureSource) },
        other?.capturedAt?.let { CaptureTime(it, other.captureSource) },
    )
    return copy(capturedAt = time?.millis, captureSource = time?.source ?: 0)
}

internal fun readCapture(original: () -> Long?, dateTakenMs: Long): CaptureTime? {
    val millis = try {
        original()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    return when {
        millis != null && millis in validMillis -> CaptureTime(millis, 2)
        dateTakenMs in validMillis -> CaptureTime(dateTakenMs, 1)
        else -> null
    }
}

internal fun diaryPhotos(
    id: Long,
    paths: List<String>,
    oldPhotos: List<Photo>,
    captureByPath: Map<String, CaptureTime>,
): List<Photo> {
    val saved = oldPhotos.groupBy { it.path }.mapValues { it.value.iterator() }
    return paths.mapIndexed { index, path ->
        val capture = captureByPath[path]
        saved[path]?.takeIf { it.hasNext() }?.next()?.copy(id = 0, ownerId = id, sort = index) ?: Photo(
            ownerType = Photo.DIARY, ownerId = id, path = path, sort = index,
            capturedAt = capture?.millis, captureSource = capture?.source ?: 0,
        )
    }
}
