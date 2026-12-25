package com.lirix.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lirix.app.feature.lyrics.KaraokeLine
import com.lirix.app.feature.lyrics.nextWordChangeMs
import com.lirix.app.feature.lyrics.sungChars
import kotlinx.coroutines.delay

/** What is sung of one line. The state is read while drawing only: a moving word never recomposes or measures. */
@Stable
class WordFill internal constructor(internal val textLength: Int, internal val restAlpha: () -> Float) {
    /** Letters already sung, a fraction is a part of the next letter. */
    var sung by mutableFloatStateOf(textLength.toFloat())
        internal set
    internal var layout by mutableStateOf<TextLayoutResult?>(null)

    fun onTextLayout(result: TextLayoutResult) { layout = result }
}

/**
 * Follows [positionMs] while [active]: every frame during a word, asleep between words, while paused
 * and in the background. An inactive line is whole. [restAlpha] is the opacity of the part not sung yet.
 */
@Composable
internal fun rememberWordFill(
    line: KaraokeLine,
    active: Boolean,
    positionMs: () -> Long,
    isPlaying: Boolean,
    wholeWords: Boolean,
    restAlpha: () -> Float
): WordFill {
    val currentRestAlpha by rememberUpdatedState(restAlpha)
    val fill = remember(line) {
        WordFill(line.text.length) { currentRestAlpha() }.apply { if (active) sung = line.sungChars(positionMs(), wholeWords) }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(fill, active, positionMs, isPlaying, wholeWords, lifecycle) {
        if (!active) {
            fill.sung = line.text.length.toFloat()
            return@LaunchedEffect
        }
        fill.sung = line.sungChars(positionMs(), wholeWords)
        if (!isPlaying) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val position = positionMs()
                fill.sung = line.sungChars(position, wholeWords)
                val next = line.nextWordChangeMs(position, wholeWords) ?: break
                // Short naps instead of one exact sleep: the song may be played faster or slower.
                if (next > position) delay((next - position).coerceIn(1L, 100L)) else withFrameNanos { }
            }
        }
    }
    return fill
}

/** Draws the text dimmed and its sung part at full strength over it. */
internal fun Modifier.wordFill(fill: WordFill, color: Color): Modifier = drawWithContent {
    val layout = fill.layout
    val sung = fill.sung
    if (layout == null || sung >= fill.textLength || layout.layoutInput.text.length != fill.textLength) {
        drawContent()
        return@drawWithContent
    }
    drawText(layout, color.copy(alpha = color.alpha * fill.restAlpha()))
    if (sung > 0f) clipPath(sungPath(layout, sung)) { drawText(layout, color) }
}

private fun sungPath(layout: TextLayoutResult, sung: Float): Path {
    val whole = sung.toInt()
    val path = if (whole > 0) layout.getPathForRange(0, whole) else Path()
    val part = sung - whole
    if (part > 0f) {
        val box = layout.getBoundingBox(whole)
        val width = box.width * part
        path.addRect(
            if (layout.getBidiRunDirection(whole) == ResolvedTextDirection.Rtl) Rect(box.right - width, box.top, box.right, box.bottom)
            else Rect(box.left, box.top, box.left + width, box.bottom)
        )
    }
    return path
}
