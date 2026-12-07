package com.family.babygrowth.ui.share

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.toColorInt
import androidx.core.graphics.withClip
import androidx.exifinterface.media.ExifInterface
import com.family.babygrowth.data.db.DiaryEntry
import com.family.babygrowth.data.db.Photo
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

enum class YearbookStyle(val label: String) {
    WARM_CREAM("暖奶油手账"),
    FOLLOW_THEME("跟随当前主题"),
}

data class YearbookPaletteColors(
    val bgStart: Int,
    val bgEnd: Int,
    val paperBg: Int,
    val accent: Int,
    val accentSoft: Int,
    val inkPrimary: Int,
    val inkSecondary: Int,
    val tileEmptyBg: Int,
) {
    companion object {
        val WARM_CREAM = YearbookPaletteColors(
            bgStart = "#FFF8F0".toColorInt(),
            bgEnd = "#FCE9DC".toColorInt(),
            paperBg = "#FFFDF9".toColorInt(),
            accent = "#D96B52".toColorInt(),
            accentSoft = "#FBE8E0".toColorInt(),
            inkPrimary = "#3B2B26".toColorInt(),
            inkSecondary = "#7D6860".toColorInt(),
            tileEmptyBg = "#F6EFE9".toColorInt(),
        )
    }
}

data class YearbookMonthSlot(
    val monthIndex: Int, // 1..12
    val label: String,
    val photoPath: String?,
    val milestoneHint: String?,
)

data class YearbookPosterData(
    val babyName: String,
    val ageText: String,
    val headline: String,
    val slots: List<YearbookMonthSlot>,
    val daysOld: Long,
    val eruptedToothCount: Int,
    val vaccineDoneCount: Int,
    val milestoneCount: Int,
    val footerDate: String,
)

object YearbookMonthSlotPicker {
    /**
     * 按与照片窗口完全一致的 `birthDate.plusMonths(...)` 边界推导 1..12 个成长月槽，
     * 避免 1 月 31 日出生在 2 月 28 日出现月数与槽位边界错位；每月优先挑选带里程碑的日记照片。
     */
    fun buildSlots(
        birthDate: LocalDate,
        today: LocalDate,
        diaryWithPhotos: List<Pair<DiaryEntry, List<Photo>>>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<YearbookMonthSlot> {
        var slotCount = 1
        for (m in 2..12) {
            if (!today.isBefore(birthDate.plusMonths((m - 1).toLong()))) {
                slotCount = m
            } else {
                break
            }
        }

        val entriesWithDate = diaryWithPhotos.mapNotNull { (entry, photos) ->
            val firstPhoto = photos.sortedBy { it.sort }.firstOrNull()?.path ?: return@mapNotNull null
            val date = Instant.ofEpochMilli(entry.effectiveCreatedAt()).atZone(zoneId).toLocalDate()
            Triple(date, entry, firstPhoto)
        }

        return (1..slotCount).map { monthNum ->
            val start = birthDate.plusMonths((monthNum - 1).toLong())
            val endExclusive = if (monthNum == 12) {
                birthDate.plusMonths(12L).plusDays(8L)
            } else {
                birthDate.plusMonths(monthNum.toLong())
            }
            val inMonth = entriesWithDate
                .filter { (d, _, _) -> !d.isBefore(start) && d.isBefore(endExclusive) }
                .sortedWith(
                    compareByDescending<Triple<LocalDate, DiaryEntry, String>> { !it.second.milestone.isNullOrBlank() }
                        .thenBy { it.second.effectiveCreatedAt() }
                        .thenBy { it.second.syncId }
                        .thenBy { it.second.id }
                )
            val chosen = inMonth.firstOrNull()
            YearbookMonthSlot(
                monthIndex = monthNum,
                label = if (monthNum == 12) "周岁 · 第12月" else "第 $monthNum 月",
                photoPath = chosen?.third,
                milestoneHint = chosen?.second?.milestone?.takeIf { it.isNotBlank() },
            )
        }
    }
}

object YearbookPosterGenerator {
    const val FULL_WIDTH = 1080
    const val PREVIEW_WIDTH = 540
    private const val COLS = 3
    private const val MAX_DECODED_PIXELS = 4_000_000L

