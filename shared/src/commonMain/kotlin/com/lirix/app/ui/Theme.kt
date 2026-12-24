package com.lirix.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.ColorPalettes
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LocalLirixColors
import com.lirix.app.ui.theme.LocalLirixTypography
import com.lirix.app.ui.theme.LirixTypography

@Composable
fun LirixTheme(
    themeType: AppThemeType = AppThemeType.DEFAULT,
    dynamicAccent: Color? = null,
    content: @Composable () -> Unit
) {
    var lirixColors = ColorPalettes.getTokens(themeType)
    if (dynamicAccent != null) {
        val clamped = ContrastClampHelper.clampAccentContrast(dynamicAccent, themeType.isDark)
        lirixColors = lirixColors.copy(
            accentPrimary = clamped,
            accentSecondary = clamped,
            karaokeActive = clamped
        )
    }

    val colorScheme = if (themeType.isDark) {
        darkColorScheme(
            primary = lirixColors.accentPrimary,
            onPrimary = if (themeType == AppThemeType.YANDEX_MUSIC) Color.Black else lirixColors.appBackground,
            primaryContainer = lirixColors.surfaceElevated,
            onPrimaryContainer = lirixColors.textPrimary,
            secondary = lirixColors.accentSecondary,
            onSecondary = lirixColors.appBackground,
            background = lirixColors.appBackground,
            surface = lirixColors.surfacePrimary,
            surfaceVariant = lirixColors.surfaceCard,
            onBackground = lirixColors.textPrimary,
            onSurface = lirixColors.textPrimary,
            onSurfaceVariant = lirixColors.textSecondary,
            outline = lirixColors.borderSubtle
        )
    } else {
        lightColorScheme(
            primary = lirixColors.accentPrimary,
            onPrimary = Color.White,
            primaryContainer = lirixColors.surfaceElevated,
            onPrimaryContainer = lirixColors.textPrimary,
            secondary = lirixColors.accentSecondary,
            onSecondary = Color.White,
            background = lirixColors.appBackground,
            surface = lirixColors.surfacePrimary,
            surfaceVariant = lirixColors.surfaceCard,
            onBackground = lirixColors.textPrimary,
            onSurface = lirixColors.textPrimary,
            onSurfaceVariant = lirixColors.textSecondary,
            outline = lirixColors.borderSubtle
        )
    }

    CompositionLocalProvider(
        LocalLirixColors provides lirixColors,
        LocalLirixTypography provides LirixTypography()
    ) {
        MaterialTheme(
            colorScheme = colorScheme.withLirixSurfaces(lirixColors),
            typography = LirixMobileTypography,
            content = content
        )
    }
}

/**
 * Roles that Material would otherwise fill with its own violet greys: menus, sheets, dialogs, chips,
 * progress tracks and snackbars. A snackbar is the solid plate of the mockup: ink on paper, inverted.
 */
private fun ColorScheme.withLirixSurfaces(colors: LirixColors): ColorScheme = copy(
    secondaryContainer = colors.surfaceElevated,
    onSecondaryContainer = colors.textPrimary,
    tertiary = colors.accentSecondary,
    onTertiary = onSecondary,
    tertiaryContainer = colors.surfaceElevated,
    onTertiaryContainer = colors.textPrimary,
    surfaceDim = colors.appBackground,
    surfaceBright = colors.surfaceElevated,
    surfaceContainerLowest = colors.appBackground,
    surfaceContainerLow = colors.surfacePrimary,
    surfaceContainer = colors.surfaceCard,
    surfaceContainerHigh = colors.surfaceCard,
    surfaceContainerHighest = colors.surfaceElevated,
    outlineVariant = colors.borderSubtle,
    inverseSurface = colors.textPrimary,
    inverseOnSurface = colors.appBackground,
    inversePrimary = ContrastClampHelper.clampAccentContrast(colors.accentPrimary, isDark = !colors.isDark)
)

@Composable
fun EventEngineTheme(
    themeType: AppThemeType = AppThemeType.DEFAULT,
    content: @Composable () -> Unit
) {
    LirixTheme(themeType = themeType, content = content)
}
