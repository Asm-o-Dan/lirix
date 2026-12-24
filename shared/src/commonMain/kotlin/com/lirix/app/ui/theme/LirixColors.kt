package com.lirix.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Domain semantic tokens for the Lirix music and lyrics experience.
 */
data class LirixColors(
    val appBackground: Color,
    val surfacePrimary: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val accentGlow: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val borderSubtle: Color,
    val karaokeActive: Color,
    val karaokeInactive: Color,
    val chordBadgeBg: Color,
    val chordBadgeText: Color,
    val fretboardWood: Color,
    val cardCornerRadius: Dp,
    val pillCornerRadius: Dp,
    val isDark: Boolean,
    val hairline: Color = borderSubtle,
    val clipIndicator: Color = if (isDark) Color(0xFFE5484D) else Color(0xFFC92A2A)
)

val LocalLirixColors = staticCompositionLocalOf<LirixColors> {
    error("LocalLirixColors not initialized! Wrap content in LirixTheme.")
}

/**
 * Convenient shorthand accessor and token registry:
 * val colors = LirixThemeTokens.colors
 *
 * Spec: TASK-UI-PROMPTER-01 / ADR-022
 */
object LirixThemeTokens {

    // =========================================================================
    // Dark Theme: Graphite & Chalk (#111215 / #F5F2EC) — Matte 3D + WCAG AA
    // =========================================================================
    val Graphite: Color = Color(0xFF111215)
    val Slate: Color = Color(0xFF181A1F)
    val Hairline: Color = Color(0xFF2B2E37)
    val Chalk: Color = Color(0xFFF5F2EC)
    val Mist: Color = Color(0xFFB4B8C2)
    val Clip: Color = Color(0xFFE5484D)
    val AccentFallbackDark: Color = Color(0xFFE08C58)

    // =========================================================================
    // Light Theme: Paper & Ink (#F4EFE6 / #191817) — Matte 3D + WCAG AA
    // =========================================================================
    val Parchment: Color = Color(0xFFF4EFE6)
    val Vellum: Color = Color(0xFFEAE3D5)
    val HairlineLight: Color = Color(0xFFD5CCB9)
    val Ink: Color = Color(0xFF191817)
    val Pencil: Color = Color(0xFF4E4A44)
    val ClipLight: Color = Color(0xFFC92A2A)
    val AccentFallbackLight: Color = Color(0xFFA8371C)

    val colors: LirixColors
        @Composable
        @ReadOnlyComposable
        get() = LocalLirixColors.current

    /**
     * Adapts an accent color dynamically to guarantee >= 4.5:1 contrast.
     */
    fun clampAccent(color: Color, isDark: Boolean): Color {
        return ContrastClampHelper.clampAccentContrast(color, isDark)
    }
}
