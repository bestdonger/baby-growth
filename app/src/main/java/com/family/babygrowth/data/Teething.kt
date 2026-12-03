package com.family.babygrowth.data

enum class ToothArch(val label: String) {
    UPPER("上颌"),
    LOWER("下颌"),
}

data class ToothDef(
    /** 标准 FDI 乳牙编号：上右 55..51，上左 61..65；下右 85..81，下左 71..75 */
    val key: String,
    val arch: ToothArch,
    /** 视觉从左到右排列序号（0..9），方便对称绘制牙弓 */
    val archIndex: Int,
    val shortName: String,
    val fullName: String,
    val typicalMonths: String,
)

/**
 * 标准 20 颗人类乳牙目录（FDI 编号体系）。
 * 牙医正视视角：左侧为宝宝右侧（55→51 / 85→81），右侧为宝宝左侧（61→65 / 71→75）。
 */
object ToothCatalog {
    val UPPER_ARCH: List<ToothDef> = listOf(
        ToothDef("55", ToothArch.UPPER, 0, "右二磨", "右上第二乳磨牙", "约 25–33 月龄"),
        ToothDef("54", ToothArch.UPPER, 1, "右一磨", "右上第一乳磨牙", "约 13–19 月龄"),
        ToothDef("53", ToothArch.UPPER, 2, "右尖牙", "右上乳尖牙", "约 16–22 月龄"),
        ToothDef("52", ToothArch.UPPER, 3, "右侧切", "右上乳侧切牙", "约 9–13 月龄"),
        ToothDef("51", ToothArch.UPPER, 4, "右中切", "右上乳中切牙", "约 8–12 月龄"),
        ToothDef("61", ToothArch.UPPER, 5, "左中切", "左上乳中切牙", "约 8–12 月龄"),
        ToothDef("62", ToothArch.UPPER, 6, "左侧切", "左上乳侧切牙", "约 9–13 月龄"),
        ToothDef("63", ToothArch.UPPER, 7, "左尖牙", "左上乳尖牙", "约 16–22 月龄"),
        ToothDef("64", ToothArch.UPPER, 8, "左一磨", "左上第一乳磨牙", "约 13–19 月龄"),
        ToothDef("65", ToothArch.UPPER, 9, "左二磨", "左上第二乳磨牙", "约 25–33 月龄"),
    )

    val LOWER_ARCH: List<ToothDef> = listOf(
        ToothDef("85", ToothArch.LOWER, 0, "右二磨", "右下第二乳磨牙", "约 23–31 月龄"),
        ToothDef("84", ToothArch.LOWER, 1, "右一磨", "右下第一乳磨牙", "约 14–18 月龄"),
        ToothDef("83", ToothArch.LOWER, 2, "右尖牙", "右下乳尖牙", "约 17–23 月龄"),
        ToothDef("82", ToothArch.LOWER, 3, "右侧切", "右下乳侧切牙", "约 10–16 月龄"),
        ToothDef("81", ToothArch.LOWER, 4, "右中切", "右下乳中切牙", "约 6–10 月龄"),
        ToothDef("71", ToothArch.LOWER, 5, "左中切", "左下乳中切牙", "约 6–10 月龄"),
        ToothDef("72", ToothArch.LOWER, 6, "左侧切", "左下乳侧切牙", "约 10–16 月龄"),
        ToothDef("73", ToothArch.LOWER, 7, "左尖牙", "左下乳尖牙", "约 17–23 月龄"),
        ToothDef("74", ToothArch.LOWER, 8, "左一磨", "左下第一乳磨牙", "约 14–18 月龄"),
        ToothDef("75", ToothArch.LOWER, 9, "左二磨", "左下第二乳磨牙", "约 23–31 月龄"),
    )

    val ALL: List<ToothDef> = UPPER_ARCH + LOWER_ARCH
    private val BY_KEY: Map<String, ToothDef> = ALL.associateBy { it.key }

    fun byKey(key: String): ToothDef? = BY_KEY[key.trim()]
}