    fun renderBitmap(
        data: YearbookPosterData,
        photoResolver: (String) -> File?,
        colors: YearbookPaletteColors = YearbookPaletteColors.WARM_CREAM,
        targetWidth: Int = FULL_WIDTH,
        isCancelled: () -> Boolean = { false },
    ): Bitmap? {
        if (isCancelled()) return null
        val scale = targetWidth.toFloat() / FULL_WIDTH.toFloat()
        val rows = ceil(data.slots.size.coerceAtLeast(1) / COLS.toFloat()).toInt().coerceIn(1, 4)
        val headerHeight = 250
        val tileSize = 286
        val tileGap = 20
        val gridHeight = rows * tileSize + (rows - 1) * tileGap
        val statsHeight = 160
        val footerHeight = 96
        val cardTop = 54
        val cardPaddingX = 48
        val cardInnerPadding = 34
        val logicalHeight = cardTop + headerHeight + gridHeight + 40 + statsHeight + footerHeight + 54
        val pixelHeight = (logicalHeight * scale).roundToInt().coerceAtLeast(1)

        val bmp = createBitmap(targetWidth, pixelHeight)
        val canvas = Canvas(bmp)
        canvas.scale(scale, scale)

        // 1. 渐变底色
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, FULL_WIDTH.toFloat(), logicalHeight.toFloat(),
                intArrayOf(colors.bgStart, colors.bgEnd),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, FULL_WIDTH.toFloat(), logicalHeight.toFloat(), bgPaint)

        // 2. 主圆角画纸
        val cardRect = RectF(
            cardPaddingX.toFloat(),
            cardTop.toFloat(),
            (FULL_WIDTH - cardPaddingX).toFloat(),
            (logicalHeight - 54).toFloat(),
        )
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.paperBg
            setShadowLayer(24f, 0f, 10f, Color.argb(28, 40, 28, 22))
        }
        canvas.drawRoundRect(cardRect, 42f, 42f, cardPaint)

        val contentLeft = cardRect.left + cardInnerPadding
        val contentRight = cardRect.right - cardInnerPadding
        val contentCenterX = (contentLeft + contentRight) / 2f

