package com.lirix.app.ui.share

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.lirix.app.feature.share.PosterArtworkLoader
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.wrapped.CoverPalette
import com.lirix.app.ui.wrapped.CoverPaletteExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

/**
 * Everything the cards need from a cover, decoded once and shared by the previews and the export:
 * the picture, a tiny blurred copy for the background, its palette and its main colours.
 */
internal class SongCardArt(
    val cover: ImageBitmap? = null,
    val haze: ImageBitmap? = null,
    val palette: CoverPalette? = null,
    val swatches: List<Color> = emptyList()
) {
    companion object {
        val EMPTY = SongCardArt()
        private const val HAZE_PX = 48

        suspend fun load(context: Context, uri: String?): SongCardArt {
            val cover = PosterArtworkLoader.load(context, uri, 800) ?: return EMPTY
            return withContext(Dispatchers.Default) { of(cover) }
        }

        fun of(cover: Bitmap): SongCardArt {
            val side = minOf(cover.width, cover.height)
            val square = Bitmap.createBitmap(cover, (cover.width - side) / 2, (cover.height - side) / 2, side, side)
            val small = Bitmap.createScaledBitmap(square, HAZE_PX, HAZE_PX, true)
            val pixels = IntArray(HAZE_PX * HAZE_PX)
            small.getPixels(pixels, 0, HAZE_PX, 0, 0, HAZE_PX, HAZE_PX)
            val haze = Bitmap.createBitmap(softened(pixels, HAZE_PX, radius = 5, passes = 3), HAZE_PX, HAZE_PX, Bitmap.Config.ARGB_8888)
            return SongCardArt(cover.asImageBitmap(), haze.asImageBitmap(), CoverPaletteExtractor.extract(pixels), mainColours(pixels))
        }
    }
}

/** Art of the cover at [uri]; the empty art while it loads and when there is no local cover. */
@Composable
internal fun rememberSongCardArt(uri: String?): SongCardArt {
    val context = LocalContext.current.applicationContext
    var art by remember(uri) { mutableStateOf(SongCardArt.EMPTY) }
    LaunchedEffect(uri) {
        art = try {
            SongCardArt.load(context, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SongCardArt.EMPTY // A broken cover falls back to the generated sleeve.
        }
    }
    return art
}

/** Repeated box blur of a [side] × [side] opaque picture; the edges repeat their last pixel. */
internal fun softened(pixels: IntArray, side: Int, radius: Int, passes: Int): IntArray {
    var source = pixels.copyOf()
    var target = IntArray(pixels.size)
    val window = radius * 2 + 1
    fun pass(step: Int, line: Int) {
        for (row in 0 until side) {
            for (at in 0 until side) {
                var r = 0; var g = 0; var b = 0
                for (shift in -radius..radius) {
                    val pixel = source[row * line + (at + shift).coerceIn(0, side - 1) * step]
                    r += pixel shr 16 and 0xFF; g += pixel shr 8 and 0xFF; b += pixel and 0xFF
                }
                target[row * line + at * step] = (0xFF shl 24) or (r / window shl 16) or (g / window shl 8) or (b / window)
            }
        }
        source = target.also { target = source }
    }
    repeat(passes) { pass(step = 1, line = side); pass(step = side, line = 1) }
    return source
}

/** Up to [count] clearly different colours of a picture, the most common first, returned from dark to light. */
internal fun mainColours(pixels: IntArray, count: Int = 5): List<Color> {
    val buckets = pixels.filter { it ushr 24 >= 128 }.groupBy { (it shr 20 and 0xF shl 8) or (it shr 12 and 0xF shl 4) or (it shr 4 and 0xF) }
    val chosen = mutableListOf<Color>()
    for (bucket in buckets.values.sortedByDescending { it.size }) {
        val color = Color(
            bucket.sumOf { it shr 16 and 0xFF } / bucket.size, bucket.sumOf { it shr 8 and 0xFF } / bucket.size,
            bucket.sumOf { it and 0xFF } / bucket.size
        )
        if (chosen.none { abs(it.red - color.red) + abs(it.green - color.green) + abs(it.blue - color.blue) < 0.34f }) chosen += color
        if (chosen.size == count) break
    }
    return chosen.sortedBy { it.luminance() }
}

/**
 * Colours of a card in the hue of the cover: [deep] and [mid] surfaces, text in [ink] and [quiet],
 * one [accent]. The surfaces are as light as the text allows in that very hue, so orange stays
 * orange instead of turning brown; a grey cover gives a grey card, a song without a cover takes the
 * hue of the theme.
 */
internal data class CardTone(val deep: Color, val mid: Color, val ink: Color, val quiet: Color, val accent: Color) {
    companion object {
        fun of(palette: CoverPalette?, theme: LirixColors): CardTone {
            if (palette == null) return of(theme.accentPrimary)
            // Dark yellow and orange look muddy: when the cover has a second colour, that one fills the card.
            val second = palette.companion?.takeIf { isMuddy(palette.vibrant) && !isMuddy(it) }
            return if (second != null) of(second, palette.vibrant) else of(palette.vibrant)
        }

        private fun isMuddy(color: Color): Boolean = ContrastClampHelper.rgbToHsl(color)[0] in 18f..75f

        fun of(source: Color, accent: Color = source): CardTone {
            fun tone(strength: Float, most: Float, lightness: Float, from: Color = source): Color {
                val (hue, saturation) = ContrastClampHelper.rgbToHsl(from.copy(alpha = 1f))
                // A pure grey has no hue of its own: any saturation would turn it pink.
                val share = if (saturation < 0.04f) 0f else if (saturation < 0.12f) 0.03f else (saturation * strength).coerceIn(0.10f, most)
                return ContrastClampHelper.hslToRgb(hue, share, lightness, 1f)
            }
            val ink = tone(0.5f, 0.40f, 0.97f)
            /** The lightest surface on which [ink] still has this [contrast]. */
            fun surface(contrast: Double, strength: Float, most: Float): Color {
                var dark = 0f
                var light = 0.6f
                repeat(12) {
                    val middle = (dark + light) / 2
                    if (ContrastClampHelper.calculateContrastRatio(ink, tone(strength, most, middle)) >= contrast) dark = middle else light = middle
                }
                return tone(strength, most, dark)
            }
            val mid = surface(MID_CONTRAST, 0.85f, 0.66f)
            // Blue looks dark even in a light shade, so its mark has to be lighter than an orange one.
            val mark = listOf(0.78f, 0.83f, 0.88f, 0.93f).map { tone(1f, 0.90f, it, accent) }
            return CardTone(
                deep = surface(MID_CONTRAST * 1.9, 0.75f, 0.60f), mid = mid, ink = ink, quiet = tone(0.5f, 0.45f, 0.90f),
                accent = mark.firstOrNull { ContrastClampHelper.calculateContrastRatio(it, mid) >= 3.2 } ?: mark.last()
            )
        }

        /** Enough for 4.5 : 1 of the [quiet] text as well. */
        private const val MID_CONTRAST = 6.2
    }
}
