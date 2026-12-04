package com.family.babygrowth.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 极简 1.5dp 统一描边矢量图标集（零额外依赖），
 * 用于替代不同安卓机型基线漂移的 Emoji（💬 / ★ / ›），确保图标与中英文文字像素级居中对齐。
 */
object JournalIcons {

    val CommentBubble: ImageVector by lazy {
        ImageVector.Builder(
            name = "JournalCommentBubble",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(20f, 11.5f)
                curveTo(20f, 15.64f, 16.42f, 19f, 12f, 19f)
                curveTo(10.67f, 19f, 9.42f, 18.7f, 8.32f, 18.17f)
                lineTo(4f, 19.5f)
                lineTo(5.2f, 15.85f)
                curveTo(4.44f, 14.59f, 4f, 13.1f, 4f, 11.5f)
                curveTo(4f, 7.36f, 7.58f, 4f, 12f, 4f)
                curveTo(16.42f, 4f, 20f, 7.36f, 20f, 11.5f)
                close()
            }
        }.build()
    }

    val ChevronRight: ImageVector by lazy {
        ImageVector.Builder(
            name = "JournalChevronRight",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9.5f, 6.5f)
                lineTo(15f, 12f)
                lineTo(9.5f, 17.5f)
            }
        }.build()
    }

    val MilestoneStar: ImageVector by lazy {
        ImageVector.Builder(
            name = "JournalMilestoneStar",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3.6f)
                lineTo(14.55f, 8.78f)
                lineTo(20.25f, 9.6f)
                lineTo(16.12f, 13.62f)
                lineTo(17.1f, 19.3f)
                lineTo(12f, 16.62f)
                lineTo(6.9f, 19.3f)
                lineTo(7.88f, 13.62f)
                lineTo(3.75f, 9.6f)
                lineTo(9.45f, 8.78f)
                close()
            }
        }.build()
    }

    val PhotoLibrary: ImageVector by lazy {
        ImageVector.Builder(
            name = "JournalPhotoLibrary",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // 外框
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.5f, 4.5f)
                horizontalLineTo(18.5f)
                curveTo(19.6f, 4.5f, 20.5f, 5.4f, 20.5f, 6.5f)
                verticalLineTo(17.5f)
                curveTo(20.5f, 18.6f, 19.6f, 19.5f, 18.5f, 19.5f)
                horizontalLineTo(5.5f)
                curveTo(4.4f, 19.5f, 3.5f, 18.6f, 3.5f, 17.5f)
                verticalLineTo(6.5f)
                curveTo(3.5f, 5.4f, 4.4f, 4.5f, 5.5f, 4.5f)
                close()
            }
            // 山峰曲线
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4.2f, 16.8f)
                lineTo(9.2f, 11.8f)
                lineTo(13.2f, 15.6f)
                lineTo(15.8f, 13.2f)
                lineTo(19.8f, 17.2f)
            }
            // 太阳圆点
            path(
                fill = SolidColor(Color.Black),
                stroke = null,
            ) {
                moveTo(15.2f, 9.2f)
                arcTo(1.3f, 1.3f, 0f, true, true, 17.8f, 9.2f)
                arcTo(1.3f, 1.3f, 0f, true, true, 15.2f, 9.2f)
                close()
            }
        }.build()
    }

    val PlayFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "JournalPlayFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = SolidColor(Color.Black),
                stroke = null,
            ) {
                moveTo(8.5f, 6.2f)
                lineTo(18.2f, 12f)
                lineTo(8.5f, 17.8f)
                close()
            }
        }.build()
    }
}
