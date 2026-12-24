package com.lirix.app.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity

/** Transparent system bars whose icons follow the app theme, not the system's day / night setting. */
@Composable
fun ComponentActivity.SystemBarsFor(theme: AppThemeType) {
    SideEffect {
        val transparent = android.graphics.Color.TRANSPARENT
        val bars = if (theme.isDark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }
}

/**
 * Whether the keyboard takes room on the screen. Unlike `WindowInsets.isImeVisible` it does not answer
 * "yes" until the first insets arrive, which would keep the bars hidden in the first frames.
 */
@Composable
fun imeIsShown(): Boolean {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val shown by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    return shown
}
