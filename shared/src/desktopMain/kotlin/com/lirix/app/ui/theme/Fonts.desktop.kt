package com.lirix.app.ui.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

private fun bundledFamily(resource: String, fallback: FontFamily): FontFamily = try {
    FontFamily(listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { Font(resource, weight = it) })
} catch (_: Throwable) {
    fallback
}

actual val LiterataFontFamily: FontFamily by lazy { bundledFamily("fonts/Literata-Variable.ttf", FontFamily.Serif) }

actual val GolosTextFontFamily: FontFamily by lazy { bundledFamily("fonts/GolosText-Variable.ttf", FontFamily.SansSerif) }
