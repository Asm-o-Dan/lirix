package com.lirix.app.ui.share

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.ui.components.EditorialType
import com.lirix.app.ui.formatPlayerTime
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.wrapped.GeneratedSleeve
import com.lirix.app.ui.wrapped.VinylDisc
import kotlin.math.abs
import kotlin.math.pow

/** Looks of a song card, in the order of the carousel. */
internal enum class SongCardStyle(@StringRes val label: Int) {
    COVER(R.string.share_style_cover),
    LINES(R.string.share_style_lines),
    RECORD(R.string.share_style_record),
    POSTER(R.string.share_style_poster);

    companion object {
        /** A song without lyrics has no quote to show. */
        fun available(hasLyrics: Boolean): List<SongCardStyle> = if (hasLyrics) entries else entries - LINES
    }
}

/** What a card says about the song. */
internal data class SongCardText(val title: String, val artist: String, val durationMs: Long = 0L, val quote: List<String> = emptyList())

/** One song card. It fills its canvas (400 dp wide, 9:16 or 4:5) and never depends on the screen. */
@Composable
internal fun SongCard(style: SongCardStyle, text: SongCardText, art: SongCardArt, modifier: Modifier = Modifier) {
    val theme = LirixThemeTokens.colors
    val tone = remember(art, theme) { CardTone.of(art.palette, theme) }
    val set = remember(text) { text.copy(title = tidyBreaks(text.title), quote = text.quote.map(::tidyBreaks)) }
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds()) {
        val tall = maxHeight > maxWidth * 1.5f
        when (style) {
            SongCardStyle.COVER -> CoverCard(set, art, tone, tall)
            SongCardStyle.LINES -> LinesCard(set, art, tone, tall)
            SongCardStyle.RECORD -> RecordCard(set, art, tone, tall)
            SongCardStyle.POSTER -> PosterCard(set, art, tall)
        }
    }
}

/** The cover floats over its own blurred light. */
@Composable
private fun CoverCard(text: SongCardText, art: SongCardArt, tone: CardTone, tall: Boolean) {
    Box(Modifier.fillMaxSize().background(tone.deep)) {
        art.haze?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.30f), 0.45f to Color.Black.copy(alpha = 0.36f), 1f to Color.Black.copy(alpha = 0.72f)
        )))
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(if (tall) 0.9f else 1f))
            CardCover(text, art, if (tall) 320.dp else 292.dp, RoundedCornerShape(14.dp), Modifier.softShadow(14.dp, 46.dp, 0.46f, 24.dp))
            Spacer(Modifier.height(if (tall) 38.dp else 22.dp))
            FittedTitle(text.title, if (tall) listOf(34, 30, 26, 23) else listOf(27, 24, 21), tone.ink, if (tall) 2 else 1, TextAlign.Center)
            Spacer(Modifier.height(if (tall) 8.dp else 4.dp))
            Artist(text.artist, tone.quiet, if (tall) 18.sp else 16.sp, TextAlign.Center)
            Spacer(Modifier.weight(1f))
            Mark(tone.quiet)
            Spacer(Modifier.height(if (tall) 44.dp else 20.dp))
        }
    }
}

/** A passage of the song set like a page of a book. */
@Composable
private fun LinesCard(text: SongCardText, art: SongCardArt, tone: CardTone, tall: Boolean) {
    val side = 38.dp
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tone.mid, tone.deep)))
            .padding(start = side, end = side, top = if (tall) 52.dp else 32.dp, bottom = if (tall) 48.dp else 30.dp)
    ) {
        Mark(tone.quiet)
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.CenterStart) {
            Quote(text.quote, tone, if (tall) listOf(42, 38, 34, 31, 28, 25, 22, 19, 17, 15) else listOf(34, 31, 28, 25, 22, 19, 17, 15, 13))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tone.ink.copy(alpha = 0.16f)))
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            CardCover(text, art, 54.dp, RoundedCornerShape(7.dp))
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text.title, style = EditorialType.serif(18.sp), color = tone.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Artist(text.artist, tone.quiet, 14.sp)
            }
        }
    }
}

