package com.lirix.app.ui.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.ListeningArchetype
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * A black record: radial body, fine grooves, a rotating specular sheen, a label in [labelStart]
 * → [labelEnd] and the spindle hole. [spin] is turns (0..1) read at draw time only.
 */
@Composable
internal fun VinylDisc(modifier: Modifier = Modifier, labelStart: Color, labelEnd: Color, spin: () -> Float = { 0f }) {
    Canvas(modifier.clearAndSetSemantics { }) {
        val radius = size.minDimension / 2f
        val c = center
        drawCircle(Brush.radialGradient(0f to Color(0xFF2A2C36), 0.5f to Color(0xFF15161C), 1f to Color(0xFF050608), center = c, radius = radius), radius, c)
        val groove = 0.6.dp.toPx()
        for (i in 0 until 16) {
            drawCircle(Color.White.copy(alpha = if (i % 4 == 0) 0.11f else 0.05f), radius * (0.40f + i * 0.037f), c, style = Stroke(groove))
        }
        rotate(spin() * 360f, c) {
            drawCircle(
                Brush.sweepGradient(
                    0f to Color.Transparent, 0.10f to Color.White.copy(alpha = 0.20f), 0.20f to Color.Transparent,
                    0.55f to Color.Transparent, 0.62f to Color.White.copy(alpha = 0.12f), 0.70f to Color.Transparent, 1f to Color.Transparent,
                    center = c
                ), radius * 0.985f, c
            )
        }
        val label = radius * 0.34f
        drawCircle(Brush.linearGradient(listOf(labelStart, labelEnd), c - Offset(label, label), c + Offset(label, label)), label, c)
        drawCircle(Color.White.copy(alpha = 0.35f), label * 0.72f, c, style = Stroke(0.6.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.30f), label, c, style = Stroke(1.dp.toPx()))
        drawCircle(Color(0xFF050608), radius * 0.05f, c)
        drawCircle(Color(0xFFB9BDC9), radius * 0.02f, c)
        drawCircle(Color.White.copy(alpha = 0.10f), radius - 0.5.dp.toPx(), c, style = Stroke(1.dp.toPx()))
    }
}

/**
 * Album sleeve with its record sliding out to the end side: the cover (or a generated sleeve), a
 * glossy highlight and the spinning disc. Takes [size] × 1.46 [size].
 */
@Composable
internal fun VinylSleeve(
    uri: String?,
    title: String,
    artist: String,
    size: Dp,
    modifier: Modifier = Modifier,
    spin: () -> Float = { 0f },
    tilt: Float = 0f,
    describe: Boolean = false
) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape((size.value * 0.03f).coerceIn(2f, 6f).dp)
    Box(modifier.size(width = size * 1.46f, height = size)) {
        VinylDisc(
            Modifier.size(size * 0.94f).align(Alignment.CenterStart).offset(x = size * 0.50f).graphicsLayer { rotationZ = tilt * 0.5f },
            labelStart = colors.accentPrimary, labelEnd = colors.accentSecondary, spin = spin
        )
        Box(Modifier.align(Alignment.CenterStart).graphicsLayer { rotationZ = tilt }) {
            WrappedArtwork(
                uri, title, size, artist = artist, shape = shape, describe = describe,
                modifier = Modifier.shadow((size.value * 0.08f).coerceIn(4f, 18f).dp, shape)
            )
            Box(
                Modifier.size(size).clip(shape).drawBehind {
                    drawRect(Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.22f), 0.38f to Color.Transparent, 0.82f to Color.Transparent, 1f to Color.White.copy(alpha = 0.07f),
                        start = Offset.Zero, end = Offset(size.toPx(), size.toPx())
                    ))
                    drawLine(Color.White.copy(alpha = 0.30f), Offset(0f, 0.5f), Offset(this.size.width, 0.5f), 1.dp.toPx())
                }.clearAndSetSemantics { }
            )
        }
    }
}

