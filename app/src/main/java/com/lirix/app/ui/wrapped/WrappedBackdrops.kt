package com.lirix.app.ui.wrapped

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Graphic signature of a backdrop; each slide and the two screen cards get their own. */
enum class WrappedMotif { HERO, TOP_TRACK, LEADERBOARD, RHYTHM, SOUND, FINALE, BANNER, CARD }

internal fun WrappedStorySlide.motif(): WrappedMotif = when (this) {
    WrappedStorySlide.HERO -> WrappedMotif.HERO
    WrappedStorySlide.TOP_TRACK -> WrappedMotif.TOP_TRACK
    WrappedStorySlide.LEADERBOARD -> WrappedMotif.LEADERBOARD
    WrappedStorySlide.RHYTHM -> WrappedMotif.RHYTHM
    WrappedStorySlide.SOUND -> WrappedMotif.SOUND
    WrappedStorySlide.FINALE -> WrappedMotif.FINALE
}

/**
 * Layered atmosphere from the active theme: [baseColor], one primary and one secondary glow at
 * [WrappedPalette.blobAlpha], and the motif's line work in the accents at [WrappedPalette.decorAlpha].
 * Both strengths are chosen so body text and display figures keep their contrast everywhere.
 * Without [animate] nothing moves and no infinite transition starts.
 */
@Composable
internal fun WrappedBackdrop(
    motif: WrappedMotif,
    animate: Boolean,
    modifier: Modifier = Modifier,
    baseColor: Color = LirixThemeTokens.colors.appBackground,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val colors = LirixThemeTokens.colors
    val phase = if (animate) {
        rememberInfiniteTransition(label = "wrapped-backdrop").animateFloat(
            0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Restart), label = "wrapped-backdrop-phase"
        )
    } else null
    val glow = WrappedPalette.blobAlpha(colors)
    val decor = WrappedPalette.decorAlpha(colors)
    Box(
        modifier.drawBehind {
            drawRect(baseColor)
            val t = phase?.value ?: 0f
            val ink = Ink(colors, glow, decor)
            when (motif) {
                WrappedMotif.HERO -> hero(ink, t)
                WrappedMotif.TOP_TRACK -> topTrack(ink, t)
                WrappedMotif.LEADERBOARD -> leaderboard(ink)
                WrappedMotif.RHYTHM -> rhythm(ink, t)
                WrappedMotif.SOUND -> sound(ink, t)
                WrappedMotif.FINALE -> finale(ink)
                WrappedMotif.BANNER -> banner(ink, t)
                WrappedMotif.CARD -> card(ink)
            }
        },
        content = content
    )
}

private class Ink(colors: LirixColors, val glow: Float, val decor: Float) {
    val primary = colors.accentPrimary
    val secondary = colors.accentSecondary
    fun line(primaryInk: Boolean, strength: Float = 1f) = (if (primaryInk) primary else secondary).copy(alpha = decor * strength.coerceIn(0f, 1f))
}

/** Soft multi-stop radial glow; its peak is exactly [alpha]. */
private fun DrawScope.glow(color: Color, alpha: Float, x: Float, y: Float, radius: Float) {
    if (alpha <= 0f || radius <= 0f) return
    val c = Offset(x, y)
    drawCircle(
        Brush.radialGradient(0f to color.copy(alpha = alpha), 0.42f to color.copy(alpha = alpha * 0.55f), 0.75f to color.copy(alpha = alpha * 0.15f), 1f to Color.Transparent, center = c, radius = radius),
        radius, c
    )
}

private fun DrawScope.hero(ink: Ink, t: Float) {
    val w = size.width
    val h = size.height
    glow(ink.primary, ink.glow, w * 0.10f, h * 0.12f, w * 1.05f)
    glow(ink.secondary, ink.glow, w * 0.98f, h * 0.90f, w * 0.95f)
    // Soundwave rings radiating from the bottom-end corner, drifting outwards.
    val origin = Offset(w * 1.04f, h * 0.88f)
    val step = w * 0.085f
    for (i in 0 until 16) {
        val r = step * (i + 1 + t * 2f % 1f)
        drawCircle(ink.line(i % 2 == 0, 1f - i / 18f), r, origin, style = Stroke(if (i % 4 == 0) 1.6.dp.toPx() else 0.8.dp.toPx()))
    }
    // Editorial light beams cutting diagonally across the top-start corner.
    listOf(0.30f to 26.dp.toPx(), 0.43f to 9.dp.toPx(), 0.50f to 3.dp.toPx()).forEach { (at, width) ->
        val x0 = w * at
        val beam = Path().apply {
            moveTo(x0, 0f); lineTo(x0 + width, 0f); lineTo(x0 + width - h * 0.42f, h * 0.62f); lineTo(x0 - h * 0.42f, h * 0.62f); close()
        }
        drawPath(beam, Brush.verticalGradient(listOf(ink.line(true), Color.Transparent), 0f, h * 0.62f))
    }
}

