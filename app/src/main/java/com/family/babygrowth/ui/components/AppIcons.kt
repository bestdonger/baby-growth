package com.family.babygrowth.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 暖萌线性母婴图标集（24dp 视口，圆头描边，零额外依赖）
 */
object AppIcons {
    private val strokeBrush = SolidColor(Color.Black)

    private fun outlineIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

    private fun ImageVector.Builder.strokePath(
        width: Float = 1.9f,
        pathBuilder: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
    ) {
        path(
            fill = null,
            stroke = strokeBrush,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = pathBuilder,
        )
    }

    /** 首页：温馨小屋 */
    val HomeHeart: ImageVector by lazy {
        outlineIcon("HomeHeart") {
            strokePath {
                moveTo(3.5f, 10.5f)
                lineTo(12f, 3.8f)
                lineTo(20.5f, 10.5f)
            }
            strokePath {
                moveTo(5.5f, 9.5f)
                verticalLineTo(19f)
                arcToRelative(1.5f, 1.5f, 0f, false, false, 1.5f, 1.5f)
                horizontalLineTo(17f)
                arcToRelative(1.5f, 1.5f, 0f, false, false, 1.5f, -1.5f)
                verticalLineTo(9.5f)
            }
            strokePath(1.7f) {
                moveTo(12f, 16.8f)
                curveTo(10.2f, 15.5f, 9f, 14.3f, 9f, 13f)
                arcToRelative(1.6f, 1.6f, 0f, false, true, 3f, -0.8f)
                arcToRelative(1.6f, 1.6f, 0f, false, true, 3f, 0.8f)
                curveTo(15f, 14.3f, 13.8f, 15.5f, 12f, 16.8f)
                close()
            }
        }
    }

    /** 疫苗：防护盾牌 + 十字 */
    val VaccineShield: ImageVector by lazy {
        outlineIcon("VaccineShield") {
            strokePath {
                moveTo(12f, 3f)
                lineTo(19f, 6f)
                verticalLineTo(11.5f)
                curveTo(19f, 16.1f, 16f, 19.6f, 12f, 21f)
                curveTo(8f, 19.6f, 5f, 16.1f, 5f, 11.5f)
                verticalLineTo(6f)
                close()
            }
            strokePath {
                moveTo(12f, 8.8f)
                verticalLineTo(14.8f)
                moveTo(9f, 11.8f)
                horizontalLineTo(15f)
            }
        }
    }

    /** 成长：平滑上升曲线 */
    val GrowthTrend: ImageVector by lazy {
        outlineIcon("GrowthTrend") {
            strokePath {
                moveTo(4f, 19.5f)
                horizontalLineTo(20f)
                moveTo(4f, 4.5f)
                verticalLineTo(19.5f)
            }
            strokePath {
                moveTo(6.5f, 15.8f)
                lineTo(10.5f, 11.8f)
                lineTo(13.8f, 13.6f)
                lineTo(19f, 7.5f)
            }
            strokePath {
                moveTo(15.8f, 7.5f)
                horizontalLineTo(19f)
                verticalLineTo(10.7f)
            }
        }
    }

    /** 日记：相册笔记 */
    val DiaryBook: ImageVector by lazy {
        outlineIcon("DiaryBook") {
            strokePath {
                moveTo(6.5f, 3.8f)
                horizontalLineTo(17.5f)
                arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
                verticalLineTo(18.2f)
                arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
                horizontalLineTo(6.5f)
                arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
                verticalLineTo(5.8f)
                arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
                close()
            }
            strokePath {
                moveTo(8.5f, 8.5f)
                horizontalLineTo(15.5f)
                moveTo(8.5f, 12.2f)
                horizontalLineTo(15.5f)
                moveTo(8.5f, 15.8f)
                horizontalLineTo(12.5f)
            }
        }
    }

    /** 我的：宝宝笑脸 */
    val BabyFace: ImageVector by lazy {
        outlineIcon("BabyFace") {
            strokePath {
                moveTo(12f, 4f)
                arcToRelative(8f, 8f, 0f, true, false, 0f, 16f)
                arcToRelative(8f, 8f, 0f, true, false, 0f, -16f)
            }
            strokePath(1.7f) {
                moveTo(12f, 4.2f)
                curveTo(11.6f, 2.4f, 13.6f, 1.8f, 14.5f, 3f)
            }
            strokePath(2.2f) {
                moveTo(9.2f, 11.2f)
                lineTo(9.2f, 11.3f)
                moveTo(14.8f, 11.2f)
                lineTo(14.8f, 11.3f)
            }
            strokePath(1.7f) {
                moveTo(9.5f, 14.8f)
                quadTo(12f, 17f, 14.5f, 14.8f)
            }
        }
    }

