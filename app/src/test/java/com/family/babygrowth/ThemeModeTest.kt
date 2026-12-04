package com.family.babygrowth

import androidx.compose.ui.graphics.Color
import com.family.babygrowth.data.FamilyRole
import com.family.babygrowth.data.ThemeMode
import com.family.babygrowth.data.ThemePalette
import com.family.babygrowth.ui.components.roleAvatarColorsForTest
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

        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId(null))
        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId(""))
        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId("   "))
        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId("NON_EXISTENT_PALETTE"))
    }

    @Test
    fun legacyPaletteIdsMigrateCleanlyToSixZeroOverlapPalettes() {
        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId("peach"))
        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId("PEACH"))
        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId("coral"))
        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId("CORAL"))
        assertEquals(ThemePalette.ROSE_PINE, ThemePalette.fromStoredId("oat_latte"))
        assertEquals(ThemePalette.NORD, ThemePalette.fromStoredId("sea_mist"))
        assertEquals(ThemePalette.CATPPUCCIN, ThemePalette.fromStoredId("dusk_plum"))
        assertEquals(ThemePalette.MATCHA, ThemePalette.fromStoredId("sage"))
        assertEquals(6, ThemePalette.entries.size)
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
    fun semanticAccentsAvoidCollisionWithPrimaryAndWhoBands() {
        for (dark in listOf(false, true)) {
            val matcha = ThemePalettes.resolve(ThemePalette.MATCHA, darkTheme = dark)
            assertNotEquals("MATCHA chartBabyLine must not reuse green primary", matcha.colorScheme.primary, matcha.semantic.chartBabyLine)

            val amber = ThemePalettes.resolve(ThemePalette.AMBER_HONEY, darkTheme = dark)
            assertNotEquals("AMBER_HONEY primary must remain distinct from accentMilk", amber.colorScheme.primary, amber.semantic.accentMilk)

            val nord = ThemePalettes.resolve(ThemePalette.NORD, darkTheme = dark)
            assertNotEquals("NORD primary must remain distinct from accentSleep", nord.colorScheme.primary, nord.semantic.accentSleep)
        }
    }

    @Test
    fun allFivePalettesHaveVisuallyDistinctCanvasesAndHeroGradients() {
        for (dark in listOf(false, true)) {
            val resolved = ThemePalette.entries.map { it to ThemePalettes.resolve(it, darkTheme = dark) }
            val backgrounds = resolved.map { it.second.colorScheme.background }.toSet()
            val primaries = resolved.map { it.second.colorScheme.primary }.toSet()
            val heroStarts = resolved.map { it.second.semantic.heroGradientStart }.toSet()

            assertEquals("Each palette must have a distinct background (dark=$dark)", ThemePalette.entries.size, backgrounds.size)
            assertEquals("Each palette must have a distinct primary (dark=$dark)", ThemePalette.entries.size, primaries.size)
            assertEquals("Each palette must have a distinct hero start (dark=$dark)", ThemePalette.entries.size, heroStarts.size)

            if (!dark) {
                for ((palette, theme) in resolved) {
                    assertNotEquals("${palette.id} light background must not be pure white", Color.White, theme.colorScheme.background)
                    assertNotEquals("${palette.id} light background must separate from surface", theme.colorScheme.background, theme.colorScheme.surface)
                }
            }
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
                    Triple("$tag primary/background", cs.primary, cs.background),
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
                    Triple("$tag mutedInk/surface", sem.mutedInk, cs.surface),
                    Triple("$tag stamp/stampBg", sem.stamp, sem.stampBg),
                    Triple("$tag onPrimary/primaryTop", cs.onPrimary, sem.primaryTop),
                    Triple("$tag onPrimary/primaryBottom", cs.onPrimary, sem.primaryBottom),
                    Triple("$tag onAccentMilk/milkTop", sem.onAccentMilk, sem.milkTop),
                    Triple("$tag onAccentMilk/milkBottom", sem.onAccentMilk, sem.milkBottom),
                    Triple("$tag dockActiveFg/dockActiveBg", sem.dockActiveFg, sem.dockActiveBg),
                    Triple("$tag dockFg/dockBg", sem.dockFg, sem.dockBg),
                    Triple("$tag segmentedActiveText/pillTop", cs.primary, if (dark) cs.surfaceContainer else cs.surface),
                    Triple("$tag segmentedActiveText/pillBottom", cs.primary, if (dark) cs.surface else cs.surfaceContainerLowest),
                )
                for ((name, fg, bg) in textPairs) {
                    val ratio = contrastRatio(compositeOver(fg, bg), bg)
                    assertTrue("$name contrast $ratio < 4.5", ratio >= 4.5)
                }

                // 首页 Hero 专属双色渐变（heroGradientStart -> heroGradientEnd）全 257 采样点文字 + 合成玻璃指标条对比度 >= 4.5
                for (step in 0..256) {
                    val t = step / 256f
                    val bg = Color(
                        red = sem.heroGradientStart.red * (1f - t) + sem.heroGradientEnd.red * t,
                        green = sem.heroGradientStart.green * (1f - t) + sem.heroGradientEnd.green * t,
                        blue = sem.heroGradientStart.blue * (1f - t) + sem.heroGradientEnd.blue * t,
                        alpha = 1f,
                    )
                    val ratio = contrastRatio(sem.heroOnBg, bg)
                    assertTrue("$tag hero gradient step=$step contrast $ratio < 4.5", ratio >= 4.5)
                    val mutedRatio = contrastRatio(sem.heroMuted, bg)
                    assertTrue("$tag hero muted step=$step contrast $mutedRatio < 4.5", mutedRatio >= 4.5)

                    val glassBg = compositeOver(sem.heroGlassBg, bg)
                    val glassTextRatio = contrastRatio(sem.heroOnBg, glassBg)
                    val glassMutedRatio = contrastRatio(sem.heroMuted, glassBg)
                    assertTrue("$tag hero glass text step=$step contrast $glassTextRatio < 4.5", glassTextRatio >= 4.5)
                    assertTrue("$tag hero glass muted step=$step contrast $glassMutedRatio < 4.5", glassMutedRatio >= 4.5)
                }

                // 真实渲染合成后的夜间睡眠轨道：surfaceVariant(0.65) over surface，再叠 accentSleep(0.14)
                val renderedTrack = compositeOver(cs.surfaceVariant.copy(alpha = 0.65f), cs.surface)
                val nightTintBg = compositeOver(sem.accentSleep.copy(alpha = 0.14f), renderedTrack)
                val graphicPairs = listOf(
                    Triple("$tag outline/surface", cs.outline, cs.surface),
                    Triple("$tag outline/background", cs.outline, cs.background),
                    Triple("$tag dockGradientTop/dockBg", sem.primaryTop, sem.dockBg),
                    Triple("$tag dockGradientBottom/dockBg", sem.primaryBottom, sem.dockBg),
                    Triple("$tag navSelectedUnderline/surfaceContainerLow", cs.primary, cs.surfaceContainerLow),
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

    @Test
    fun familyRoleAvatarsMeetWcagContrastInBothLightAndDarkModes() {
        for (role in FamilyRole.entries) {
            for (dark in listOf(false, true)) {
                val (fg, bg) = roleAvatarColorsForTest(role, isDark = dark)
                val ratio = contrastRatio(fg, bg)
                assertTrue("Role ${role.code} dark=$dark avatar contrast $ratio < 4.5", ratio >= 4.5)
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
