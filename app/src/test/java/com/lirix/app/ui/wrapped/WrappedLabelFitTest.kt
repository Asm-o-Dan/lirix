package com.lirix.app.ui.wrapped

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Measures the real fonts (native graphics) to prove the radar axes that used to be cut with "…"
 * fit in Russian and English. The page header is covered by [WrappedOverviewTest].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w360dp-h780dp-xhdpi")
class WrappedLabelFitTest {
    private val languages = listOf("ru", "en")

    private val traitLabels = listOf(
        R.string.wrapped_trait_energy, R.string.wrapped_trait_valence,
        R.string.wrapped_trait_danceability, R.string.wrapped_trait_acousticness
    )

    private fun localized(language: String): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        return base.createConfigurationContext(config)
    }

    private class Ruler(context: Context, fontScale: Float) {
        val density = Density(context.resources.displayMetrics.density, fontScale)
        val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
        fun px(dp: Dp): Int = with(density) { dp.roundToPx() }
        fun width(text: String, style: TextStyle): Int = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width
    }

    /** Shrinks like [FitText] and returns the scale; fails if the text would still be clipped. */
    private fun assertFits(ruler: Ruler, text: String, style: TextStyle, maxWidth: Int, minScale: Float): Float {
        val scale = fitScale(ruler.measurer, text, style, maxWidth, minScale)
        val width = ruler.width(text, WrappedType.scaled(style, scale))
        assertTrue("\"$text\" is $width px at ${scale}× in $maxWidth px", width <= maxWidth)
        return scale
    }

    @Test fun radarAxisLabelsAreNeverCut() {
        for (language in languages) {
            val context = localized(language)
            val locale = Locale.forLanguageTag(language)
            for (fontScale in listOf(1f, 1.15f)) {
                val ruler = Ruler(context, fontScale)
                for (id in traitLabels) {
                    assertFits(ruler, context.getString(id).uppercase(locale), WrappedType.micro, ruler.px(RADAR_LABEL_WIDTH), minScale = 0.7f)
                }
            }
        }
    }
}
