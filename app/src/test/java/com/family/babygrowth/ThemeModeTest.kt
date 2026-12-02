package com.family.babygrowth

import androidx.compose.ui.graphics.Color
import com.family.babygrowth.data.ThemeMode
import com.family.babygrowth.ui.theme.BabyDarkColorScheme
import com.family.babygrowth.ui.theme.BabyLightColorScheme
import com.family.babygrowth.ui.theme.DarkSemanticColors
import com.family.babygrowth.ui.theme.LightSemanticColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class ThemeModeTest {

    @Test
    fun missingOrUnknownPreferenceUsesSystem() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStoredName(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStoredName(""))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStoredName("UNKNOWN_MODE"))
    }

    @Test
    fun explicitModeOverridesBothSystemModes() {
        assertFalse(ThemeMode.LIGHT.resolveDark(systemInDarkTheme = false))
        assertFalse(ThemeMode.LIGHT.resolveDark(systemInDarkTheme = true))
        assertTrue(ThemeMode.DARK.resolveDark(systemInDarkTheme = false))
        assertTrue(ThemeMode.DARK.resolveDark(systemInDarkTheme = true))
        assertFalse(ThemeMode.SYSTEM.resolveDark(systemInDarkTheme = false))
        assertTrue(ThemeMode.SYSTEM.resolveDark(systemInDarkTheme = true))
    }

    @Test
    fun quickToggleUsesEffectiveAppearanceAndPersistedNamesRoundTrip() {
        assertEquals(ThemeMode.DARK, ThemeMode.toggledFromEffective(currentlyDark = false))
        assertEquals(ThemeMode.LIGHT, ThemeMode.toggledFromEffective(currentlyDark = true))
        for (mode in ThemeMode.entries) {
            assertEquals(mode, ThemeMode.fromStoredName(mode.name))
        }
    }

    @Test
    fun semanticLightAndDarkPalettesMeetWcagContrastOverActualSurfaces() {
        val textPairs = listOf(
            // Light mode text pairs (>= 4.5:1)
            Triple("light syncing chip onPrimaryContainer/primaryContainer", BabyLightColorScheme.onPrimaryContainer, BabyLightColorScheme.primaryContainer),
            Triple("light coralText/surface", LightSemanticColors.coralText, BabyLightColorScheme.surface),
            Triple("light coralText/coralContainer", LightSemanticColors.coralText, LightSemanticColors.coralContainer),
            Triple("light onCoralContainer/coralContainer", LightSemanticColors.onCoralContainer, LightSemanticColors.coralContainer),
            Triple("light statusDone/statusDoneBg", LightSemanticColors.statusDone, LightSemanticColors.statusDoneBg),
            Triple("light statusSoon/statusSoonBg", LightSemanticColors.statusSoon, LightSemanticColors.statusSoonBg),
            Triple("light statusOverdue/statusOverdueBg", LightSemanticColors.statusOverdue, LightSemanticColors.statusOverdueBg),
            Triple("light statusUpcoming/statusUpcomingBg", LightSemanticColors.statusUpcoming, LightSemanticColors.statusUpcomingBg),
            Triple("light accentMilk/accentMilkBg", LightSemanticColors.accentMilk, LightSemanticColors.accentMilkBg),
            Triple("light onAccentMilk/accentMilk", LightSemanticColors.onAccentMilk, LightSemanticColors.accentMilk),
            Triple("light accentSleep/accentSleepBg", LightSemanticColors.accentSleep, LightSemanticColors.accentSleepBg),
            Triple("light onAccentSleep/accentSleep", LightSemanticColors.onAccentSleep, LightSemanticColors.accentSleep),
            Triple("light accentDiaper/accentDiaperBg", LightSemanticColors.accentDiaper, LightSemanticColors.accentDiaperBg),
            Triple("light accentSolid/accentSolidBg", LightSemanticColors.accentSolid, LightSemanticColors.accentSolidBg),
            Triple("light accentPaid/accentPaidBg", LightSemanticColors.accentPaid, LightSemanticColors.accentPaidBg),
            // Dark mode text pairs (>= 4.5:1)
            Triple("dark syncing chip onPrimaryContainer/primaryContainer", BabyDarkColorScheme.onPrimaryContainer, BabyDarkColorScheme.primaryContainer),
            Triple("dark onBackground/background", BabyDarkColorScheme.onBackground, BabyDarkColorScheme.background),
            Triple("dark onSurface/surface", BabyDarkColorScheme.onSurface, BabyDarkColorScheme.surface),
            Triple("dark onSurfaceVariant/surface", BabyDarkColorScheme.onSurfaceVariant, BabyDarkColorScheme.surface),
            Triple("dark coralText/surface", DarkSemanticColors.coralText, BabyDarkColorScheme.surface),
            Triple("dark coralText/coralContainer", DarkSemanticColors.coralText, DarkSemanticColors.coralContainer),
            Triple("dark onCoralContainer/coralContainer", DarkSemanticColors.onCoralContainer, DarkSemanticColors.coralContainer),
            Triple("dark statusDone/statusDoneBg", DarkSemanticColors.statusDone, DarkSemanticColors.statusDoneBg),
            Triple("dark onStatusDone/statusDone", DarkSemanticColors.onStatusDone, DarkSemanticColors.statusDone),
            Triple("dark statusSoon/statusSoonBg", DarkSemanticColors.statusSoon, DarkSemanticColors.statusSoonBg),
            Triple("dark statusOverdue/statusOverdueBg", DarkSemanticColors.statusOverdue, DarkSemanticColors.statusOverdueBg),
            Triple("dark statusUpcoming/statusUpcomingBg", DarkSemanticColors.statusUpcoming, DarkSemanticColors.statusUpcomingBg),
            Triple("dark accentMilk/accentMilkBg", DarkSemanticColors.accentMilk, DarkSemanticColors.accentMilkBg),
            Triple("dark onAccentMilk/accentMilk", DarkSemanticColors.onAccentMilk, DarkSemanticColors.accentMilk),
            Triple("dark accentSleep/accentSleepBg", DarkSemanticColors.accentSleep, DarkSemanticColors.accentSleepBg),
            Triple("dark onAccentSleep/accentSleep", DarkSemanticColors.onAccentSleep, DarkSemanticColors.accentSleep),
            Triple("dark accentDiaper/accentDiaperBg", DarkSemanticColors.accentDiaper, DarkSemanticColors.accentDiaperBg),
            Triple("dark accentSolid/accentSolidBg", DarkSemanticColors.accentSolid, DarkSemanticColors.accentSolidBg),
            Triple("dark accentPaid/accentPaidBg", DarkSemanticColors.accentPaid, DarkSemanticColors.accentPaidBg),
        )
        for ((name, fg, bg) in textPairs) {
            val ratio = contrastRatio(compositeOver(fg, bg), bg)
            assertTrue("$name contrast $ratio < 4.5", ratio >= 4.5)
        }

        // Chart & meaningful graphical marks (>= 3.0:1)
        val graphicPairs = listOf(
            Triple("light whoRefMedian/surface", LightSemanticColors.whoRefMedian, BabyLightColorScheme.surface),
            Triple("dark whoRefMedian/surface", DarkSemanticColors.whoRefMedian, BabyDarkColorScheme.surface),
            Triple("dark whoRefOuter/surface", DarkSemanticColors.whoRefOuter, BabyDarkColorScheme.surface),
            Triple("dark primary/surface", BabyDarkColorScheme.primary, BabyDarkColorScheme.surface),
        )
        for ((name, fg, bg) in graphicPairs) {
            val ratio = contrastRatio(compositeOver(fg, bg), bg)
            assertTrue("$name contrast $ratio < 3.0", ratio >= 3.0)
        }
    }

    private fun compositeOver(fg: Color, bg: Color): Color {
        val a = fg.alpha
        return Color(
            red = fg.red * a + bg.red * (1f - a),
            green = fg.green * a + bg.green * (1f - a),
            blue = fg.blue * a + bg.blue * (1f - a),
            alpha = 1f,
        )
    }

    private fun relativeLuminance(c: Color): Double {
        fun lin(v: Float): Double =
            if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    }

    private fun contrastRatio(c1: Color, c2: Color): Double {
        val l1 = relativeLuminance(c1)
        val l2 = relativeLuminance(c2)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }
}