/** Every line is a paragraph of its own; the largest size at which the whole passage fits is used. */
@Composable
private fun Quote(lines: List<String>, tone: CardTone, sizes: List<Int>) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
        val barSpace = 22.dp
        val density = androidx.compose.ui.platform.LocalDensity.current
        val width = with(density) { constraints.maxWidth - barSpace.roundToPx() }
        val size = remember(lines, sizes, constraints, density) {
            sizes.firstOrNull { candidate ->
                val gap = with(density) { quoteGap(candidate).roundToPx() }
                val style = quoteStyle(candidate)
                val results = lines.map { measurer.measure(it, style, constraints = Constraints(maxWidth = width.coerceAtLeast(1))) }
                results.sumOf { it.size.height } + gap * (lines.size - 1) <= constraints.maxHeight
            } ?: sizes.last()
        }
        Row(Modifier.drawBehind {
            val bar = 4.dp.toPx()
            val inset = 5.dp.toPx()
            drawRoundRect(tone.accent, Offset(0f, inset), Size(bar, this.size.height - inset * 2), CornerRadius(bar / 2))
        }.padding(start = barSpace)) {
            Column(verticalArrangement = Arrangement.spacedBy(quoteGap(size))) {
                lines.forEach { Text(it, style = quoteStyle(size), color = tone.ink) }
            }
        }
    }
}

private fun quoteGap(size: Int): Dp = (size * 0.42f).dp

private fun quoteStyle(size: Int): TextStyle =
    EditorialType.serif(size.sp, FontWeight.SemiBold).copy(lineHeight = size.sp * 1.22f, letterSpacing = (-0.01).em, lineBreak = LineBreak.Heading)

/** A record larger than the card, with the cover on its label. */
@Composable
private fun RecordCard(text: SongCardText, art: SongCardArt, tone: CardTone, tall: Boolean) {
    val theme = LirixThemeTokens.colors
    val disc = if (tall) 560.dp else 440.dp
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tone.mid, tone.deep)))) {
        Box(
            Modifier.align(Alignment.TopCenter).offset(x = if (tall) 58.dp else 70.dp, y = if (tall) (-84).dp else (-118).dp).requiredSize(disc)
                .softShadow(disc / 2, 40.dp, 0.5f, 22.dp),
            contentAlignment = Alignment.Center
        ) {
            VinylDisc(Modifier.fillMaxSize(), art.palette?.vibrant ?: theme.accentPrimary, art.palette?.companion ?: theme.accentSecondary, spin = { 0.04f })
            val label = disc * 0.34f
            CardCover(text, art, label, CircleShape)
            Canvas(Modifier.size(label)) {
                drawCircle(Color.Black.copy(alpha = 0.35f), size.minDimension / 2f, style = Stroke(2.dp.toPx()))
                drawCircle(Color.White.copy(alpha = 0.22f), size.minDimension * 0.12f, style = Stroke(1.dp.toPx()))
                drawCircle(tone.deep, 7.dp.toPx())
                drawCircle(Color.White.copy(alpha = 0.35f), 7.dp.toPx(), style = Stroke(1.dp.toPx()))
            }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 38.dp, end = 38.dp, bottom = if (tall) 48.dp else 30.dp)) {
            FittedTitle(text.title, if (tall) listOf(40, 36, 32, 28, 24) else listOf(30, 27, 24, 21), tone.ink, if (tall) 3 else 2)
            Spacer(Modifier.height(6.dp))
            Artist(text.artist, tone.quiet, if (tall) 18.sp else 16.sp)
            Spacer(Modifier.height(if (tall) 30.dp else 16.dp))
            Mark(tone.quiet)
        }
    }
}

private val Paper = Color(0xFFF4EFE6)
private val PaperInk = Color(0xFF1D1A16)
private val PaperQuiet = Color(0xFF6A6258)

