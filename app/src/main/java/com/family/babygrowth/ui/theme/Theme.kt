package com.family.babygrowth.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// 品牌基础色（部分仍用于固定暖色导出分享长图等非主题场景）
val Coral = Color(0xFFE8776B)
val CoralDark = Color(0xFFC95A4E)
val CoralContainer = Color(0xFFFFE5E0)
val Cream = Color(0xFFFFFBF6)
val WarmWhite = Color(0xFFFFFFFF)
val SoftPeach = Color(0xFFFFF2EC)
val WarmBrown = Color(0xFF3E2D28)
val MutedBrown = Color(0xFF7D6B65)
val OutlineWarm = Color(0xFFE8DBD5)

// 兼容旧引用（主界面全部通过 AppTheme.colors 获取深浅配对语义色）
val StatusDone = Color(0xFF237A4B)
val StatusDoneBg = Color(0xFFE6F6EC)
val StatusSoon = Color(0xFFA85B00)
val StatusSoonBg = Color(0xFFFFF1E0)
val StatusOverdue = Color(0xFFC12F2F)
val StatusOverdueBg = Color(0xFFFFE8E8)
val StatusUpcoming = Color(0xFF625954)
val StatusUpcomingBg = Color(0xFFF3EFEA)

val AccentMilk = Color(0xFFB53B30)
val AccentSleep = Color(0xFF4D60B5)
val AccentDiaper = Color(0xFF176E58)
val AccentSolid = Color(0xFF965100)
val AccentPaid = Color(0xFF5D42DB)
val AccentFree = Color(0xFF237A4B)

@Immutable
data class AppSemanticColors(
    val isDark: Boolean,
    // 珊瑚主题文字与容器配对
    val coralText: Color,
    val coralContainer: Color,
    val onCoralContainer: Color,
    // 状态色（均满足 WCAG 4.5:1 文本对比度与 3:1 图标对比度）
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
    // 照护与疫苗点缀色（含实心按钮前景与柔底容器）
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
    val chartGrid: Color,
    val chartPointHalo: Color,
)

val LightSemanticColors = AppSemanticColors(
    isDark = false,
    coralText = Color(0xFFB64237),
    coralContainer = Color(0xFFFFE5E0),
    onCoralContainer = Color(0xFF5A1D17),
    statusDone = Color(0xFF237A4B),
    statusDoneBg = Color(0xFFE6F6EC),
    onStatusDone = Color(0xFFFFFFFF),
    statusSoon = Color(0xFFA85B00),
    statusSoonBg = Color(0xFFFFF1E0),
    onStatusSoon = Color(0xFFFFFFFF),
    statusOverdue = Color(0xFFC12F2F),
    statusOverdueBg = Color(0xFFFFE8E8),
    onStatusOverdue = Color(0xFFFFFFFF),
    statusUpcoming = Color(0xFF625954),
    statusUpcomingBg = Color(0xFFF3EFEA),
    accentMilk = Color(0xFFB53B30),
    onAccentMilk = Color(0xFFFFFFFF),
    accentMilkBg = Color(0xFFFDECE9),
    accentSleep = Color(0xFF4D60B5),
    onAccentSleep = Color(0xFFFFFFFF),
    accentSleepBg = Color(0xFFEAEFFC),
    accentDiaper = Color(0xFF176E58),
    onAccentDiaper = Color(0xFFFFFFFF),
    accentDiaperBg = Color(0xFFE5F5F0),
    accentSolid = Color(0xFF965100),
    onAccentSolid = Color(0xFFFFFFFF),
    accentSolidBg = Color(0xFFFDF0DF),
    accentPaid = Color(0xFF5D42DB),
    accentPaidBg = Color(0xFFEFEBFF),
    accentFree = Color(0xFF237A4B),
    accentFreeBg = Color(0xFFE6F6EC),
    whoBandOuter = Color(0x8CD7EEDD),
    whoBandInner = Color(0x8CB7E2C3),
    whoRefMedian = Color(0xFF2D8A56),
    whoRefOuter = Color(0xFF6AA882),
    chartGrid = Color(0xFFE8DBD5),
    chartPointHalo = WarmWhite,
)