    /** 母乳亲喂：柔和乳滴 */
    val BreastFeed: ImageVector by lazy {
        outlineIcon("BreastFeed") {
            strokePath {
                moveTo(12f, 3.5f)
                curveTo(12f, 3.5f, 6.2f, 10.1f, 6.2f, 14.4f)
                arcToRelative(5.8f, 5.8f, 0f, false, false, 11.6f, 0f)
                curveTo(17.8f, 10.1f, 12f, 3.5f, 12f, 3.5f)
                close()
            }
            strokePath(1.6f) {
                moveTo(9.4f, 14.6f)
                arcToRelative(2.6f, 2.6f, 0f, false, false, 2.6f, 2.6f)
            }
        }
    }

    /** 喂奶：奶瓶 */
    val MilkBottle: ImageVector by lazy {
        outlineIcon("MilkBottle") {
            strokePath {
                moveTo(10f, 3.2f)
                curveTo(10f, 2.3f, 14f, 2.3f, 14f, 3.2f)
                verticalLineTo(5.2f)
                horizontalLineTo(10f)
                close()
            }
            strokePath {
                moveTo(8.2f, 5.4f)
                horizontalLineTo(15.8f)
                verticalLineTo(8f)
                horizontalLineTo(8.2f)
                close()
            }
            strokePath {
                moveTo(8.5f, 8f)
                horizontalLineTo(15.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, 1.5f)
                verticalLineTo(18.5f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, -2.2f, 2.2f)
                horizontalLineTo(9.2f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, -2.2f, -2.2f)
                verticalLineTo(9.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, -1.5f)
                close()
            }
            strokePath(1.6f) {
                moveTo(10f, 12f)
                horizontalLineTo(12.5f)
                moveTo(10f, 15.2f)
                horizontalLineTo(13.5f)
            }
        }
    }

    /** 睡眠：弯月与小星 */
    val SleepMoon: ImageVector by lazy {
        outlineIcon("SleepMoon") {
            strokePath {
                moveTo(18.5f, 14.6f)
                arcToRelative(7.2f, 7.2f, 0f, false, true, -9.1f, -9.1f)
                arcToRelative(7.5f, 7.5f, 0f, true, false, 9.1f, 9.1f)
                close()
            }
            strokePath(1.6f) {
                moveTo(16.5f, 5f)
                verticalLineTo(8f)
                moveTo(15f, 6.5f)
                horizontalLineTo(18f)
            }
        }
    }

    /** 尿布：小裤裤 */
    val Diaper: ImageVector by lazy {
        outlineIcon("Diaper") {
            strokePath {
                moveTo(4.5f, 7.5f)
                horizontalLineTo(19.5f)
                verticalLineTo(11f)
                curveTo(19.5f, 15.8f, 15.5f, 19f, 12f, 19f)
                curveTo(8.5f, 19f, 4.5f, 15.8f, 4.5f, 11f)
                close()
            }
            strokePath(1.6f) {
                moveTo(4.5f, 11f)
                horizontalLineTo(8.2f)
                moveTo(15.8f, 11f)
                horizontalLineTo(19.5f)
            }
        }
    }

    /** 辅食：小碗 */
    val SolidBowl: ImageVector by lazy {
        outlineIcon("SolidBowl") {
            strokePath {
                moveTo(4f, 11.5f)
                horizontalLineTo(20f)
                curveTo(19.5f, 16.2f, 16.2f, 19f, 12f, 19f)
                curveTo(7.8f, 19f, 4.5f, 16.2f, 4f, 11.5f)
                close()
            }
            strokePath(1.6f) {
                moveTo(9f, 6.2f)
                curveTo(9f, 7.5f, 9.8f, 7.8f, 9.8f, 9f)
                moveTo(14.5f, 6.2f)
                curveTo(14.5f, 7.5f, 15.3f, 7.8f, 15.3f, 9f)
            }
        }
    }