/** A printed poster: the cover, the name of the song and the colours the cover is made of. */
@Composable
private fun PosterCard(text: SongCardText, art: SongCardArt, tall: Boolean) {
    val side = if (tall) 32.dp else 28.dp
    Column(
        Modifier.fillMaxSize().background(Paper).padding(start = side, end = side, top = side, bottom = if (tall) 40.dp else 24.dp),
        horizontalAlignment = Alignment.Start
    ) {
        if (tall) Spacer(Modifier.height(20.dp))
        if (tall) CardCover(text, art, 336.dp, RoundedCornerShape(3.dp))
        else CardCover(text, art, 344.dp, RoundedCornerShape(3.dp), height = 284.dp)
        Spacer(Modifier.height(if (tall) 22.dp else 16.dp))
        if (art.swatches.size > 1) Row(Modifier.fillMaxWidth().height(if (tall) 14.dp else 10.dp).clip(RoundedCornerShape(2.dp))) {
            art.swatches.forEach { Box(Modifier.weight(1f).fillMaxSize().background(it)) }
        } else Box(Modifier.fillMaxWidth().height(2.dp).background(PaperInk))
        Spacer(Modifier.height(if (tall) 26.dp else 14.dp))
        FittedTitle(text.title, if (tall) listOf(44, 39, 34, 30, 26, 23) else listOf(30, 27, 24, 21), PaperInk, if (tall) 3 else 1)
        Spacer(Modifier.height(if (tall) 8.dp else 4.dp))
        Artist(text.artist, PaperQuiet, if (tall) 19.sp else 16.sp)
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Mark(PaperQuiet, Modifier.weight(1f))
            if (text.durationMs > 0L) Text(formatPlayerTime(text.durationMs), style = EditorialType.caption.copy(fontSize = 14.sp), color = PaperQuiet)
        }
    }
}

/** The cover, or the generated sleeve of a song without one. */
@Composable
private fun CardCover(text: SongCardText, art: SongCardArt, width: Dp, shape: Shape, modifier: Modifier = Modifier, height: Dp = width) {
    val cover = art.cover
    if (cover != null) {
        Image(cover, null, modifier.size(width, height).clip(shape), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
    } else Box(modifier.size(width, height).clip(shape), contentAlignment = Alignment.TopStart) {
        GeneratedSleeve(text.title, text.artist, width, shape)
    }
}

@Composable
private fun Artist(name: String, color: Color, size: TextUnit, align: TextAlign? = null) {
    Text(
        name, Modifier.fillMaxWidth(), style = EditorialType.body.copy(fontSize = size, lineHeight = size * 1.25f, fontWeight = FontWeight.Medium),
        color = color, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

/** The signature of the app: small enough to stay out of the way. */
@Composable
internal fun Mark(color: Color, modifier: Modifier = Modifier) {
    Text("Lirix", modifier, style = EditorialType.serif(16.sp, FontWeight.SemiBold), color = color)
}

/** A serif title in the largest of [sizes] at which it takes at most [maxLines] whole lines. */
@Composable
private fun FittedTitle(title: String, sizes: List<Int>, color: Color, maxLines: Int, align: TextAlign? = null) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val size = remember(title, sizes, constraints.maxWidth) { fittedTitleSize(measurer, title, sizes, constraints.maxWidth, maxLines) }
        Text(title, Modifier.fillMaxWidth(), style = titleStyle(size), color = color, textAlign = align, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

private fun titleStyle(size: Int) = EditorialType.serif(size.sp).copy(lineHeight = size.sp * 1.1f, letterSpacing = (-0.015).em, lineBreak = LineBreak.Heading)

/** A size also has to keep every word whole: a word broken in the middle looks like a mistake. */
internal fun fittedTitleSize(measurer: TextMeasurer, title: String, sizes: List<Int>, width: Int, maxLines: Int): Int {
    val longest = title.split(' ').maxByOrNull { it.length }.orEmpty()
    return sizes.firstOrNull { size ->
        val style = titleStyle(size)
        !measurer.measure(title, style, constraints = Constraints(maxWidth = width), maxLines = maxLines).hasVisualOverflow &&
            measurer.measure(longest, style, softWrap = false).size.width <= width
    } ?: sizes.last()
}

/**
 * Soft drop shadow drawn as translucent rings: unlike an elevation it is also drawn into the
 * exported picture. [blur] is how far it spreads, [drop] how far it falls.
 */
private fun Modifier.softShadow(corner: Dp, blur: Dp, strength: Float, drop: Dp): Modifier = drawBehind {
    val rings = 40
    val spread = blur.toPx()
    // Rings lie on top of each other, so each one adds its share of the final darkness.
    val alpha = 1f - (1f - strength).pow(1f / rings)
    for (ring in 0 until rings) {
        // A little denser around the edge of the shape: the shadow fades out instead of ending.
        val at = 1f - 2f * ring / (rings - 1)
        val grow = spread * at * abs(at).pow(0.25f)
        drawRoundRect(
            Color.Black.copy(alpha = alpha), Offset(-grow, -grow + drop.toPx()), Size(size.width + grow * 2, size.height + grow * 2),
            CornerRadius((corner.toPx() + grow).coerceAtLeast(0f))
        )
    }
}
