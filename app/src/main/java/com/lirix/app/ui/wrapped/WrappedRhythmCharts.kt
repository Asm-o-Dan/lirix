package com.lirix.app.ui.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.analytics.TimeOfDaySlot
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily

/**
 * 24-hour dial: four quarter wedges (night at the top, clockwise) whose reach is the slot's share
 * relative to the dominant slot. The dominant slot is drawn in the primary accent.
 */
@Composable
internal fun TimeOfDayDial(rhythm: ListeningRhythm, progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val slotLabels = TimeOfDaySlot.entries.associateWith { it.label() }
    val description = rhythm.slots.map { (slot, share) ->
        stringResource(R.string.wrapped_rhythm_slot_cd, slotLabels.getValue(slot), percentOf(share))
    }.joinToString(", ")
    val maxShare = rhythm.slots.maxOf { it.second }.coerceAtLeast(0.0001f)
    val track = colors.textPrimary.copy(alpha = 0.10f)
    val ring = colors.textPrimary.copy(alpha = 0.22f)
    Box(modifier.aspectRatio(1f).clearAndSetSemantics { contentDescription = description; testTag = "wrapped-rhythm-dial" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val grow = progress().coerceIn(0f, 1f)
            val outer = size.minDimension / 2f
            val inner = outer * 0.34f
            val center = Offset(size.width / 2f, size.height / 2f)
            rhythm.slots.forEachIndexed { index, (slot, share) ->
                val start = -90f + index * 90f + 3f
                val reach = inner + (outer - inner) * (share / maxShare) * grow
                // Background wedge shows the full possible reach.
                drawArc(track, start, 84f, useCenter = true, topLeft = center - Offset(outer, outer), size = Size(outer * 2, outer * 2))
                val color = if (slot == rhythm.dominantSlot) colors.accentPrimary else colors.accentSecondary.copy(alpha = 0.55f)
                drawArc(color, start, 84f, useCenter = true, topLeft = center - Offset(reach, reach), size = Size(reach * 2, reach * 2))
            }
            drawCircle(colors.appBackground.copy(alpha = 0.92f), inner * 0.92f, center)
            drawCircle(ring, outer, center, style = Stroke(width = 1.dp.toPx()))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 120.dp)) {
            Text(
                text = "${percentOf(rhythm.slots.first { it.first == rhythm.dominantSlot }.second)}%",
                style = LirixMobileTypography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary, maxLines = 1
            )
            Text(
                text = slotLabels.getValue(rhythm.dominantSlot),
                style = LirixMobileTypography.labelSmall, color = colors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
            )
        }
    }
}

/** Legend rows for the dial: colour key, slot, hours and share. */
@Composable
internal fun TimeOfDayLegend(rhythm: ListeningRhythm, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rhythm.slots.forEach { (slot, share) ->
            val dominant = slot == rhythm.dominantSlot
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (dominant) colors.accentPrimary else colors.accentSecondary.copy(alpha = 0.55f)))
                Text(
                    "${slot.label()} · ${slot.hours()}",
                    style = LirixMobileTypography.bodySmall.copy(fontWeight = if (dominant) FontWeight.SemiBold else FontWeight.Normal),
                    color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                Text("${percentOf(share)}%", style = LirixMobileTypography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary)
            }
        }
    }
}

/** Monday..Sunday bars; the busiest day is highlighted. Hidden when there is no weekly data. */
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
    Column(modifier.clearAndSetSemantics { contentDescription = description; testTag = "wrapped-rhythm-week" }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val grow = progress().coerceIn(0f, 1f)
            val slot = size.width / 7f
            val barWidth = slot * 0.56f
            val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
            rhythm.dayLevels.forEachIndexed { index, level ->
                val left = slot * index + (slot - barWidth) / 2f
                drawRoundRect(colors.textPrimary.copy(alpha = 0.10f), Offset(left, 0f), Size(barWidth, size.height), radius)
                val height = (size.height * level * grow).coerceAtLeast(if (level > 0f) barWidth else 0f).coerceAtMost(size.height)
                if (height > 0f) {
                    val color = if (index == peak) colors.accentPrimary else colors.accentSecondary.copy(alpha = 0.6f)
                    drawRoundRect(color, Offset(left, size.height - height), Size(barWidth, height), radius)
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                Text(
                    label, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Clip,
                    style = LirixMobileTypography.labelSmall.copy(fontWeight = if (index == peak) FontWeight.Bold else FontWeight.Normal),
                    color = colors.textPrimary
                )
            }
        }
    }
}

/** Screen card: dominant time of day, the dial with its legend and the weekly bars. */
@Composable
internal fun WrappedRhythmCard(rhythm: ListeningRhythm, progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(colors.cardCornerRadius)
    Column(
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceCard)
            .border(1.dp, colors.borderSubtle, shape).padding(16.dp).testTag("wrapped-rhythm-card"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(stringResource(R.string.wrapped_rhythm_title), style = LirixMobileTypography.labelLarge, color = colors.textSecondary,
            modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.wrapped_rhythm_peak_slot, rhythm.dominantSlot.label()),
            style = LirixMobileTypography.titleLarge.copy(fontFamily = LiterataFontFamily), color = colors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            TimeOfDayDial(rhythm, progress, Modifier.weight(1f).widthIn(max = 180.dp))
            TimeOfDayLegend(rhythm, Modifier.weight(1.2f))
        }
        if (rhythm.dayLevels.isNotEmpty()) {
            WeeklyBars(rhythm, progress)
            rhythm.peakDayIndex?.let {
                Text(stringResource(R.string.wrapped_rhythm_peak_day, weekdayLabel(it, full = true)), style = LirixMobileTypography.bodyMedium, color = colors.textPrimary)
            }
            Text(stringResource(if (rhythm.daysByDuration) R.string.wrapped_rhythm_basis_time else R.string.wrapped_rhythm_basis_plays),
                style = LirixMobileTypography.bodySmall, color = colors.textSecondary)
        }
    }
}