    /** 分享纪念卡 */
    val ShareCard: ImageVector by lazy {
        outlineIcon("ShareCard") {
            strokePath {
                moveTo(4.5f, 6f)
                horizontalLineTo(19.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, 1.5f)
                verticalLineTo(17.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, 1.5f)
                horizontalLineTo(4.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, -1.5f)
                verticalLineTo(7.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, -1.5f)
                close()
            }
            strokePath(1.6f) {
                moveTo(6.5f, 15.8f)
                lineTo(10.2f, 12.2f)
                lineTo(13.2f, 14.8f)
                lineTo(16.2f, 11.8f)
                lineTo(18.5f, 14.2f)
            }
            strokePath(2f) {
                moveTo(9f, 9.8f)
                lineTo(9.1f, 9.8f)
            }
        }
    }

    /** 云端同步 */
    val CloudSync: ImageVector by lazy {
        outlineIcon("CloudSync") {
            strokePath {
                moveTo(7.5f, 18f)
                horizontalLineTo(17.2f)
                arcToRelative(3.8f, 3.8f, 0f, false, false, 0.5f, -7.5f)
                arcToRelative(5.2f, 5.2f, 0f, false, false, -10.1f, -1.2f)
                arcToRelative(4.2f, 4.2f, 0f, false, false, -0.1f, 8.7f)
                close()
            }
            strokePath(1.6f) {
                moveTo(12f, 11.2f)
                verticalLineTo(15.6f)
                moveTo(10.2f, 13f)
                lineTo(12f, 11.2f)
                lineTo(13.8f, 13f)
            }
        }
    }

    /** 相机角标 */
    val Camera: ImageVector by lazy {
        outlineIcon("Camera") {
            strokePath {
                moveTo(4.5f, 8.5f)
                horizontalLineTo(7.5f)
                lineTo(9f, 6.2f)
                horizontalLineTo(15f)
                lineTo(16.5f, 8.5f)
                horizontalLineTo(19.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, 1.5f)
                verticalLineTo(17.2f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, 1.5f)
                horizontalLineTo(4.5f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, -1.5f)
                verticalLineTo(10f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, -1.5f)
                close()
            }
            strokePath {
                moveTo(12f, 10.6f)
                arcToRelative(2.8f, 2.8f, 0f, true, false, 0f, 5.6f)
                arcToRelative(2.8f, 2.8f, 0f, true, false, 0f, -5.6f)
            }
        }
    }

    /** 体检听诊 / 医疗箱 */
    val MedicalCross: ImageVector by lazy {
        outlineIcon("MedicalCross") {
            strokePath {
                moveTo(5f, 7.5f)
                horizontalLineTo(19f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, 1.8f, 1.8f)
                verticalLineTo(17.7f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, -1.8f, 1.8f)
                horizontalLineTo(5f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, -1.8f, -1.8f)
                verticalLineTo(9.3f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, 1.8f, -1.8f)
                close()
            }
            strokePath {
                moveTo(9f, 7.5f)
                verticalLineTo(5.8f)
                arcToRelative(1.2f, 1.2f, 0f, false, true, 1.2f, -1.2f)
                horizontalLineTo(13.8f)
                arcToRelative(1.2f, 1.2f, 0f, false, true, 1.2f, 1.2f)
                verticalLineTo(7.5f)
            }
            strokePath {
                moveTo(12f, 11f)
                verticalLineTo(16f)
                moveTo(9.5f, 13.5f)
                horizontalLineTo(14.5f)
            }
        }
    }

    /** 浅色模式切换：太阳 */
    val Sun: ImageVector by lazy {
        outlineIcon("Sun") {
            strokePath {
                moveTo(12f, 8f)
                arcToRelative(4f, 4f, 0f, true, false, 0f, 8f)
                arcToRelative(4f, 4f, 0f, true, false, 0f, -8f)
                close()
            }
            strokePath {
                moveTo(12f, 3f); verticalLineTo(5f)
                moveTo(12f, 19f); verticalLineTo(21f)
                moveTo(3f, 12f); horizontalLineTo(5f)
                moveTo(19f, 12f); horizontalLineTo(21f)
                moveTo(5.6f, 5.6f); lineTo(7.1f, 7.1f)
                moveTo(16.9f, 16.9f); lineTo(18.4f, 18.4f)
                moveTo(18.4f, 5.6f); lineTo(16.9f, 7.1f)
                moveTo(7.1f, 16.9f); lineTo(5.6f, 18.4f)
            }
        }
    }

