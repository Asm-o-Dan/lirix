package com.lirix.app.ui.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.PeriodMood
import com.lirix.app.analytics.SoundMeter
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.SoundSummaryEngine
import com.lirix.app.ui.label
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens

@Composable
internal fun SoundSlide(content: WrappedStoryContent, progress: () -> Float) {
    val summary = content.sound ?: return
    // The blocks share the height of the slide, so a period with little data does not leave half of it empty.
    val ready = soundAvailability(summary, content.metadataEnabled) == SoundAvailability.READY
    Column(Modifier.testTag("wrapped-story-sound"), if (ready) Arrangement.SpaceBetween else Arrangement.Top) {
        WrappedKicker(stringResource(R.string.wrapped_sound_title), Modifier.padding(bottom = 18.dp))
        if (ready) SoundReady(summary, progress) else SoundNotice(soundExplanation(summary, content.metadataEnabled))
    }
}

/** The same honest explanations as the screen's sound section. */
@Composable
internal fun soundExplanation(summary: SoundSummary, metadataEnabled: Boolean): String = when (soundAvailability(summary, metadataEnabled)) {
    SoundAvailability.DISABLED -> stringResource(R.string.wrapped_sound_disabled)
    SoundAvailability.NO_LISTENING -> stringResource(R.string.wrapped_sound_no_listening)
    SoundAvailability.TOO_FEW, SoundAvailability.READY ->
        stringResource(R.string.wrapped_sound_few, summary.tracksWithData, summary.tracksListened, SoundSummaryEngine.MIN_TRACKS)
}

/** Editorial note: an accent margin rule beside a serif statement; no figures are invented. */
@Composable
private fun SoundNotice(text: String) {
    val colors = LirixThemeTokens.colors
    val accent = WrappedPalette.displayAccent(colors)
    Row(Modifier.fillMaxWidth().drawBehind { drawRect(accent, Offset.Zero, Size(3.dp.toPx(), size.height)) }.padding(start = 18.dp, top = 4.dp, bottom = 4.dp)) {
        Text(text, style = WrappedType.serif(21.sp, androidx.compose.ui.text.font.FontWeight.Normal), color = colors.textPrimary,
            modifier = Modifier.testTag("wrapped-story-sound-note"))
    }
}

@Composable
private fun ColumnScope.SoundReady(summary: SoundSummary, progress: () -> Float) {
    val colors = LirixThemeTokens.colors
    val facts = buildList {
        summary.averageBpm?.let {
            add(WrappedMetricSpec("$it", stringResource(R.string.wrapped_sound_tempo),
                "${stringResource(R.string.wrapped_sound_tempo)}: ${stringResource(R.string.wrapped_sound_tempo_value, it)}",
                unit = stringResource(R.string.wrapped_unit_bpm)))
        }
        summary.majorPercent?.let {
            add(WrappedMetricSpec(stringResource(R.string.wrapped_percent, it), stringResource(R.string.wrapped_sound_major),
                "${stringResource(R.string.wrapped_sound_major)}: ${stringResource(R.string.wrapped_percent, it)}"))
        }
    }
    val block = Modifier.padding(bottom = 16.dp)
    val mood = summary.mood
    if (mood != null) {
        // The aura beside the mood, with tempo and key as callouts under it.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = block.rise(progress, 0)) {
            MoodAura(mood, Modifier.size(84.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.wrapped_mood_label).uppercase(), style = WrappedType.micro, color = colors.textPrimary)
                Text(mood.label(), style = WrappedType.serif(24.sp), color = colors.textPrimary)
                if (facts.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        facts.forEach { WrappedMetric(it, Modifier.weight(1f), valueSize = 24.sp, valueColor = colors.textPrimary) }
                    }
                }
            }
        }
    } else if (facts.isNotEmpty()) {
        // Alone on the slide, the tempo is its headline.
        WrappedMetricStrip(facts, block.rise(progress, 0), valueSize = if (summary.meters.isEmpty()) 88.sp else 30.sp)
    }
    val radar = WrappedGeometry.radarMeters(summary.meters)
    if (radar != null) SonicRadar(radar, progress, block.rise(progress, 1))
    else if (summary.meters.isNotEmpty()) WrappedMetricStrip(summary.meters.map { meter ->
        val label = meter.trait.label()
        val value = stringResource(R.string.wrapped_percent, meter.percent)
        WrappedMetricSpec(value, label, "$label, $value")
    }, block.rise(progress, 1), valueSize = 26.sp)
    if (summary.genres.isNotEmpty()) GenrePoster(summary, block.rise(progress, 2))
    if (summary.decades.isNotEmpty()) DecadeSkyline(summary, progress, block.rise(progress, 3))
    Text(stringResource(R.string.wrapped_sound_note, summary.tracksWithData, summary.tracksListened),
        style = LirixMobileTypography.bodySmall, color = colors.textPrimary)
}

