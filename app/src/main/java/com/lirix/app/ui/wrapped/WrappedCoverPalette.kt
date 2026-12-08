package com.lirix.app.ui.wrapped

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.dp
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LocalLirixColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The most common and the most vivid colour of a cover, plus the most vivid one of a clearly
 * different hue ([companion], null when the cover has a single hue); all opaque.
 */
data class CoverPalette(val dominant: Color, val vibrant: Color, val companion: Color? = null)

/** Reads a cover's colours from its pixels: 4-bit-per-channel buckets, no external libraries. */
object CoverPaletteExtractor {
    private const val MIN_SHARE = 0.01
    private const val GREY_SATURATION = 0.18f
    private const val COMPANION_HUE_GAP = 30f

    /** [pixels] are ARGB ints; null when no pixel is at least half opaque. */
    fun extract(pixels: IntArray): CoverPalette? {
        val counts = IntArray(4096)
        val red = LongArray(4096)
        val green = LongArray(4096)
        val blue = LongArray(4096)
        var total = 0
        for (pixel in pixels) {
            if ((pixel ushr 24) < 128) continue
            val r = pixel shr 16 and 0xFF
            val g = pixel shr 8 and 0xFF
            val b = pixel and 0xFF
            val bucket = (r shr 4 shl 8) or (g shr 4 shl 4) or (b shr 4)
            counts[bucket]++; red[bucket] += r.toLong(); green[bucket] += g.toLong(); blue[bucket] += b.toLong()
            total++
        }
        if (total == 0) return null
        fun average(bucket: Int): Color {
            val n = counts[bucket].toFloat()
            return Color(red[bucket] / n / 255f, green[bucket] / n / 255f, blue[bucket] / n / 255f)
        }
        val dominant = average(counts.indices.maxBy { counts[it] })
        val candidates = counts.indices.mapNotNull { bucket ->
            val share = counts[bucket].toDouble() / total
            if (share < MIN_SHARE) return@mapNotNull null
            val color = average(bucket)
            val hsl = ContrastClampHelper.rgbToHsl(color)
            if (hsl[1] < GREY_SATURATION) return@mapNotNull null
            // Saturated, mid-light and reasonably present colours win.
            Vivid(color, hsl[0], hsl[1] * (1.0 - abs(hsl[2] - 0.5) * 1.4) * sqrt(share))
        }
        val vibrant = candidates.maxByOrNull { it.score } ?: return CoverPalette(dominant, dominant)
        val companion = candidates.filter { hueDistance(it.hue, vibrant.hue) >= COMPANION_HUE_GAP }.maxByOrNull { it.score }
        return CoverPalette(dominant, vibrant.color, companion?.color)
    }

    private class Vivid(val color: Color, val hue: Float, val score: Double)

    /** Samples a 32 × 32 copy of [bitmap]. */
    fun extract(bitmap: Bitmap): CoverPalette? {
        if (bitmap.width <= 0 || bitmap.height <= 0) return null
        val small = if (bitmap.width == 32 && bitmap.height == 32) bitmap else Bitmap.createScaledBitmap(bitmap, 32, 32, true)
        val pixels = IntArray(32 * 32)
        small.getPixels(pixels, 0, 32, 0, 0, 32, 32)
        if (small !== bitmap) small.recycle()
        return extract(pixels)
    }
}

/**
 * Theme colours with a cover's hues as accents. Only the accents change; glow strength, display
 * accent and button ink are then derived by [WrappedPalette] exactly as for a theme, so the
 * contrast rules hold for any cover. Grey covers keep the theme's own accents.
 */
fun LirixColors.withCoverAccents(cover: CoverPalette?): LirixColors {
    if (cover == null) return this
    val vibrant = ContrastClampHelper.rgbToHsl(cover.vibrant)
    if (vibrant[1] < 0.18f) return this
    val dominant = ContrastClampHelper.rgbToHsl(cover.dominant)
    // The cover's own second hue first; a grey or near-identical dominant colour would flatten the
    // glow, so a single-hue cover gets a neighbouring hue instead.
    val secondSource = cover.companion
        ?: if (dominant[1] >= 0.18f && hueDistance(dominant[0], vibrant[0]) >= 12f) cover.dominant
        else ContrastClampHelper.hslToRgb((vibrant[0] + 32f) % 360f, vibrant[1], vibrant[2])
    val primary = ContrastClampHelper.clampAccentContrast(cover.vibrant.copy(alpha = 1f), isDark)
    val secondary = ContrastClampHelper.clampAccentContrast(secondSource.copy(alpha = 1f), isDark)
    return copy(accentPrimary = primary, accentSecondary = secondary, accentGlow = primary.copy(alpha = 0.2f))
}

/** Distance between two hues in degrees, 0..180. */
internal fun hueDistance(a: Float, b: Float): Float = abs(a - b).mod(360f).let { minOf(it, 360f - it) }

private val coverPaletteCache = LruCache<String, CoverPalette>(32)

/** Palette of the local cover at [uri], computed off the main thread; null while loading or without a cover. */
@Composable
internal fun rememberCoverPalette(uri: String?): CoverPalette? {
    val key = uri?.takeIf { it.isNotBlank() }
    val bitmap = rememberWrappedArtwork(key, 96.dp)
    var palette by remember(key) { mutableStateOf(key?.let { synchronized(coverPaletteCache) { coverPaletteCache.get(it) } }) }
    LaunchedEffect(key, bitmap) {
        if (key == null || bitmap == null || palette != null) return@LaunchedEffect
        val result = try {
            withContext(Dispatchers.Default) { CoverPaletteExtractor.extract(bitmap.asAndroidBitmap()) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (result != null) {
            synchronized(coverPaletteCache) { coverPaletteCache.put(key, result) }
            palette = result
        }
    }
    return palette
}

/** Provides the theme recoloured by [cover] to [content]; unchanged without a cover. */
@Composable
internal fun ProvideCoverColors(cover: CoverPalette?, content: @Composable () -> Unit) {
    val colors = LirixThemeTokens.colors
    val tinted = remember(colors, cover) { colors.withCoverAccents(cover) }
    CompositionLocalProvider(LocalLirixColors provides tinted, content = content)
}
