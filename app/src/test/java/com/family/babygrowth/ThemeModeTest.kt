package com.family.babygrowth

import androidx.compose.ui.graphics.Color
import com.family.babygrowth.data.ThemeMode
import com.family.babygrowth.data.ThemePalette
import com.family.babygrowth.ui.theme.ThemePalettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class ThemeModeTest {

    @Test
    fun missingOrUnknownPreferenceUsesDefaultModeAndPalette() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStoredName(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStoredName(""))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStoredName("UNKNOWN_MODE"))

        assertEquals(ThemePalette.CORAL, ThemePalette.fromStoredId(null))
        assertEquals(ThemePalette.CORAL, ThemePalette.fromStoredId(""))
        assertEquals(ThemePalette.CORAL, ThemePalette.fromStoredId("   "))
        assertEquals(ThemePalette.CORAL, ThemePalette.fromStoredId("NON_EXISTENT_PALETTE"))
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
    fun quickToggleUsesEffectiveAppearanceAndPersistedIdsRoundTrip() {
        assertEquals(ThemeMode.DARK, ThemeMode.toggledFromEffective(currentlyDark = false))
        assertEquals(ThemeMode.LIGHT, ThemeMode.toggledFromEffective(currentlyDark = true))
        for (mode in ThemeMode.entries) {
            assertEquals(mode, ThemeMode.fromStoredName(mode.name))
        }
        val ids = ThemePalette.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (palette in ThemePalette.entries) {
            assertEquals(palette, ThemePalette.fromStoredId(palette.id))
            assertEquals(palette, ThemePalette.fromStoredId(palette.name))
        }
    }

    @Test
    fun sagePaletteUsesDistinctNonGreenBabyChartLineAndCoralDarkAvoidsMilkCollision() {
        for (dark in listOf(false, true)) {
            val sage = ThemePalettes.resolve(ThemePalette.SAGE, darkTheme = dark)
            assertNotEquals("SAGE chartBabyLine must not reuse green primary", sage.colorScheme.primary, sage.semantic.chartBabyLine)
            val coral = ThemePalettes.resolve(ThemePalette.CORAL, darkTheme = dark)
            assertNotEquals("CORAL primary must remain distinct from accentMilk", coral.colorScheme.primary, coral.semantic.accentMilk)
        }
    }

    @Test
    fun allFivePalettesAcrossLightAndDarkMeetWcagContrastForTextHeroAndCharts() {
        for (palette in ThemePalette.entries) {
            for (dark in listOf(false, true)) {
                val tag = "${palette.id}_${if (dark) "dark" else "light"}"
                val resolved = ThemePalettes.resolve(palette = palette, darkTheme = dark)
                val cs = resolved.colorScheme
                val sem = resolved.semantic

                val textPairs = listOf(
                    Triple("$tag onPrimary/primary", cs.onPrimary, cs.primary),
                    Triple("$tag primary/surface", cs.primary, cs.surface),
                    Triple("$tag primary/surfaceVariant", cs.primary, cs.surfaceVariant),
                    Triple("$tag onPrimaryContainer/primaryContainer", cs.onPrimaryContainer, cs.primaryContainer),
                    Triple("$tag brandText/surface", sem.brandText, cs.surface),
                    Triple("$tag brandText/brandContainer", sem.brandText, sem.brandContainer),
                    Triple("$tag onBrandContainer/brandContainer", sem.onBrandContainer, sem.brandContainer),
                    Triple("$tag onSecondary/secondary", cs.onSecondary, cs.secondary),
                    Triple("$tag onSecondaryContainer/secondaryContainer", cs.onSecondaryContainer, cs.secondaryContainer),
                    Triple("$tag onTertiary/tertiary", cs.onTertiary, cs.tertiary),
                    Triple("$tag onTertiaryContainer/tertiaryContainer", cs.onTertiaryContainer, cs.tertiaryContainer),
                    Triple("$tag onError/error", cs.onError, cs.error),
                    Triple("$tag onErrorContainer/errorContainer", cs.onErrorContainer, cs.errorContainer),
                    Triple("$tag inverseOnSurface/inverseSurface", cs.inverseOnSurface, cs.inverseSurface),
                    Triple("$tag inversePrimary/inverseSurface", cs.inversePrimary, cs.inverseSurface),
                    Triple("$tag onBackground/background", cs.onBackground, cs.background),
                    Triple("$tag onSurface/surface", cs.onSurface, cs.surface),
                    Triple("$tag onSurfaceVariant/surface", cs.onSurfaceVariant, cs.surface),
                    Triple("$tag onSurfaceVariant/surfaceVariant", cs.onSurfaceVariant, cs.surfaceVariant),
                    Triple("$tag statusDone/statusDoneBg", sem.statusDone, sem.statusDoneBg),
                    Triple("$tag onStatusDone/statusDone", sem.onStatusDone, sem.statusDone),
                    Triple("$tag statusSoon/statusSoonBg", sem.statusSoon, sem.statusSoonBg),
                    Triple("$tag onStatusSoon/statusSoon", sem.onStatusSoon, sem.statusSoon),
                    Triple("$tag statusOverdue/statusOverdueBg", sem.statusOverdue, sem.statusOverdueBg),
                    Triple("$tag onStatusOverdue/statusOverdue", sem.onStatusOverdue, sem.statusOverdue),
                    Triple("$tag statusUpcoming/statusUpcomingBg", sem.statusUpcoming, sem.statusUpcomingBg),
                    Triple("$tag accentMilk/accentMilkBg", sem.accentMilk, sem.accentMilkBg),
                    Triple("$tag onAccentMilk/accentMilk", sem.onAccentMilk, sem.accentMilk),
                    Triple("$tag accentSleep/accentSleepBg", sem.accentSleep, sem.accentSleepBg),
                    Triple("$tag onAccentSleep/accentSleep", sem.onAccentSleep, sem.accentSleep),
                    Triple("$tag accentDiaper/accentDiaperBg", sem.accentDiaper, sem.accentDiaperBg),
                    Triple("$tag onAccentDiaper/accentDiaper", sem.onAccentDiaper, sem.accentDiaper),
                    Triple("$tag accentSolid/accentSolidBg", sem.accentSolid, sem.accentSolidBg),
                    Triple("$tag onAccentSolid/accentSolid", sem.onAccentSolid, sem.accentSolid),
                    Triple("$tag accentPaid/accentPaidBg", sem.accentPaid, sem.accentPaidBg),
                    Triple("$tag accentFree/accentFreeBg", sem.accentFree, sem.accentFreeBg),
                )
                for ((name, fg, bg) in textPairs) {
                    val ratio = contrastRatio(compositeOver(fg, bg), bg)
                    assertTrue("$name contrast $ratio < 4.5", ratio >= 4.5)
                }

                // 首页 Hero 渐变（primaryContainer -> surfaceVariant）全 257 采样点文字对比度 >= 4.5
                for (step in 0..256) {
                    val t = step / 256f
                    val bg = Color(
                        red = cs.primaryContainer.red * (1f - t) + cs.surfaceVariant.red * t,
                        green = cs.primaryContainer.green * (1f - t) + cs.surfaceVariant.green * t,
                        blue = cs.primaryContainer.blue * (1f - t) + cs.surfaceVariant.blue * t,
                        alpha = 1f,
                    )
                    val ratio = contrastRatio(cs.onPrimaryContainer, bg)
                    assertTrue("$tag hero gradient step=$step contrast $ratio < 4.5", ratio >= 4.5)
                }

                val nightTintBg = compositeOver(sem.accentSleep.copy(alpha = 0.14f), cs.surfaceVariant)
                val graphicPairs = listOf(
                    Triple("$tag outline/surface", cs.outline, cs.surface),
                    Triple("$tag outline/background", cs.outline, cs.background),
                    Triple("$tag chartGrid/surface", sem.chartGrid, cs.surface),
                    Triple("$tag chartGrid/whoBandInner", sem.chartGrid, sem.whoBandInner),
                    Triple("$tag chartBabyLine/surface", sem.chartBabyLine, cs.surface),
                    Triple("$tag chartBabyLine/whoBandInner", sem.chartBabyLine, sem.whoBandInner),
                    Triple("$tag chartSelectionLine/whoBandInner", sem.chartSelectionLine, sem.whoBandInner),
                    Triple("$tag whoRefMedian/surface", sem.whoRefMedian, cs.surface),
                    Triple("$tag whoRefMedian/whoBandInner", sem.whoRefMedian, sem.whoBandInner),
                    Triple("$tag whoRefOuter/whoBandOuter", sem.whoRefOuter, sem.whoBandOuter),
                    Triple("$tag accentSleep/nightTintTrack", sem.accentSleep, nightTintBg),
                )
                for ((name, fg, bg) in graphicPairs) {
                    val ratio = contrastRatio(compositeOver(fg, bg), bg)
                    assertTrue("$name contrast $ratio < 3.0", ratio >= 3.0)
                }
            }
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