/** Glowing sphere coloured by the period mood: drive moods burn hotter, calm ones are softer; dark ones sink. */
@Composable
private fun MoodAura(mood: PeriodMood, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val drive = mood == PeriodMood.BRIGHT_DRIVE || mood == PeriodMood.DARK_DRIVE
    val bright = mood == PeriodMood.BRIGHT_DRIVE || mood == PeriodMood.BRIGHT_CALM
    val lead = if (drive) colors.accentPrimary else colors.accentSecondary
    val other = if (drive) colors.accentSecondary else colors.accentPrimary
    val core = if (bright) lerp(lead, Color.White, 0.55f) else lerp(lead, Color.Black, 0.35f)
    val rim = if (bright) other else lerp(other, Color.Black, 0.55f)
    Canvas(modifier.clearAndSetSemantics { }) {
        val r = size.minDimension / 2f
        val c = center
        drawCircle(Brush.radialGradient(0f to lead.copy(alpha = 0.45f), 1f to Color.Transparent, center = c, radius = r), r, c)
        val sphere = r * 0.62f
        val light = c - Offset(sphere * 0.35f, sphere * 0.35f)
        drawCircle(Brush.radialGradient(0f to core, 0.45f to lead, 1f to rim, center = light, radius = sphere * 1.5f), sphere, c)
        drawCircle(Color.White.copy(alpha = if (bright) 0.55f else 0.25f), sphere * 0.16f, light)
        val rings = if (drive) 3 else 1
        for (i in 1..rings) drawCircle(lead.copy(alpha = 0.35f / i), sphere + i * 5.dp.toPx(), c, style = Stroke(1.dp.toPx()))
    }
}

/**
 * Four-axis radar of energy, positivity, danceability and acousticness: an orbital web of rings and
 * diagonal axes, a gradient polygon with glowing vertices and full labels with values in the corners.
 */
@Composable
private fun SonicRadar(meters: List<SoundMeter>, progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val accent = WrappedPalette.displayAccent(colors)
    val labels = meters.map { it.trait.label() }
    val values = meters.map { stringResource(R.string.wrapped_percent, it.percent) }
    val description = labels.indices.joinToString(", ") { "${labels[it]}, ${values[it]}" }
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val strongest = meters.indices.maxBy { meters[it].percent }
    Box(modifier.fillMaxWidth().height(RADAR_HEIGHT).clearAndSetSemantics { contentDescription = description; testTag = "wrapped-story-radar" }) {
        Canvas(Modifier.matchParentSize()) {
            val grow = progress().coerceIn(0f, 1f)
            val c = center
            // Sized so the web and its axes stay clear of the corner labels (≤ RADAR_LABEL_WIDTH wide).
            val radius = size.height * 0.355f
            // Orbital web: rings at 25/50/75/100 %, the outer one solid, and the four diagonal axes.
            for (k in 1..4) {
                drawCircle(colors.textPrimary.copy(alpha = if (k == 4) 0.34f else 0.16f), radius * k / 4f, c,
                    style = Stroke(1.dp.toPx(), pathEffect = if (k == 4) null else PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))))
            }
            for (i in 0..3) {
                drawLine(colors.textPrimary.copy(alpha = 0.26f), c, WrappedGeometry.radarPoint(c, radius * 1.12f, i, 1f, mirrored), 1.dp.toPx())
            }
            val points = meters.mapIndexed { i, meter -> WrappedGeometry.radarPoint(c, radius, i, meter.percent / 100f * grow, mirrored) }
            val shape = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
            drawPath(shape, Brush.linearGradient(listOf(colors.accentPrimary.copy(alpha = 0.42f), colors.accentSecondary.copy(alpha = 0.30f)),
                c - Offset(radius, radius), c + Offset(radius, radius)))
            drawPath(shape, colors.accentPrimary, style = Stroke(2.dp.toPx()))
            points.forEach { p ->
                drawCircle(colors.accentPrimary.copy(alpha = 0.28f), 9.dp.toPx(), p)
                drawCircle(colors.accentPrimary, 4.5.dp.toPx(), p)
                drawCircle(colors.appBackground, 1.8.dp.toPx(), p)
            }
            drawCircle(colors.textPrimary.copy(alpha = 0.5f), 2.dp.toPx(), c)
        }
        val corners = listOf(Alignment.TopStart, Alignment.TopEnd, Alignment.BottomEnd, Alignment.BottomStart)
        meters.indices.forEach { i ->
            val end = i == 1 || i == 2
            Column(Modifier.align(corners[i]).widthIn(max = RADAR_LABEL_WIDTH), horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
                Text(values[i], style = WrappedType.numeral(24.sp), color = if (i == strongest) accent else colors.textPrimary, maxLines = 1)
                FitText(labels[i].uppercase(), WrappedType.micro, colors.textPrimary, minScale = 0.7f, textAlign = if (end) TextAlign.End else TextAlign.Start)
            }
        }
    }
}