    /** 辅食台账：宝宝辅食碗与小勺 */
    val SolidFood: ImageVector by lazy {
        outlineIcon("SolidFood") {
            strokePath {
                moveTo(4f, 12f)
                horizontalLineTo(20f)
                curveTo(19.7f, 16.6f, 16.5f, 19.5f, 12f, 19.5f)
                curveTo(7.5f, 19.5f, 4.3f, 16.6f, 4f, 12f)
                close()
            }
            strokePath {
                moveTo(9f, 19.5f)
                horizontalLineTo(15f)
            }
            strokePath {
                moveTo(14.5f, 12f)
                lineTo(18.5f, 5.5f)
            }
            strokePath(1.6f) {
                moveTo(9f, 8.8f)
                curveTo(9f, 7.6f, 10.2f, 7.2f, 10.2f, 6f)
                moveTo(12f, 8.8f)
                curveTo(12f, 7.6f, 13.2f, 7.2f, 13.2f, 6f)
            }
        }
    }

    /** 更新安装：向下箭头 + 托盘 */
    val UpdateInstall: ImageVector by lazy {
        outlineIcon("UpdateInstall") {
            strokePath(2.0f) {
                moveTo(12f, 4.5f)
                verticalLineTo(14.5f)
                moveTo(8.2f, 10.8f)
                lineTo(12f, 14.8f)
                lineTo(15.8f, 10.8f)
            }
            strokePath(2.0f) {
                moveTo(5.5f, 16.5f)
                verticalLineTo(18f)
                arcToRelative(1.5f, 1.5f, 0f, false, false, 1.5f, 1.5f)
                horizontalLineTo(17f)
                arcToRelative(1.5f, 1.5f, 0f, false, false, 1.5f, -1.5f)
                verticalLineTo(16.5f)
            }
        }
    }

    /** 睡眠白噪声：柔和五柱声波 */
    val SoundWave: ImageVector by lazy {
        outlineIcon("SoundWave") {
            strokePath(2.0f) {
                moveTo(4f, 10.5f)
                verticalLineTo(13.5f)
                moveTo(8f, 7.5f)
                verticalLineTo(16.5f)
                moveTo(12f, 4.8f)
                verticalLineTo(19.2f)
                moveTo(16f, 7.5f)
                verticalLineTo(16.5f)
                moveTo(20f, 10.5f)
                verticalLineTo(13.5f)
            }
        }
    }

    /** 细雨：柔云 + 轻雨点 */
    val RainDrop: ImageVector by lazy {
        outlineIcon("RainDrop") {
            strokePath {
                moveTo(7.2f, 14f)
                horizontalLineTo(17.2f)
                arcToRelative(3.2f, 3.2f, 0f, false, false, 0.5f, -6.35f)
                arcToRelative(4.8f, 4.8f, 0f, false, false, -9.2f, -1.2f)
                arcToRelative(3.5f, 3.5f, 0f, false, false, -1.3f, 7.55f)
                close()
            }
            strokePath(1.8f) {
                moveTo(8.5f, 17f)
                lineTo(7.8f, 19.5f)
                moveTo(12.2f, 17f)
                lineTo(11.5f, 19.5f)
                moveTo(15.9f, 17f)
                lineTo(15.2f, 19.5f)
            }
        }
    }

    /** 海浪：两层舒缓波纹 */
    val OceanWave: ImageVector by lazy {
        outlineIcon("OceanWave") {
            strokePath(1.9f) {
                moveTo(3.5f, 10f)
                curveTo(5.5f, 7.5f, 8.2f, 7.5f, 10.2f, 10f)
                curveTo(12.2f, 12.5f, 14.8f, 12.5f, 16.8f, 10f)
                curveTo(18.1f, 8.4f, 19.4f, 8.1f, 20.5f, 8.8f)
            }
            strokePath(1.9f) {
                moveTo(3.5f, 15.8f)
                curveTo(5.5f, 13.3f, 8.2f, 13.3f, 10.2f, 15.8f)
                curveTo(12.2f, 18.3f, 14.8f, 18.3f, 16.8f, 15.8f)
                curveTo(18.1f, 14.2f, 19.4f, 13.9f, 20.5f, 14.6f)
            }
        }
    }