val DarkSemanticColors = AppSemanticColors(
    isDark = true,
    coralText = Color(0xFFFFB4AB),
    coralContainer = Color(0xFF4B211C),
    onCoralContainer = Color(0xFFFFDAD5),
    statusDone = Color(0xFF7DDA9F),
    statusDoneBg = Color(0xFF1B3B2A),
    onStatusDone = Color(0xFF08301B),
    statusSoon = Color(0xFFFFB86B),
    statusSoonBg = Color(0xFF3F2A14),
    onStatusSoon = Color(0xFF3A2000),
    statusOverdue = Color(0xFFFF9B9B),
    statusOverdueBg = Color(0xFF4A1E1E),
    onStatusOverdue = Color(0xFF450B0B),
    statusUpcoming = Color(0xFFC6B9B3),
    statusUpcomingBg = Color(0xFF342C29),
    accentMilk = Color(0xFFFF9B8F),
    onAccentMilk = Color(0xFF4F1712),
    accentMilkBg = Color(0xFF3E221F),
    accentSleep = Color(0xFFA9B8FF),
    onAccentSleep = Color(0xFF172359),
    accentSleepBg = Color(0xFF232944),
    accentDiaper = Color(0xFF6ED8BC),
    onAccentDiaper = Color(0xFF09352A),
    accentDiaperBg = Color(0xFF1A3730),
    accentSolid = Color(0xFFFFBA6B),
    onAccentSolid = Color(0xFF3D2200),
    accentSolidBg = Color(0xFF3D2B17),
    accentPaid = Color(0xFFBFB0FF),
    accentPaidBg = Color(0xFF2D264A),
    accentFree = Color(0xFF7DDA9F),
    accentFreeBg = Color(0xFF1B3B2A),
    whoBandOuter = Color(0xA6234030),
    whoBandInner = Color(0xB82D563E),
    whoRefMedian = Color(0xFF7DDA9F),
    whoRefOuter = Color(0xFF5C9E78),
    chartGrid = Color(0xFF433733),
    chartPointHalo = Color(0xFF241E1C),
)

val LocalAppSemanticColors = staticCompositionLocalOf { LightSemanticColors }

object AppTheme {
    val colors: AppSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppSemanticColors.current
}

val BabyLightColorScheme = lightColorScheme(
    primary = Coral,
    onPrimary = Color.White,
    primaryContainer = CoralContainer,
    onPrimaryContainer = Color(0xFF5A1D17),
    secondary = Color(0xFF5F9E84),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDF3E9),
    onSecondaryContainer = Color(0xFF154230),
    tertiary = Color(0xFFEB9834),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFF1E0),
    onTertiaryContainer = Color(0xFF4D2A00),
    error = Color(0xFFC12F2F),
    onError = Color.White,
    errorContainer = Color(0xFFFFE8E8),
    onErrorContainer = Color(0xFF5B1212),
    background = Cream,
    onBackground = WarmBrown,
    surface = WarmWhite,
    onSurface = WarmBrown,
    surfaceVariant = SoftPeach,
    onSurfaceVariant = MutedBrown,
    surfaceContainerLowest = WarmWhite,
    surfaceContainerLow = Color(0xFFFFF7F2),
    surfaceContainer = Color(0xFFFFF2EC),
    surfaceContainerHigh = Color(0xFFF9E9E1),
    surfaceContainerHighest = Color(0xFFF2DFD6),
    outline = OutlineWarm,
    outlineVariant = Color(0xFFF0E5DF),
)

val BabyDarkColorScheme = darkColorScheme(
    primary = Color(0xFFFF9B8F),
    onPrimary = Color(0xFF4F1712),
    primaryContainer = Color(0xFF5C241E),
    onPrimaryContainer = Color(0xFFFFDAD5),
    secondary = Color(0xFF83C7AA),
    onSecondary = Color(0xFF0E3827),
    secondaryContainer = Color(0xFF224F3C),
    onSecondaryContainer = Color(0xFFBCEBD6),
    tertiary = Color(0xFFFFBA6B),
    onTertiary = Color(0xFF3D2200),
    tertiaryContainer = Color(0xFF4A3114),
    onTertiaryContainer = Color(0xFFFFE0BE),
    error = Color(0xFFFF9B9B),
    onError = Color(0xFF4A0E0E),
    errorContainer = Color(0xFF5B2323),
    onErrorContainer = Color(0xFFFFDADA),
    background = Color(0xFF1A1514),
    onBackground = Color(0xFFF4EAE6),
    surface = Color(0xFF241E1C),
    onSurface = Color(0xFFF4EAE6),
    surfaceVariant = Color(0xFF332A27),
    onSurfaceVariant = Color(0xFFD2C3BC),
    surfaceContainerLowest = Color(0xFF15100F),
    surfaceContainerLow = Color(0xFF1F1A18),
    surfaceContainer = Color(0xFF282220),
    surfaceContainerHigh = Color(0xFF312927),
    surfaceContainerHighest = Color(0xFF3A312E),
    outline = Color(0xFF5B4D47),
    outlineVariant = Color(0xFF3E3430),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp),
)

@Composable
fun BabyGrowthTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val semantic = if (darkTheme) DarkSemanticColors else LightSemanticColors
    CompositionLocalProvider(LocalAppSemanticColors provides semantic) {
        MaterialTheme(
            colorScheme = if (darkTheme) BabyDarkColorScheme else BabyLightColorScheme,
            typography = AppTypography,
            content = content,
        )
    }
}