/** Deterministic editorial sleeve for a track without artwork: gradient, one of four print motifs and a serif monogram. */
@Composable
internal fun GeneratedSleeve(title: String, artist: String, size: Dp, shape: Shape, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val seed = WrappedGeometry.sleeveSeed(title, artist)
    val shift = (seed % 56) - 28f
    val base = com.lirix.app.ui.theme.ContrastClampHelper.rgbToHsl(colors.accentPrimary)
    val second = com.lirix.app.ui.theme.ContrastClampHelper.rgbToHsl(colors.accentSecondary)
    val hsl = com.lirix.app.ui.theme.ContrastClampHelper::hslToRgb
    val start = hsl(base[0] + shift, (base[1] * 0.85f).coerceIn(0.25f, 0.85f), if (colors.isDark) 0.30f else 0.40f, 1f)
    val end = hsl(second[0] + shift * 0.5f, (second[1] * 0.80f).coerceIn(0.2f, 0.8f), if (colors.isDark) 0.13f else 0.22f, 1f)
    val line = hsl(base[0] + shift, (base[1] * 0.9f).coerceIn(0.3f, 0.95f), if (colors.isDark) 0.70f else 0.78f, 1f)
    val ink = WrappedPalette.onColor(start)
    val variant = (seed / 56) % 4
    Box(
        modifier.size(size).clip(shape).drawBehind {
            drawRect(Brush.linearGradient(listOf(start, end), Offset.Zero, Offset(this.size.width, this.size.height)))
            val w = this.size.width
            val h = this.size.height
            val stroke = (w * 0.012f).coerceAtLeast(1f)
            when (variant) {
                0 -> for (i in 1..8) drawCircle(line.copy(alpha = 0.55f - i * 0.05f), w * 0.11f * i, Offset(w * 0.96f, h * 0.96f), style = Stroke(stroke))
                1 -> {
                    drawCircle(line.copy(alpha = 0.85f), w * 0.30f, Offset(w * 0.62f, h * 0.78f))
                    for (i in 0 until 5) drawRect(end, Offset(0f, h * (0.74f + i * 0.055f)), Size(w, h * 0.022f * (i + 1) * 0.6f))
                }
                2 -> {
                    val step = w / 9f
                    for (x in 0 until 10) for (y in 0 until 10) {
                        val fade = ((x + y) / 18f)
                        drawCircle(line.copy(alpha = 0.18f + 0.5f * fade), step * 0.14f * (0.4f + fade), Offset(step * (x + 0.5f), step * (y + 0.5f)))
                    }
                }
                else -> rotate(-32f, Offset(w / 2f, h / 2f)) {
                    drawRect(line.copy(alpha = 0.75f), Offset(-w * 0.2f, h * 0.52f), Size(w * 1.4f, h * 0.10f))
                    drawRect(line.copy(alpha = 0.40f), Offset(-w * 0.2f, h * 0.68f), Size(w * 1.4f, h * 0.035f))
                    drawRect(line.copy(alpha = 0.25f), Offset(-w * 0.2f, h * 0.76f), Size(w * 1.4f, h * 0.015f))
                }
            }
            if (w > 56.dp.toPx()) {
                val inset = w * 0.06f
                drawRect(ink.copy(alpha = 0.22f), Offset(inset, inset), Size(w - inset * 2, h - inset * 2), style = Stroke(0.75.dp.toPx()))
            }
        }.clearAndSetSemantics { }
    ) {
        val large = size >= 56.dp
        Text(
            artworkMonogram(title),
            style = WrappedType.serif((size.value * if (large) 0.36f else 0.46f).coerceAtLeast(11f).sp),
            color = ink, maxLines = 1,
            modifier = if (large) Modifier.align(Alignment.TopStart).padding(start = size * 0.11f, top = size * 0.07f)
            else Modifier.align(Alignment.Center)
        )
    }
}

/** Emblem of an archetype for its stamp. */
internal fun ListeningArchetype.emblem(): ImageVector = when (this) {
    ListeningArchetype.NIGHT_OWL, ListeningArchetype.NIGHT_DREAMER -> Icons.Default.NightsStay
    ListeningArchetype.LOYAL_REPEATER -> Icons.Default.Repeat
    ListeningArchetype.GENRE_NOMAD, ListeningArchetype.DISCOVERY_HUNTER -> Icons.Default.Explore
    ListeningArchetype.ACOUSTIC_BARD -> Icons.Default.LibraryMusic
    ListeningArchetype.DAY_WORKER -> Icons.Default.WbSunny
    ListeningArchetype.CASUAL_LISTENER -> Icons.Default.Headphones
    ListeningArchetype.MARATHON_RUNNER -> Icons.Default.Timer
}

/**
 * Ticket with rounded corners and two half-round notches where the stub at the end side is torn
 * off. Traced as one contour (no path boolean operations), so it works on every renderer.
 */