    /** 柔和胎音：心形 + 温和律动波 */
    val WombHeart: ImageVector by lazy {
        outlineIcon("WombHeart") {
            strokePath {
                moveTo(12f, 19.5f)
                curveTo(7.2f, 16.2f, 4.2f, 13f, 4.2f, 9.4f)
                arcToRelative(4.2f, 4.2f, 0f, false, true, 7.8f, -2.1f)
                arcToRelative(4.2f, 4.2f, 0f, false, true, 7.8f, 2.1f)
                curveTo(19.8f, 13f, 16.8f, 16.2f, 12f, 19.5f)
                close()
            }
            strokePath(1.7f) {
                moveTo(8.2f, 11.4f)
                horizontalLineTo(10.1f)
                lineTo(11.1f, 9.3f)
                lineTo(12.8f, 13.4f)
                lineTo(13.9f, 11.4f)
                horizontalLineTo(15.8f)
            }
        }
    }

    /** 柔风：空气流动线 */
    val SoftWind: ImageVector by lazy {
        outlineIcon("SoftWind") {
            strokePath {
                moveTo(4f, 9.2f)
                horizontalLineTo(14.5f)
                arcToRelative(2.2f, 2.2f, 0f, true, false, -2.2f, -2.2f)
            }
            strokePath {
                moveTo(4f, 13.2f)
                horizontalLineTo(18f)
                arcToRelative(2.2f, 2.2f, 0f, true, true, -2.2f, 2.2f)
            }
            strokePath {
                moveTo(4f, 17.2f)
                horizontalLineTo(11.5f)
            }
        }
    }

    /** 暂停双竖线 */
    val PauseBars: ImageVector by lazy {
        outlineIcon("PauseBars") {
            strokePath(2.4f) {
                moveTo(8.5f, 6.5f)
                verticalLineTo(17.5f)
                moveTo(15.5f, 6.5f)
                verticalLineTo(17.5f)
            }
        }
    }

    /** 停止圆角方块 */
    val StopSquare: ImageVector by lazy {
        outlineIcon("StopSquare") {
            strokePath(2.0f) {
                moveTo(8f, 6.5f)
                horizontalLineTo(16f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, 1.5f)
                verticalLineTo(16f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, 1.5f)
                horizontalLineTo(8f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, -1.5f)
                verticalLineTo(8f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, -1.5f)
                close()
            }
        }
    }

    /** 轻柔嘘声：柔和弧形气波 */
    val ShushWave: ImageVector by lazy {
        outlineIcon("ShushWave") {
            strokePath(2.0f) {
                moveTo(5.5f, 12f)
                arcToRelative(1.2f, 1.2f, 0f, true, false, 2.4f, 0f)
                arcToRelative(1.2f, 1.2f, 0f, true, false, -2.4f, 0f)
            }
            strokePath(1.9f) {
                moveTo(11f, 8.8f)
                curveTo(12.6f, 10.5f, 12.6f, 13.5f, 11f, 15.2f)
            }
            strokePath(1.9f) {
                moveTo(14.6f, 6.6f)
                curveTo(17.1f, 9.5f, 17.1f, 14.5f, 14.6f, 17.4f)
            }
            strokePath(1.8f) {
                moveTo(18.2f, 5f)
                curveTo(21.2f, 8.9f, 21.2f, 15.1f, 18.2f, 19f)
            }
        }
    }

    /** 暖风吹风机：极简线性吹风机 + 暖风线条 */
    val HairDryer: ImageVector by lazy {
        outlineIcon("HairDryer") {
            strokePath(1.9f) {
                moveTo(7.5f, 6.2f)
                lineTo(15.2f, 7.6f)
                verticalLineTo(12.8f)
                lineTo(7.5f, 14.2f)
                arcToRelative(4f, 4f, 0f, true, true, 0f, -8f)
                close()
            }
            strokePath(1.9f) {
                moveTo(8.2f, 14.2f)
                lineTo(6.8f, 19.5f)
                horizontalLineTo(9.8f)
                lineTo(10.8f, 13.6f)
            }
            strokePath(1.7f) {
                moveTo(17.6f, 8.2f)
                horizontalLineTo(20.6f)
                moveTo(17.6f, 10.6f)
                horizontalLineTo(21.2f)
                moveTo(17.6f, 13f)
                horizontalLineTo(20f)
            }
        }
    }
}
