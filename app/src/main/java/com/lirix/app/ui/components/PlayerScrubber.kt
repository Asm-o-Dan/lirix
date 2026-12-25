package com.lirix.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.ui.formatPlayerTime
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.theme.LirixThemeTokens

/** How often the position moves: 4 times a second is below one pixel per step on a normal song. */
internal const val SCRUBBER_INTERVAL_MS = 250L

private val ScrubberHeight = 50.dp
private val GrooveCenter = 18.dp
private val TimeLineHeight = 16.sp

/**
 * The recessed groove of the approved mockup with a light round knob and the times underneath.
 *
 * While a finger is down the knob follows it locally and the target time is shown; the player seeks
 * once, on release, instead of on every pixel. The whole band, times included, is the touch target.
 */
@Composable
internal fun PlayerScrubber(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val haptic = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val seekable = durationMs > 0L
    val currentOnSeek by rememberUpdatedState(onSeek)
    var dragFraction by remember(durationMs) { mutableStateOf<Float?>(null) }
    val grip = animateFloatAsState(if (dragFraction != null) 1f else 0f, tween(140, easing = MatteEasing), label = "ScrubberGrip")

    val position = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
    val fraction = dragFraction ?: if (seekable) position.toFloat() / durationMs else 0f
    val shownMs = if (seekable) (fraction * durationMs).toLong() else positionMs.coerceAtLeast(0L)

    Box(
        modifier
            .fillMaxWidth()
            // Large system text grows downwards and never climbs onto the groove.
            .height(maxOf(ScrubberHeight, GrooveCenter + 14.dp + with(LocalDensity.current) { TimeLineHeight.toDp() }))
            .testTag("player-scrubber")
            .playbackSeekSemantics(position, durationMs, onSeek)
            .pointerInput(durationMs, rtl) {
                if (durationMs <= 0L) return@pointerInput
                fun fractionAt(x: Float): Float {
                    val raw = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    return if (rtl) 1f - raw else raw
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    dragFraction = fractionAt(down.position.x)
                    var released = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            dragFraction = fractionAt(change.position.x)
                            change.consume()
                            if (!change.pressed) { released = true; break }
                        }
                    } finally {
                        val target = dragFraction
                        if (released && target != null) currentOnSeek((target * durationMs).toLong())
                        dragFraction = null
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawGroove(colors, if (rtl) 1f - fraction else fraction, rtl, seekable, grip.value)
        }
        Row(
            // The control itself already announces both times.
            Modifier.fillMaxWidth().align(Alignment.BottomCenter).clearAndSetSemantics {},
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp, lineHeight = TimeLineHeight)
            Text(formatPlayerTime(shownMs), style = style,
                color = if (dragFraction != null) colors.accentPrimary else colors.textMuted)
            Text(if (seekable) formatPlayerTime(durationMs) else "–:––", style = style, color = colors.textMuted)
        }
    }
}

private fun DrawScope.drawGroove(colors: LirixColors, knobFraction: Float, rtl: Boolean, seekable: Boolean, grip: Float) {
    val grooveHeight = 7.dp.toPx()
    val centerY = GrooveCenter.toPx()
    val top = centerY - grooveHeight / 2f
    val corner = CornerRadius(grooveHeight / 2f)
    drawRoundRect(colors.recessedSurface, Offset(0f, top), Size(size.width, grooveHeight), corner)
    drawRoundRect(
        Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = if (colors.isDark) 0.55f else 0.14f), Color.Transparent),
            startY = top, endY = top + grooveHeight * 0.7f
        ),
        Offset(0f, top), Size(size.width, grooveHeight), corner
    )
    drawLine(
        Color.White.copy(alpha = if (colors.isDark) 0.07f else 0.8f),
        Offset(corner.x, top + grooveHeight + 0.5.dp.toPx()),
        Offset(size.width - corner.x, top + grooveHeight + 0.5.dp.toPx()),
        1.dp.toPx()
    )
    if (!seekable) return
    val radius = 9.5.dp.toPx() * (1f + 0.22f * grip)
    // The knob stays fully inside the band at both ends.
    val center = Offset((knobFraction * size.width).coerceIn(radius, (size.width - radius).coerceAtLeast(radius)), centerY)
    if (rtl) drawRoundRect(colors.accentPrimary, Offset(center.x, top), Size(size.width - center.x, grooveHeight), corner)
    else drawRoundRect(colors.accentPrimary, Offset(0f, top), Size(center.x, grooveHeight), corner)
    val shadow = center + Offset(0f, 2.dp.toPx())
    drawCircle(
        Brush.radialGradient(
            0.55f to Color.Black.copy(alpha = if (colors.isDark) 0.5f else 0.3f),
            1f to Color.Transparent,
            center = shadow, radius = radius * 1.5f
        ),
        radius * 1.5f, shadow
    )
    drawCircle(colors.textPrimary, radius, center)
    drawCircle(
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
            startY = center.y - radius, endY = center.y
        ),
        radius, center, alpha = if (colors.isDark) 1f else 0.35f
    )
}