private class TicketShape(private val stub: Dp, private val notch: Dp, private val corner: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val w = size.width
        val h = size.height
        val r = corner.toPx().coerceIn(0f, minOf(w, h) / 2f)
        val n = notch.toPx().coerceIn(0f, minOf(w / 4f, h / 2f))
        val stubX = if (layoutDirection == LayoutDirection.Ltr) w - stub.toPx() else stub.toPx()
        val x = if (w > 2f * (r + n)) stubX.coerceIn(r + n, w - r - n) else w / 2f
        Outline.Generic(Path().apply {
            moveTo(r, 0f)
            lineTo(x - n, 0f)
            arcTo(Rect(Offset(x, 0f), n), 180f, -180f, false) // Top notch, bulging into the ticket.
            lineTo(w - r, 0f)
            arcTo(Rect(w - 2f * r, 0f, w, 2f * r), 270f, 90f, false)
            lineTo(w, h - r)
            arcTo(Rect(w - 2f * r, h - 2f * r, w, h), 0f, 90f, false)
            lineTo(x + n, h)
            arcTo(Rect(Offset(x, h), n), 0f, -180f, false) // Bottom notch.
            lineTo(r, h)
            arcTo(Rect(0f, h - 2f * r, 2f * r, h), 90f, 90f, false)
            lineTo(0f, r)
            arcTo(Rect(0f, 0f, 2f * r, 2f * r), 180f, 90f, false)
            close()
        })
    }
}

/** The listener type as a solid accent ticket: label, serif title, the engine rule and a stamped emblem stub. */
@Composable
internal fun ArchetypeTicket(archetype: ListeningArchetype, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val fill = colors.accentPrimary
    val ink = WrappedPalette.onColor(fill)
    val stub = 92.dp
    Row(
        modifier.fillMaxWidth().clip(TicketShape(stub, 11.dp, 14.dp)).background(fill)
            .drawBehind {
                val x = if (layoutDirection == LayoutDirection.Ltr) size.width - stub.toPx() else stub.toPx()
                drawLine(
                    ink.copy(alpha = 0.45f), Offset(x, 14.dp.toPx()), Offset(x, size.height - 14.dp.toPx()), 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                )
            }
            .testTag("wrapped-story-archetype"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(start = 18.dp, top = 16.dp, bottom = 18.dp, end = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.wrapped_archetype_label).uppercase(), style = WrappedType.micro, color = ink)
            Text(archetype.title(), style = WrappedType.serif(24.sp), color = ink)
            Text(archetype.reason(), style = LirixMobileTypography.bodySmall, color = ink)
        }
        Box(Modifier.width(stub), contentAlignment = Alignment.Center) {
            ArchetypeStamp(archetype, ink, Modifier.size(62.dp).rotate(-12f))
        }
    }
}

/** Round rubber-stamp emblem in [ink]. */
@Composable
internal fun ArchetypeStamp(archetype: ListeningArchetype, ink: Color, modifier: Modifier = Modifier) {
    Box(modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2f
            drawCircle(ink.copy(alpha = 0.9f), r - 1.dp.toPx(), style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()))))
            drawCircle(ink.copy(alpha = 0.7f), r * 0.78f, style = Stroke(1.dp.toPx()))
        }
        Icon(archetype.emblem(), contentDescription = null, tint = ink, modifier = Modifier.size(26.dp))
    }
}

/** Stacked sleeves of up to three covers, fanned like records on a shelf; decorative. */
@Composable
internal fun SleeveFan(tracks: List<Pair<String?, Pair<String, String>>>, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    if (tracks.isEmpty()) return
    Box(modifier.size(width = size * 1.9f, height = size * 1.2f).clearAndSetSemantics { }) {
        tracks.take(3).reversed().forEachIndexed { reversedIndex, (uri, names) ->
            val index = tracks.take(3).size - 1 - reversedIndex
            val scale = 1f - index * 0.14f
            Box(
                Modifier.align(Alignment.CenterEnd).offset(x = -(size * 0.42f) * index)
                    .graphicsLayer { rotationZ = listOf(4f, -7f, -15f)[index] }
            ) {
                WrappedArtwork(uri, names.first, size * scale, artist = names.second, shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.shadow(10.dp, RoundedCornerShape(4.dp)))
            }
        }
    }
}
