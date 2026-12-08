package com.lirix.app.ui.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.TimeOfDaySlot
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.cos
import kotlin.math.sin

/**
 * 24-hour orbital clock, midnight at the top: dashed orbit, hour ticks with 00/06/12/18, one sector
 * band per slot whose thickness and radiant beams follow its share relative to the dominant slot,
 * and an inner dial with the dominant share.
 */
@Composable
internal fun TimeOfDayDial(rhythm: ListeningRhythm, progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val slotLabels = TimeOfDaySlot.entries.associateWith { it.label() }
    val description = rhythm.slots.map { (slot, share) ->
        stringResource(R.string.wrapped_rhythm_slot_cd, slotLabels.getValue(slot), percentOf(share))
    }.joinToString(", ")
    val maxShare = rhythm.slots.maxOf { it.second }.coerceAtLeast(0.0001f)
    val measurer = rememberTextMeasurer()
    val markStyle = TextStyle(fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary, fontFeatureSettings = "tnum")
    val accent = WrappedPalette.displayAccent(colors)
    Box(modifier.clearAndSetSemantics { contentDescription = description; testTag = "wrapped-rhythm-dial" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val grow = progress().coerceIn(0f, 1f)
            val r = size.minDimension / 2f
            val c = center
            drawCircle(colors.textPrimary.copy(alpha = 0.30f), r - 1.dp.toPx(), c,
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))))
            for (hour in 0 until 24) {
                val a = Math.toRadians(WrappedGeometry.clockAngle(hour.toFloat()).toDouble())
                val major = hour % 6 == 0
                val from = r * if (major) 0.86f else 0.89f
                val to = r * 0.94f
                drawLine(colors.textPrimary.copy(alpha = if (major) 0.7f else 0.28f),
                    Offset(c.x + from * cos(a).toFloat(), c.y + from * sin(a).toFloat()),
                    Offset(c.x + to * cos(a).toFloat(), c.y + to * sin(a).toFloat()), if (major) 1.6.dp.toPx() else 1.dp.toPx())
                if (major) {
                    val mark = measurer.measure("%02d".format(hour), markStyle)
                    val at = r * 0.77f
                    drawText(mark, topLeft = Offset(c.x + at * cos(a).toFloat() - mark.size.width / 2f, c.y + at * sin(a).toFloat() - mark.size.height / 2f))
                }
            }
            val band = r * 0.56f
            val bandBox = Size(band * 2, band * 2)
            val bandTopLeft = Offset(c.x - band, c.y - band)
            drawCircle(colors.textPrimary.copy(alpha = 0.08f), band, c, style = Stroke(r * 0.20f))
            rhythm.slots.forEach { (slot, share) ->
                val fraction = share / maxShare * grow
                val dominant = slot == rhythm.dominantSlot
                val color = if (dominant) colors.accentPrimary else colors.accentSecondary.copy(alpha = 0.62f)
                val (start, sweep) = WrappedGeometry.slotSector(slot, gap = 5f)
                val width = r * (0.05f + 0.17f * fraction)
                if (dominant) drawArc(colors.accentPrimary.copy(alpha = 0.22f), start, sweep, false, bandTopLeft, bandBox, style = Stroke(width + 10.dp.toPx()))
                if (fraction > 0f) drawArc(color, start, sweep, false, bandTopLeft, bandBox, style = Stroke(width))
                // Radiant beams, one per hour of the slot.
                for (step in 0 until 6) {
                    val a = Math.toRadians(WrappedGeometry.clockAngle(slot.ordinal * 6 + step + 0.5f).toDouble())
                    val inner = r * 0.38f
                    val outer = inner + r * 0.06f + (band - r * 0.12f - inner - r * 0.06f).coerceAtLeast(0f) * fraction
                    drawLine(color.copy(alpha = color.alpha * 0.8f), Offset(c.x + inner * cos(a).toFloat(), c.y + inner * sin(a).toFloat()),
                        Offset(c.x + outer * cos(a).toFloat(), c.y + outer * sin(a).toFloat()), 2.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            drawCircle(colors.appBackground.copy(alpha = 0.94f), r * 0.36f, c)
            drawCircle(accent, r * 0.36f, c, style = Stroke(1.5.dp.toPx()))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
            Text(
                "${percentOf(rhythm.slots.first { it.first == rhythm.dominantSlot }.second)}%",
                style = WrappedType.numeral(24.sp), color = accent, maxLines = 1
            )
            FitText(slotLabels.getValue(rhythm.dominantSlot).uppercase(), WrappedType.micro, colors.textPrimary, minScale = 0.7f, textAlign = TextAlign.Center)
        }
    }
}