private fun DrawScope.topTrack(ink: Ink, t: Float) {
    val w = size.width
    val h = size.height
    val c = Offset(w * 0.5f, h * 0.30f)
    glow(ink.primary, ink.glow, c.x, c.y, w * 0.98f)
    glow(ink.secondary, ink.glow, w * 0.12f, h * 0.96f, w * 0.95f)
    // Record grooves around the sleeve with two sheen arcs travelling around them.
    for (i in 0 until 26) {
        drawCircle(ink.line(i % 3 != 0, 0.75f), w * (0.30f + i * 0.026f), c, style = Stroke(0.7.dp.toPx()))
    }
    val sheen = Stroke(w * 0.30f)
    val r = w * 0.62f
    for (k in 0..1) {
        drawArc(ink.line(true, 0.55f), t * 360f + k * 180f, 26f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = sheen)
    }
    // Horizon rule under the title block.
    drawLine(ink.line(false, 0.5f), Offset(0f, h * 0.80f), Offset(w, h * 0.80f), 1.dp.toPx())
}

private fun DrawScope.leaderboard(ink: Ink) {
    val w = size.width
    val h = size.height
    glow(ink.primary, ink.glow, w * 0.5f, -h * 0.04f, w * 1.1f)
    glow(ink.secondary, ink.glow, w * 0.92f, h * 0.96f, w * 0.85f)
    // Podium spotlight beam from the top.
    val beam = Path().apply { moveTo(w * 0.40f, 0f); lineTo(w * 0.60f, 0f); lineTo(w * 1.02f, h * 0.58f); lineTo(-w * 0.02f, h * 0.58f); close() }
    drawPath(beam, Brush.verticalGradient(listOf(ink.line(true, 0.8f), Color.Transparent), 0f, h * 0.58f))
    // Magazine baseline grid and a margin rule.
    val step = 52.dp.toPx()
    var y = h * 0.14f
    while (y < h) {
        drawLine(ink.line(false, 0.55f), Offset(0f, y), Offset(w, y), 0.75.dp.toPx())
        y += step
    }
    drawLine(ink.line(true, 0.5f), Offset(w * 0.045f, 0f), Offset(w * 0.045f, h), 1.dp.toPx())
}

private fun DrawScope.rhythm(ink: Ink, t: Float) {
    val w = size.width
    val h = size.height
    val c = Offset(w * 0.88f, h * 0.14f)
    glow(ink.primary, ink.glow, c.x, c.y, w * 0.95f)
    glow(ink.secondary, ink.glow, w * 0.08f, h * 0.86f, w * 0.95f)
    // Dashed orbits with a planet each.
    for (i in 0 until 6) {
        val r = w * (0.22f + 0.17f * i)
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 7.dp.toPx()), t * 200f * (if (i % 2 == 0) 1 else -1))
        drawCircle(ink.line(i % 2 == 0, 0.9f), r, c, style = Stroke(1.dp.toPx(), pathEffect = dash))
        val angle = (i * 47f + t * 360f * (1f / (i + 1))) * PI.toFloat() / 180f
        drawCircle(ink.line(true), 3.dp.toPx(), Offset(c.x + r * cos(angle), c.y + r * sin(angle)))
    }
    // Ribbon on the horizon.
    ribbon(ink.line(false), h * 0.93f, 14.dp.toPx(), t, 1.1f, band = 10.dp.toPx())
}

