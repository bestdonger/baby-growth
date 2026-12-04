package com.family.babygrowth.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.family.babygrowth.data.ThemePalette

// 固定暖色海报专用常量（仅用于 ShareCardGenerator 导出长图，运行态界面请使用 MaterialTheme.colorScheme 或 AppTheme.colors）
val Coral = Color(0xFFE8776B)
val CoralDark = Color(0xFFC95A4E)
val CoralContainer = Color(0xFFFFE5E0)
val Cream = Color(0xFFFFFBF6)
val WarmWhite = Color(0xFFFFFFFF)
val SoftPeach = Color(0xFFFFF2EC)
val WarmBrown = Color(0xFF3E2D28)
val MutedBrown = Color(0xFF7D6B65)
val OutlineWarm = Color(0xFFE8DBD5)

@Immutable
data class AppSemanticColors(
    val isDark: Boolean,
    // 随主题变化的主品牌文字与容器配对
    val brandText: Color,
    val brandContainer: Color,
    val onBrandContainer: Color,
    // 首页 Hero 封面专属双色渐变与文字色（让不同主题在第一屏拥有鲜明画风辨识度）
    val heroGradientStart: Color,
    val heroGradientEnd: Color,
    val heroOnBg: Color,
    val heroGlassBg: Color,
    val heroMuted: Color,
    // T3 主动作纵渐变与 T1/T2 悬浮 Dock 专属材质色（12 组均经 sRGB 对比度实测）
    val primaryTop: Color,
    val primaryBottom: Color,
    val milkTop: Color,
    val milkBottom: Color,
    val dockBg: Color,
    val dockFg: Color,
    val dockActiveBg: Color,
    val dockActiveFg: Color,
    val dockBorder: Color,
    val specular: Color,
    val wash: Color,
    val mutedInk: Color,
    val stamp: Color,
    val stampBg: Color,
    // 全局稳定医疗/接种状态色（均满足 WCAG 4.5:1 文本对比度）
    val statusDone: Color,
    val statusDoneBg: Color,
    val onStatusDone: Color,
    val statusSoon: Color,
    val statusSoonBg: Color,
    val onStatusSoon: Color,
    val statusOverdue: Color,
    val statusOverdueBg: Color,
    val onStatusOverdue: Color,
    val statusUpcoming: Color,
    val statusUpcomingBg: Color,
    // 全局稳定照护与疫苗分类点缀色（不随主题漂移，保证切换配色不误读）
    val accentMilk: Color,
    val onAccentMilk: Color,
    val accentMilkBg: Color,
    val accentSleep: Color,
    val onAccentSleep: Color,
    val accentSleepBg: Color,
    val accentDiaper: Color,
    val onAccentDiaper: Color,
    val accentDiaperBg: Color,
    val accentSolid: Color,
    val onAccentSolid: Color,
    val accentSolidBg: Color,
    val accentPaid: Color,
    val accentPaidBg: Color,
    val accentFree: Color,
    val accentFreeBg: Color,
    // 生长曲线与图表专用色
    val whoBandOuter: Color,
    val whoBandInner: Color,
    val whoRefMedian: Color,
    val whoRefOuter: Color,
    val chartBabyLine: Color,
    val chartSelectionLine: Color,
    val chartGrid: Color,
    val chartPointHalo: Color,
)

private val DefaultLightTheme = ThemePalettes.resolve(ThemePalette.NORD, darkTheme = false)
private val DefaultDarkTheme = ThemePalettes.resolve(ThemePalette.NORD, darkTheme = true)

val LightSemanticColors: AppSemanticColors = DefaultLightTheme.semantic
val DarkSemanticColors: AppSemanticColors = DefaultDarkTheme.semantic
val BabyLightColorScheme = DefaultLightTheme.colorScheme
val BabyDarkColorScheme = DefaultDarkTheme.colorScheme

val LocalAppSemanticColors = staticCompositionLocalOf { LightSemanticColors }

object AppTheme {
    val colors: AppSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppSemanticColors.current
}

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp, fontFeatureSettings = "tnum"),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 30.sp, fontFeatureSettings = "tnum"),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp, fontFeatureSettings = "tnum"),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp, fontFeatureSettings = "tnum"),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp, fontFeatureSettings = "tnum"),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp, fontFeatureSettings = "tnum"),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum"),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp, fontFeatureSettings = "tnum"),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp, fontFeatureSettings = "tnum"),
)

@Composable
fun BabyGrowthTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    palette: ThemePalette = ThemePalette.NORD,
    content: @Composable () -> Unit,
) {
    val resolved = ThemePalettes.resolve(palette = palette, darkTheme = darkTheme)
    CompositionLocalProvider(LocalAppSemanticColors provides resolved.semantic) {
        MaterialTheme(
            colorScheme = resolved.colorScheme,
            typography = AppTypography,
            content = content,
        )
    }
}