/** Legend: colour key, slot, hours and share, the dominant slot in the display accent. */
@Composable
internal fun TimeOfDayLegend(rhythm: ListeningRhythm, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val accent = WrappedPalette.displayAccent(colors)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rhythm.slots.forEach { (slot, share) ->
            val dominant = slot == rhythm.dominantSlot
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 3.dp, height = 28.dp).background(if (dominant) colors.accentPrimary else colors.accentSecondary.copy(alpha = 0.62f)))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    FitText(slot.label(), LirixMobileTypography.titleSmall.copy(fontWeight = if (dominant) FontWeight.Bold else FontWeight.Medium),
                        colors.textPrimary, minScale = 0.7f)
                    Text(slot.hours(), style = WrappedType.micro.copy(letterSpacing = 0.6.sp), color = colors.textPrimary, maxLines = 1)
                }
                Text("${percentOf(share)}%", style = WrappedType.numeral(17.sp), color = if (dominant) accent else colors.textPrimary, maxLines = 1)
            }
        }
    }
}

/**
 * Weekly skyline: a smooth wave over Monday..Sunday with an equaliser needle per day; the busiest
 * day is crowned and its label set in an accent pill. Hidden when there is no weekly data.
 */
@Composable
internal fun WeeklyBars(rhythm: ListeningRhythm, progress: () -> Float, modifier: Modifier = Modifier) {
    if (rhythm.dayLevels.isEmpty()) return
    val colors = LirixThemeTokens.colors
    val labels = (0..6).map { weekdayLabel(it) }
    val peak = rhythm.peakDayIndex
    val description = buildString {
        if (peak != null) append(stringResource(R.string.wrapped_rhythm_peak_day, weekdayLabel(peak, full = true))).append(". ")
        append(stringResource(if (rhythm.daysByDuration) R.string.wrapped_rhythm_basis_time else R.string.wrapped_rhythm_basis_plays))
    }
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description; testTag = "wrapped-rhythm-week" },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(104.dp)) {
            val grow = progress().coerceIn(0f, 1f)
            val baseline = size.height - 3.dp.toPx()
            val points = WrappedGeometry.weeklyPoints(rhythm.dayLevels, size.width, 16.dp.toPx(), baseline - 6.dp.toPx(), grow)
            drawLine(colors.textPrimary.copy(alpha = 0.25f), Offset(0f, baseline), Offset(size.width, baseline), 1.dp.toPx())
            val curve = Path().apply {
                moveTo(0f, points.first().y)
                lineTo(points.first().x, points.first().y)
                for (i in 1 until points.size) {
                    val a = points[i - 1]
                    val b = points[i]
                    val mid = (b.x - a.x) / 2f
                    cubicTo(a.x + mid, a.y, b.x - mid, b.y, b.x, b.y)
                }
                lineTo(size.width, points.last().y)
            }
            val area = Path().apply { addPath(curve); lineTo(size.width, baseline); lineTo(0f, baseline); close() }
            drawPath(area, Brush.verticalGradient(listOf(colors.accentPrimary.copy(alpha = 0.30f), colors.accentPrimary.copy(alpha = 0f)), 0f, baseline))
            points.forEachIndexed { index, point ->
                val isPeak = index == peak
                drawLine(if (isPeak) colors.accentPrimary else colors.accentSecondary.copy(alpha = 0.55f), Offset(point.x, baseline), point,
                    if (isPeak) 4.dp.toPx() else 2.5.dp.toPx(), cap = StrokeCap.Round)
            }
            drawPath(curve, Brush.horizontalGradient(listOf(colors.accentSecondary, colors.accentPrimary)), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            points.forEachIndexed { index, point ->
                if (index == peak) {
                    drawCircle(colors.accentPrimary.copy(alpha = 0.30f), 11.dp.toPx(), point)
                    drawCircle(colors.accentPrimary, 6.dp.toPx(), point)
                    drawCircle(colors.appBackground, 2.5.dp.toPx(), point)
                } else {
                    drawCircle(colors.accentSecondary, 3.dp.toPx(), point)
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (index == peak) {
                        Text(label, style = LirixMobileTypography.labelSmall.copy(fontWeight = FontWeight.Bold), color = colors.onAccent(), maxLines = 1,
                            modifier = Modifier.clip(CircleShape).background(colors.accentPrimary).padding(horizontal = 7.dp, vertical = 2.dp))
                    } else {
                        Text(label, style = LirixMobileTypography.labelSmall, color = colors.textPrimary, maxLines = 1, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** Dominant time of day, the orbital clock with its legend and the weekly skyline; shared by the slide and the card. */
@Composable
internal fun WrappedRhythmPanel(rhythm: ListeningRhythm, progress: () -> Float, modifier: Modifier = Modifier, clockSize: Dp = 180.dp) {
    Column(modifier) {
        RhythmDay(rhythm, progress, clockSize = clockSize)
        RhythmWeek(rhythm, progress, Modifier.padding(top = 22.dp))
    }
}

/** Headline with the dominant slot, the orbital clock and its legend. */
@Composable
internal fun RhythmDay(rhythm: ListeningRhythm, progress: () -> Float, modifier: Modifier = Modifier, clockSize: Dp = 180.dp) {
    val colors = LirixThemeTokens.colors
    Column(modifier) {
        Text(stringResource(R.string.wrapped_rhythm_peak_slot, rhythm.dominantSlot.label()), style = WrappedType.serif(24.sp), color = colors.textPrimary)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TimeOfDayDial(rhythm, progress, Modifier.size(clockSize).rise(progress, 1))
            Spacer(Modifier.width(14.dp))
            TimeOfDayLegend(rhythm, Modifier.weight(1f).rise(progress, 2))
        }
    }
}

/** Weekly skyline with the busiest day and what the heights mean; nothing without weekly data. */
@Composable
internal fun RhythmWeek(rhythm: ListeningRhythm, progress: () -> Float, modifier: Modifier = Modifier) {
    if (rhythm.dayLevels.isEmpty()) return
    val colors = LirixThemeTokens.colors
    Column(modifier) {
        Text(stringResource(R.string.wrapped_rhythm_week).uppercase(), style = WrappedType.micro, color = colors.textPrimary,
            modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(6.dp))
        WeeklyBars(rhythm, progress, Modifier.rise(progress, 3))
        Spacer(Modifier.height(10.dp))
        rhythm.peakDayIndex?.let {
            Text(stringResource(R.string.wrapped_rhythm_peak_day, weekdayLabel(it, full = true)),
                style = LirixMobileTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary)
        }
        Text(stringResource(if (rhythm.daysByDuration) R.string.wrapped_rhythm_basis_time else R.string.wrapped_rhythm_basis_plays),
            style = LirixMobileTypography.bodySmall, color = colors.textPrimary)
    }
}

/** Screen card around [WrappedRhythmPanel]. */
@Composable
internal fun WrappedRhythmCard(rhythm: ListeningRhythm, progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.cardCornerRadius)
    Column(
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceCard)
            .border(1.dp, colors.borderSubtle, shape).padding(16.dp).testTag("wrapped-rhythm-card")
    ) {
        WrappedKicker(stringResource(R.string.wrapped_rhythm_title))
        Spacer(Modifier.height(14.dp))
        WrappedRhythmPanel(rhythm, progress, clockSize = 158.dp)
    }
}