internal val RADAR_HEIGHT = 236.dp
internal val RADAR_LABEL_WIDTH = 112.dp

/** Top genre as poster type with its share; the rest as a quiet line. */
@Composable
private fun GenrePoster(summary: SoundSummary, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val top = summary.genres.first()
    val share = stringResource(R.string.wrapped_percent, top.percent)
    val others = summary.genres.drop(1).map { "${it.genre} ${stringResource(R.string.wrapped_percent, it.percent)}" }
    Column(modifier) {
        Text(stringResource(R.string.wrapped_genre_top).uppercase(), style = WrappedType.micro, color = colors.textPrimary, modifier = Modifier.semantics { heading() })
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "${top.genre} $share" }, verticalAlignment = Alignment.Bottom) {
            FitText(top.genre, WrappedType.serif(36.sp), colors.textPrimary, Modifier.weight(1f, fill = false), minScale = 0.55f)
            Spacer(Modifier.width(10.dp))
            Text(share, style = WrappedType.numeral(30.sp), color = WrappedPalette.displayAccent(colors), maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
        }
        if (others.isNotEmpty()) {
            Text(others.joinToString("   ·   "), style = LirixMobileTypography.bodyMedium, color = colors.textPrimary)
        }
    }
}

/** Release decades as pillars, each with its share on top; the largest one in the primary accent. */
@Composable
private fun DecadeSkyline(summary: SoundSummary, progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val levels = relativeLevels(summary.decades.map { it.percent.toLong() })
    val top = levels.indices.maxByOrNull { levels[it] }
    Column(modifier) {
        Text(stringResource(R.string.wrapped_decades_title).uppercase(), style = WrappedType.micro, color = colors.textPrimary, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            summary.decades.forEachIndexed { index, decade ->
                val label = stringResource(R.string.wrapped_decade, decade.decade)
                val value = stringResource(R.string.wrapped_percent, decade.percent)
                val lead = index == top
                Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$label, $value" }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value, style = WrappedType.numeral(15.sp), color = colors.textPrimary, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    Canvas(Modifier.fillMaxWidth().height((50f * levels[index] * progress().coerceIn(0f, 1f)).coerceAtLeast(6f).dp)) {
                        val fill = if (lead) Brush.verticalGradient(listOf(colors.accentPrimary, colors.accentPrimary.copy(alpha = 0.55f)))
                        else Brush.verticalGradient(listOf(colors.accentSecondary.copy(alpha = 0.85f), colors.accentSecondary.copy(alpha = 0.35f)))
                        drawRoundRect(fill, cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()))
                        var y = 6.dp.toPx()
                        while (y < size.height - 2.dp.toPx()) {
                            drawLine(colors.appBackground.copy(alpha = 0.28f), Offset(size.width * 0.18f, y), Offset(size.width * 0.82f, y), 1.dp.toPx())
                            y += 6.dp.toPx()
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    FitText(label, WrappedType.micro.copy(letterSpacing = 0.4.sp), colors.textPrimary, minScale = 0.7f, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