private fun DrawScope.sound(ink: Ink, t: Float) {
    val w = size.width
    val h = size.height
    glow(ink.primary, ink.glow, w * 0.15f, h * 0.20f, w * 0.95f)
    glow(ink.secondary, ink.glow, w * 0.90f, h * 0.72f, w * 0.95f)
    // Halftone field growing towards the top-end corner.
    val step = 14.dp.toPx()
    val focus = Offset(w * 0.92f, h * 0.04f)
    val reach = w * 0.95f
    var y = step / 2f
    while (y < h * 0.48f) {
        var x = step / 2f
        while (x < w) {
            val d = (Offset(x, y) - focus).getDistance()
            val k = (1f - d / reach).coerceIn(0f, 1f)
            if (k > 0f) drawCircle(ink.line(true), 2.2.dp.toPx() * k, Offset(x, y))
            x += step
        }
        y += step
    }
    for (k in 0..2) ribbon(ink.line(k != 1, 0.9f - k * 0.2f), h * (0.60f + k * 0.018f), 20.dp.toPx(), t + k * 0.13f, 1.4f)
}

private fun DrawScope.finale(ink: Ink) {
    val w = size.width
    val h = size.height
    glow(ink.primary, ink.glow, w * 0.5f, h * 0.22f, w * 1.0f)
    glow(ink.secondary, ink.glow, w * 0.5f, h * 1.02f, w * 0.9f)
    // Printer's crop marks in the corners.
    val inset = 14.dp.toPx()
    val arm = 18.dp.toPx()
    val stroke = 1.dp.toPx()
    val mark = ink.line(true)
    listOf(Offset(inset, inset) to Offset(1f, 1f), Offset(w - inset, inset) to Offset(-1f, 1f),
        Offset(inset, h - inset) to Offset(1f, -1f), Offset(w - inset, h - inset) to Offset(-1f, -1f)).forEach { (corner, dir) ->
        drawLine(mark, corner, corner + Offset(arm * dir.x, 0f), stroke)
        drawLine(mark, corner, corner + Offset(0f, arm * dir.y), stroke)
    }
    // Fine hatching in the bottom corner.
    clipRect(w * 0.55f, h * 0.80f, w, h) {
        var x = w * 0.30f
        while (x < w * 1.3f) {
            drawLine(ink.line(false, 0.7f), Offset(x, h), Offset(x + h * 0.2f, h * 0.80f), 0.75.dp.toPx())
            x += 8.dp.toPx()
        }
    }
}

private fun DrawScope.banner(ink: Ink, t: Float) {
    val w = size.width
    val h = size.height
    glow(ink.primary, ink.glow, w * 0.92f, h * 0.10f, w * 0.85f)
    glow(ink.secondary, ink.glow, w * 0.02f, h * 1.0f, w * 0.85f)
    // Record grooves from the top-end corner.
    val origin = Offset(w * 1.02f, -h * 0.05f)
    for (i in 1..22) {
        drawCircle(ink.line(i % 3 != 0, 0.85f), 18.dp.toPx() * i + t * 18.dp.toPx(), origin, style = Stroke(if (i % 5 == 0) 1.4.dp.toPx() else 0.7.dp.toPx()))
    }
}

private fun DrawScope.card(ink: Ink) {
    val w = size.width
    val h = size.height
    glow(ink.primary, ink.glow, w * 0.18f, h * 0.30f, w * 0.85f)
    glow(ink.secondary, ink.glow, w * 1.0f, h * 1.0f, w * 0.75f)
    val origin = Offset(-w * 0.05f, h * 0.30f)
    for (i in 1..12) drawCircle(ink.line(i % 2 == 0, 0.7f), 16.dp.toPx() * i, origin, style = Stroke(0.7.dp.toPx()))
}

/** Sine ribbon across the width at [centerY]; a filled band when [band] > 0, else a line. */
private fun DrawScope.ribbon(color: Color, centerY: Float, amplitude: Float, t: Float, waves: Float, band: Float = 0f) {
    val w = size.width
    val steps = 48
    val path = Path()
    for (i in 0..steps) {
        val x = w * i / steps
        val y = centerY + amplitude * sin((i.toFloat() / steps * waves + t) * 2f * PI.toFloat())
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    if (band > 0f) {
        for (i in steps downTo 0) {
            val x = w * i / steps
            val y = centerY + band + amplitude * 0.8f * sin((i.toFloat() / steps * waves + t + 0.08f) * 2f * PI.toFloat())
            path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
    } else {
        drawPath(path, color, style = Stroke(1.2.dp.toPx()))
    }
}
