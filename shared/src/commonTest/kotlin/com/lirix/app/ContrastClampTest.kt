package com.lirix.app

import androidx.compose.ui.graphics.Color
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.ColorPalettes
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.theme.LirixThemeTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for TASK-UI-PROMPTER-01:
 * - Validates Graphite & Chalk (#111215/#F5F2EC) and Paper & Ink (#F4EFE6/#191817) palettes
 * - Validates WCAG relative luminance and contrast ratio calculations
 * - Validates Contrast Clamp algorithm guaranteeing contrast >= 4.5:1 (WCAG AA)
 */
class ContrastClampTest {

    @Test
    fun test_tokens_graphite_and_chalk() {
        assertEquals(Color(0xFF111215), LirixThemeTokens.Graphite)
        assertEquals(Color(0xFF181A1F), LirixThemeTokens.Slate)
        assertEquals(Color(0xFF2B2E37), LirixThemeTokens.Hairline)
        assertEquals(Color(0xFFF5F2EC), LirixThemeTokens.Chalk)
        assertEquals(Color(0xFFB4B8C2), LirixThemeTokens.Mist)
        assertEquals(Color(0xFFE5484D), LirixThemeTokens.Clip)
        assertEquals(Color(0xFFE08C58), LirixThemeTokens.AccentFallbackDark)

        val chalkContrast = ContrastClampHelper.calculateContrastRatio(
            LirixThemeTokens.Chalk,
            LirixThemeTokens.Graphite
        )
        // Spec: Chalk on Graphite stays AAA
        assertTrue("Chalk contrast should be >= 13.0:1, was $chalkContrast", chalkContrast >= 13.0)

        val mistContrast = ContrastClampHelper.calculateContrastRatio(
            LirixThemeTokens.Mist,
            LirixThemeTokens.Graphite
        )
        // Spec: Mist on Graphite stays above WCAG AA
        assertTrue("Mist contrast should be >= 5.0:1, was $mistContrast", mistContrast >= 5.0)
    }

    @Test
    fun test_tokens_paper_and_ink() {
        assertEquals(Color(0xFFF4EFE6), LirixThemeTokens.Parchment)
        assertEquals(Color(0xFFEAE3D5), LirixThemeTokens.Vellum)
        assertEquals(Color(0xFFD5CCB9), LirixThemeTokens.HairlineLight)
        assertEquals(Color(0xFF191817), LirixThemeTokens.Ink)
        assertEquals(Color(0xFF4E4A44), LirixThemeTokens.Pencil)
        assertEquals(Color(0xFFC92A2A), LirixThemeTokens.ClipLight)
        assertEquals(Color(0xFFA8371C), LirixThemeTokens.AccentFallbackLight)

        val inkContrast = ContrastClampHelper.calculateContrastRatio(
            LirixThemeTokens.Ink,
            LirixThemeTokens.Parchment
        )
        // Spec: Ink on Parchment stays AAA
        assertTrue("Ink contrast should be >= 13.0:1, was $inkContrast", inkContrast >= 13.0)

        val pencilParchmentContrast = ContrastClampHelper.calculateContrastRatio(
            LirixThemeTokens.Pencil,
            LirixThemeTokens.Parchment
        )
        // Spec: Pencil on Parchment has contrast >= 4.5:1 (WCAG AA)
        assertTrue("Pencil contrast on Parchment should be >= 4.5:1, was $pencilParchmentContrast", pencilParchmentContrast >= 4.5)

        val pencilVellumContrast = ContrastClampHelper.calculateContrastRatio(
            LirixThemeTokens.Pencil,
            LirixThemeTokens.Vellum
        )
        // Spec: Pencil on Vellum has contrast >= 4.5:1 (WCAG AA)
        assertTrue("Pencil contrast on Vellum should be >= 4.5:1, was $pencilVellumContrast", pencilVellumContrast >= 4.5)

        val accentVellumContrast = ContrastClampHelper.calculateContrastRatio(
            LirixThemeTokens.AccentFallbackLight,
            LirixThemeTokens.Vellum
        )
        // Spec: AccentFallbackLight on Vellum has contrast >= 4.5:1 (WCAG AA)
        assertTrue("AccentFallbackLight contrast on Vellum should be >= 4.5:1, was $accentVellumContrast", accentVellumContrast >= 4.5)
    }

    @Test
    fun test_clampAccentContrast_darkTheme_alwaysGuarantees_minimum_4_5_contrast() {
        val darkBg = LirixThemeTokens.Graphite
        val testColors = listOf(
            Color(0xFF000000), // Pure black
            Color(0xFF0A1128), // Very dark navy
            Color(0xFF300000), // Very dark red
            Color(0xFF112211), // Very dark green
            LirixThemeTokens.Graphite, // Exact same color as background
            Color(0xFF555555), // Mid gray
            LirixThemeTokens.AccentFallbackDark, // Default accent
            Color(0xFFFFFFFF)  // Pure white
        )

        for (color in testColors) {
            val clamped = ContrastClampHelper.clampAccentContrast(color, isDark = true)
            val contrast = ContrastClampHelper.calculateContrastRatio(clamped, darkBg)
            assertTrue(
                "Color $color clamped to $clamped should have contrast >= 4.5 on Graphite, but was $contrast",
                contrast >= 4.5
            )
        }
    }

    @Test
    fun test_clampAccentContrast_lightTheme_alwaysGuarantees_minimum_4_5_contrast() {
        val lightBg = LirixThemeTokens.Parchment
        val testColors = listOf(
            Color(0xFFFFFFFF), // Pure white
            Color(0xFFFFFF00), // Bright yellow
            Color(0xFFE0FFFF), // Light cyan
            LirixThemeTokens.Parchment, // Exact same color as background
            Color(0xFFE8E4D8), // Near background
            Color(0xFFB0C4DE), // Light steel blue
            LirixThemeTokens.AccentFallbackLight, // Default light accent
            Color(0xFF000000)  // Pure black
        )

        for (color in testColors) {
            val clamped = ContrastClampHelper.clampAccentContrast(color, isDark = false)
            val contrast = ContrastClampHelper.calculateContrastRatio(clamped, lightBg)
            assertTrue(
                "Color $color clamped to $clamped should have contrast >= 4.5 on Parchment, but was $contrast",
                contrast >= 4.5
            )
        }
    }

    @Test
    fun test_palettes_graphiteChalk_and_paperInk_in_ColorPalettes() {
        val graphiteColors = ColorPalettes.getTokens(AppThemeType.GRAPHITE_CHALK)
        assertEquals(LirixThemeTokens.Graphite, graphiteColors.appBackground)
        assertEquals(LirixThemeTokens.Chalk, graphiteColors.textPrimary)
        assertTrue(graphiteColors.isDark)

        val paperColors = ColorPalettes.getTokens(AppThemeType.PAPER_INK)
        assertEquals(LirixThemeTokens.Parchment, paperColors.appBackground)
        assertEquals(LirixThemeTokens.Ink, paperColors.textPrimary)
        assertTrue(!paperColors.isDark)
    }

    /** Every small-text role must stay readable on every surface it is placed on (SPEC-REBRAND-01). */
    @Test
    fun test_textRoles_meetWcagAa_onAllSurfaces() {
        for (theme in listOf(AppThemeType.GRAPHITE_CHALK, AppThemeType.PAPER_INK)) {
            val c = ColorPalettes.getTokens(theme)
            val texts = mapOf("primary" to c.textPrimary, "secondary" to c.textSecondary, "muted" to c.textMuted, "accent" to c.accentPrimary)
            val surfaces = mapOf("background" to c.appBackground, "surface" to c.surfacePrimary, "card" to c.surfaceCard, "elevated" to c.surfaceElevated)
            for ((textName, text) in texts) for ((surfaceName, surface) in surfaces) {
                val ratio = ContrastClampHelper.calculateContrastRatio(text, surface)
                assertTrue("$theme: $textName on $surfaceName is $ratio", ratio >= 4.5)
            }
        }
    }
}
