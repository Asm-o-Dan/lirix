package com.lirix.app.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.lirix.shared.R

/**
 * One variable file serves every weight; without the explicit `wght` axis all weights render as Regular.
 *
 * [own] keeps the settings of the two families different. Compose applies them through one shared
 * `Paint`, and Android ignores settings equal to the previous ones: after Golos 700 a Literata with the
 * same `'wght' 700` would silently stay Regular.
 */
@OptIn(ExperimentalTextApi::class)
private fun variableFamily(resId: Int, vararg own: FontVariation.Setting): FontFamily = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.Black).map { weight ->
        Font(resId, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight), *own))
    }
)

/** The optical size is the default one of the file, named only to tell its settings from those of Golos. */
@OptIn(ExperimentalTextApi::class)
actual val LiterataFontFamily: FontFamily = variableFamily(R.font.literata, FontVariation.Setting("opsz", 12f))

actual val GolosTextFontFamily: FontFamily = variableFamily(R.font.golos_text)