        // 3. 顶部标题区
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.accentSoft }
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.accent
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val pillLabel = "宝宝成长年鉴 · ${data.ageText}"
        val pillW = (badgeTextPaint.measureText(pillLabel) + 56f).coerceAtMost(contentRight - contentLeft)
        val pillRect = RectF(contentCenterX - pillW / 2f, cardRect.top + 38f, contentCenterX + pillW / 2f, cardRect.top + 88f)
        canvas.drawRoundRect(pillRect, 25f, 25f, badgePaint)
        canvas.drawText(pillLabel, contentCenterX, pillRect.centerY() + 10f, badgeTextPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.inkPrimary
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val clippedTitle = ellipsizeText(data.headline.ifBlank { "${data.babyName}的成长年鉴" }, titlePaint, contentRight - contentLeft)
        canvas.drawText(clippedTitle, contentCenterX, cardRect.top + 158f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.inkSecondary
            textSize = 27f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("记录每一个闪闪发光的瞬间 · ${data.footerDate}", contentCenterX, cardRect.top + 206f, subPaint)

        // 4. 月度照片网格
        val gridTop = cardRect.top + headerHeight
        val gridTotalW = COLS * tileSize + (COLS - 1) * tileGap
        val gridLeft = contentCenterX - gridTotalW / 2f
        val reqTilePx = (tileSize * scale).roundToInt().coerceAtLeast(120)

        val emptyTilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.tileEmptyBg }
        val emptyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.inkSecondary
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        val tileTagBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 26, 22, 20) }
        val tileTagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(30, 60, 45, 40)
        }

        for ((index, slot) in data.slots.withIndex()) {
            if (isCancelled()) {
                bmp.recycle()
                return null
            }
            val r = index / COLS
            val c = index % COLS
            val left = gridLeft + c * (tileSize + tileGap)
            val top = gridTop + r * (tileSize + tileGap)
            val rect = RectF(left, top, left + tileSize, top + tileSize)

            val photoBmp = slot.photoPath?.let(photoResolver)?.let { decodeSampledCenterBitmap(it, reqTilePx, reqTilePx) }
            if (photoBmp != null) {
                val clipPath = Path().apply { addRoundRect(rect, 24f, 24f, Path.Direction.CW) }
                canvas.withClip(clipPath) {
                    drawCenterCrop(this, photoBmp, rect)
                }
                photoBmp.recycle()
            } else {
                canvas.drawRoundRect(rect, 24f, 24f, emptyTilePaint)
                canvas.drawText("待补充照片", rect.centerX(), rect.centerY() + 8f, emptyTextPaint)
            }
            canvas.drawRoundRect(rect, 24f, 24f, borderPaint)

            val tagText = slot.label
            val tagW = tileTagTextPaint.measureText(tagText) + 28f
            val tagRect = RectF(rect.left + 12f, rect.top + 12f, rect.left + 12f + tagW, rect.top + 48f)
            canvas.drawRoundRect(tagRect, 18f, 18f, tileTagBgPaint)
            canvas.drawText(tagText, tagRect.left + 14f, tagRect.bottom - 10f, tileTagTextPaint)
        }

        // 5. 底部年度核心数字徽章
        val statsTop = gridTop + gridHeight + 40f
        val statsRect = RectF(contentLeft, statsTop, contentRight, statsTop + statsHeight)
        val statsBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.accentSoft }
        canvas.drawRoundRect(statsRect, 28f, 28f, statsBgPaint)

        val statItems = listOf(
            "${data.daysOld}天" to "相伴时光",
            "${data.eruptedToothCount}颗" to "已出乳牙",
            "${data.vaccineDoneCount}剂" to "已打疫苗",
            "${data.milestoneCount}次" to "成长里程碑",
        )
        val statValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.accent
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val statLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.inkSecondary
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        val cellW = statsRect.width() / statItems.size
        statItems.forEachIndexed { idx, (value, label) ->
            val cx = statsRect.left + cellW * (idx + 0.5f)
            canvas.drawText(value, cx, statsRect.top + 74f, statValPaint)
            canvas.drawText(label, cx, statsRect.top + 120f, statLblPaint)
        }

        // 6. 底部落款
        val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.inkSecondary
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("宝宝成长记 · 珍藏第一年的每一刻", contentCenterX, cardRect.bottom - 34f, footPaint)

        return bmp
    }

    private fun ellipsizeText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun decodeSampledCenterBitmap(file: File, reqW: Int, reqH: Int): Bitmap? {
        if (!file.exists()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null
            var sample = 1
            while (
                (srcW / (sample * 2) >= reqW && srcH / (sample * 2) >= reqH) ||
                ((srcW.toLong() / sample) * (srcH.toLong() / sample) > MAX_DECODED_PIXELS)
            ) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            val orientation = runCatching {
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val matrix = Matrix().apply {
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                    ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> {
                        postRotate(90f)
                        postScale(-1f, 1f)
                    }
                    ExifInterface.ORIENTATION_TRANSVERSE -> {
                        postRotate(270f)
                        postScale(-1f, 1f)
                    }
                }
            }
            if (matrix.isIdentity) {
                decoded
            } else {
                val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                if (rotated != decoded) decoded.recycle()
                rotated
            }
        }.getOrNull()
    }

    private fun drawCenterCrop(canvas: Canvas, src: Bitmap, dst: RectF) {
        val scale = max(dst.width() / src.width, dst.height() / src.height)
        val drawW = src.width * scale
        val drawH = src.height * scale
        val dx = dst.left - (drawW - dst.width()) / 2f
        val dy = dst.top - (drawH - dst.height()) / 2f
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(src, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
}
