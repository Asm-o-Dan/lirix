package com.lirix.app.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.ResourceFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android skips variation settings equal to the last applied ones, so no two fonts may share them. */
@OptIn(ExperimentalTextApi::class)
class VariableFontSettingsTest {
    private fun settings(family: FontFamily) = (family as FontListFontFamily).fonts.map { font ->
        (font as ResourceFont).variationSettings.settings.map { it.axisName to it.toVariationValue(null) }
    }

    @Test fun everyWeightOfEveryFamilyHasItsOwnSettings() {
        val all = settings(LiterataFontFamily) + settings(GolosTextFontFamily)
        assertTrue(all.size > 2)
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun everyWeightIsAskedForByItsAxis() {
        for (family in listOf(LiterataFontFamily, GolosTextFontFamily)) (family as FontListFontFamily).fonts.forEach { font ->
            val weight = (font as ResourceFont).variationSettings.settings.single { it.axisName == "wght" }
            assertEquals(font.weight.weight.toFloat(), weight.toVariationValue(null), 0f)
        }
    }
}
