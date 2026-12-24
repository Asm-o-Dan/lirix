package com.lirix.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The one Lirix theme, under the name the mobile screens import; see [com.lirix.app.ui.LirixTheme]. */
@Composable
fun LirixTheme(
    themeType: AppThemeType = AppThemeType.DEFAULT,
    dynamicAccent: Color? = null,
    content: @Composable () -> Unit
) = com.lirix.app.ui.LirixTheme(themeType, dynamicAccent, content)
