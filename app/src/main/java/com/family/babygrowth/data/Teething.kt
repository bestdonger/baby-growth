package com.family.babygrowth.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

enum class ToothArch(val label: String) {
    UPPER("上颌"),
    LOWER("下颌"),
}

enum class ToothShape {
    CENTRAL_INCISOR,
    LATERAL_INCISOR,
    CANINE,
    FIRST_MOLAR,
    SECOND_MOLAR,
}

data class ToothDef(
    /** 标准 FDI 乳牙编号：上右 55..51，上左 61..65；下右 85..81，下左 71..75 */
    val key: String,
    val arch: ToothArch,
    /** 视觉从左到右排列序号（0..9），方便对称绘制牙弓 */
    val archIndex: Int,
    val shape: ToothShape,
    val shortName: String,
    val fullName: String,
    val typicalMonths: String,
)

data class ToothSlot(
    val def: ToothDef,
    val cx: Float,
    val cy: Float,
    val halfWidth: Float,
    val halfHeight: Float,
    /** 沿椭圆内法线对齐的旋转角度（度）：确保局部 +Y（切缘/尖牙尖端）在上下颌均指向口腔内侧 */
    val rotationDeg: Float,
)

/**
 * 标准 20 颗人类乳牙目录（FDI 编号体系）。
 * 牙医正视视角：左侧为宝宝右侧（55→51 / 85→81），右侧为宝宝左侧（61→65 / 71→75）。
 */
object ToothCatalog {
    val UPPER_ARCH: List<ToothDef> = listOf(
        ToothDef("55", ToothArch.UPPER, 0, ToothShape.SECOND_MOLAR, "右二磨", "右上第二乳磨牙", "约 25–33 月龄"),
        ToothDef("54", ToothArch.UPPER, 1, ToothShape.FIRST_MOLAR, "右一磨", "右上第一乳磨牙", "约 13–19 月龄"),
        ToothDef("53", ToothArch.UPPER, 2, ToothShape.CANINE, "右尖牙", "右上乳尖牙", "约 16–22 月龄"),
        ToothDef("52", ToothArch.UPPER, 3, ToothShape.LATERAL_INCISOR, "右侧切", "右上乳侧切牙", "约 9–13 月龄"),
        ToothDef("51", ToothArch.UPPER, 4, ToothShape.CENTRAL_INCISOR, "右中切", "右上乳中切牙", "约 8–12 月龄"),
        ToothDef("61", ToothArch.UPPER, 5, ToothShape.CENTRAL_INCISOR, "左中切", "左上乳中切牙", "约 8–12 月龄"),
        ToothDef("62", ToothArch.UPPER, 6, ToothShape.LATERAL_INCISOR, "左侧切", "左上乳侧切牙", "约 9–13 月龄"),
        ToothDef("63", ToothArch.UPPER, 7, ToothShape.CANINE, "左尖牙", "左上乳尖牙", "约 16–22 月龄"),
        ToothDef("64", ToothArch.UPPER, 8, ToothShape.FIRST_MOLAR, "左一磨", "左上第一乳磨牙", "约 13–19 月龄"),
        ToothDef("65", ToothArch.UPPER, 9, ToothShape.SECOND_MOLAR, "左二磨", "左上第二乳磨牙", "约 25–33 月龄"),
    )

    val LOWER_ARCH: List<ToothDef> = listOf(
        ToothDef("85", ToothArch.LOWER, 0, ToothShape.SECOND_MOLAR, "右二磨", "右下第二乳磨牙", "约 23–31 月龄"),
        ToothDef("84", ToothArch.LOWER, 1, ToothShape.FIRST_MOLAR, "右一磨", "右下第一乳磨牙", "约 14–18 月龄"),
        ToothDef("83", ToothArch.LOWER, 2, ToothShape.CANINE, "右尖牙", "右下乳尖牙", "约 17–23 月龄"),
        ToothDef("82", ToothArch.LOWER, 3, ToothShape.LATERAL_INCISOR, "右侧切", "右下乳侧切牙", "约 10–16 月龄"),
        ToothDef("81", ToothArch.LOWER, 4, ToothShape.CENTRAL_INCISOR, "右中切", "右下乳中切牙", "约 6–10 月龄"),
        ToothDef("71", ToothArch.LOWER, 5, ToothShape.CENTRAL_INCISOR, "左中切", "左下乳中切牙", "约 6–10 月龄"),
        ToothDef("72", ToothArch.LOWER, 6, ToothShape.LATERAL_INCISOR, "左侧切", "左下乳侧切牙", "约 10–16 月龄"),
        ToothDef("73", ToothArch.LOWER, 7, ToothShape.CANINE, "左尖牙", "左下乳尖牙", "约 17–23 月龄"),
        ToothDef("74", ToothArch.LOWER, 8, ToothShape.FIRST_MOLAR, "左一磨", "左下第一乳磨牙", "约 14–18 月龄"),
        ToothDef("75", ToothArch.LOWER, 9, ToothShape.SECOND_MOLAR, "左二磨", "左下第二乳磨牙", "约 23–31 月龄"),
    )

    val ALL: List<ToothDef> = UPPER_ARCH + LOWER_ARCH
    private val BY_KEY: Map<String, ToothDef> = ALL.associateBy { it.key }

    fun byKey(key: String): ToothDef? = BY_KEY[key.trim()]
}

/**
 * 纯 Kotlin 马蹄形宝宝牙弓几何布局与轮廓命中引擎（零 Android 依赖，完整可单测）。
 * 上颌 10 颗沿上半椭圆排布，下颌 10 颗沿下半椭圆镜像排布，任何屏宽下均保持一整幅对称口腔图、永不折行。
 */
object ToothArchLayout {
    // 严格左右对称的 10 个椭圆极角（度）：外侧磨牙 -> 尖牙 -> 侧切牙 -> 中切牙
    private val UPPER_ANGLES_DEG = floatArrayOf(
        -175f, -154f, -133f, -114f, -98f,
        -82f, -66f, -47f, -26f, -5f,
    )
    private val LOWER_ANGLES_DEG = floatArrayOf(
        175f, 154f, 133f, 114f, 98f,
        82f, 66f, 47f, 26f, 5f,
    )

    fun layoutSlots(widthPx: Float, heightPx: Float): List<ToothSlot> {
        if (widthPx <= 0f || heightPx <= 0f) return emptyList()
        val unit = minOf(widthPx, heightPx)
        val centerX = widthPx * 0.5f
        val upperCenterY = heightPx * 0.435f
        val lowerCenterY = heightPx * 0.565f
        val rx = widthPx * 0.365f
        val ry = heightPx * 0.295f

        fun buildArch(defs: List<ToothDef>, angles: FloatArray, cyBase: Float): List<ToothSlot> {
            return defs.mapIndexed { idx, def ->
                val deg = angles[idx]
                val rad = deg * (PI / 180.0)
                val cx = centerX + (rx * cos(rad)).toFloat()
                val cy = cyBase + (ry * sin(rad)).toFloat()
                val (hwRatio, hhRatio) = when (def.shape) {
                    ToothShape.CENTRAL_INCISOR -> 0.041f to 0.040f
                    ToothShape.LATERAL_INCISOR -> 0.036f to 0.038f
                    ToothShape.CANINE -> 0.037f to 0.041f
                    ToothShape.FIRST_MOLAR -> 0.043f to 0.045f
                    ToothShape.SECOND_MOLAR -> 0.045f to 0.047f
                }
                // 统一使用椭圆内法线方向，使局部 +Y（尖牙尖端/切缘）在上下颌均严格指向口腔内侧
                val inwardNormalAngleDeg = Math.toDegrees(atan2(-sin(rad) / ry, -cos(rad) / rx)).toFloat()
                val rot = inwardNormalAngleDeg - 90f
                ToothSlot(
                    def = def,
                    cx = cx,
                    cy = cy,
                    halfWidth = unit * hwRatio,
                    halfHeight = unit * hhRatio,
                    rotationDeg = rot,
                )
            }
        }

        return buildArch(ToothCatalog.UPPER_ARCH, UPPER_ANGLES_DEG, upperCenterY) +
            buildArch(ToothCatalog.LOWER_ARCH, LOWER_ANGLES_DEG, lowerCenterY)
    }

    /** 将牙齿局部坐标 (lx, ly) 映射到画布世界坐标 (wx, wy) */
    fun localToWorld(slot: ToothSlot, lx: Float, ly: Float): Pair<Float, Float> {
        val rad = slot.rotationDeg * (PI / 180.0)
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return (slot.cx + lx * c - ly * s) to (slot.cy + lx * s + ly * c)
    }

    /** 计算画布点击点到指定牙齿轮廓的近似有符号距离（<= 0 表示落在轮廓内部，> 0 表示距轮廓外缘的距离） */
    fun distanceToContour(slot: ToothSlot, tapX: Float, tapY: Float): Float {
        val dx = tapX - slot.cx
        val dy = tapY - slot.cy
        val rad = -slot.rotationDeg * (PI / 180.0)
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val lx = dx * c - dy * s
        val ly = dx * s + dy * c

        val cornerR = minOf(slot.halfWidth, slot.halfHeight) * 0.48f
        val qx = abs(lx) - (slot.halfWidth - cornerR)
        val qy = abs(ly) - (slot.halfHeight - cornerR)
        val outside = hypot(max(qx, 0f).toDouble(), max(qy, 0f).toDouble()).toFloat()
        val inside = minOf(max(qx, qy), 0f)
        return outside + inside - cornerR
    }

    /**
     * 基于牙齿实际轮廓逆变换的防误触命中检测：
     * 优先命中落在牙齿轮廓内部的点击，外部最多给予 tolerancePx（默认 4dp）容差，
     * 避免点在口腔大片空白区域时误触发默认选中的牙齿打开编辑器。
     */
    fun hitTest(
        tapX: Float,
        tapY: Float,
        slots: List<ToothSlot>,
        tolerancePx: Float,
    ): ToothDef? {
        if (slots.isEmpty() || tolerancePx < 0f) return null
        var best: ToothDef? = null
        var bestDist = tolerancePx
        for (slot in slots) {
            val d = distanceToContour(slot, tapX, tapY)
            if (d <= bestDist) {
                bestDist = d
                best = slot.def
            }
        }
        return best
    }
}
