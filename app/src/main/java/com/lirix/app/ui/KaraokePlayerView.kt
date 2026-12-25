package com.lirix.app.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.KaraokeLine
import com.lirix.app.feature.lyrics.romanization.ReadingResult
import com.lirix.app.feature.lyrics.romanization.RomanizationDisplayMode
import com.lirix.app.ui.components.MatteEasing
import com.lirix.app.ui.components.RomanizedKaraokeLine
import com.lirix.app.ui.components.fadingEdges
import com.lirix.app.ui.components.karaokeActiveLineIndex
import com.lirix.app.ui.components.karaokeOccurrenceKey
import com.lirix.app.ui.components.rememberWordFill
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where the active line rests, as a share of the lyrics area. */
private const val ACTIVE_LINE_ANCHOR = 0.34f

/** After the reader scrolls by hand the lines stay put this long before following the song again. */
private const val MANUAL_SCROLL_HOLD_MS = 2_500L

/** Sizes of a neighbouring and of a distant line relative to the active one (mockup: 16 px / 19 px, .98, .95). */
private const val NEAR_SCALE = 0.83f
private const val FAR_SCALE = 0.8f

/**
 * Karaoke lines of the approved mockup (SPEC-UI-MOBILE-2.0).
 *
 * - The active line rests at about a third of the height, with an accent bar along its whole block.
 * - Every line is measured once at the active size; the others are scaled and dimmed while drawing.
 *   Wrapping and height therefore never change when the active line moves on, so nothing jumps.
 * - A saved translation of the active line unfolds under it ([translations], one entry per line).
 * - When the LRC has word times, the active line fills with light word by word ([wordPositionMs]).
 * - Long-press seeks (blocked if [canSeek] is false), double-tap toggles Focus Mode.
 */
@Composable
fun HighFidelityKaraokePlayer(
    lrcText: String?,
    plainText: String?,
    playbackPositionMs: Long,
    isPlaying: Boolean,
    onSeekTo: (Long) -> Unit,
    onStartTapSync: (() -> Unit)? = null,
    fontScale: Float = 1.0f,
    isLandscape: Boolean = false,
    canSeek: Boolean = true,
    isReducedMotion: Boolean = false,
    romanizationMode: RomanizationDisplayMode = RomanizationDisplayMode.ORIGINAL_ONLY,
    readingResults: Map<String, ReadingResult> = emptyMap(),
    onDoubleTap: (() -> Unit)? = null,
    translations: List<String?> = emptyList(),
    /** The exact song position, read on every frame a word is sung; null lights the active line as a whole. */
    wordPositionMs: (() -> Long)? = null,
    modifier: Modifier = Modifier
) {
    val lines = remember(lrcText) {
        if (!lrcText.isNullOrBlank()) parseLrcLinesStrict(lrcText) else emptyList()
    }

    if (lines.isEmpty()) {
        if (!plainText.isNullOrBlank()) {
            PlainLyricsReadingView(
                lyricsText = plainText,
                onStartTapSync = onStartTapSync,
                fontScale = fontScale,
                romanizationMode = romanizationMode,
                readingResults = readingResults,
                modifier = modifier
            )
        }
        return
    }

    val times = remember(lines) { lines.map { it.timestampMs } }
    val activeIndex = remember(times, playbackPositionMs) { karaokeActiveLineIndex(times, playbackPositionMs) }
    val shownTranslations = translations.takeIf { it.size == lines.size }.orEmpty()

    val listState = rememberLazyListState()
    val following = rememberFollowsPlayback(listState, isPlaying)
    var positioned by remember(lines) { mutableStateOf(false) }
    LaunchedEffect(activeIndex, following.value, lines) {
        if (!following.value) return@LaunchedEffect
        val target = activeIndex.coerceAtLeast(0)
        if (isReducedMotion || !positioned) {
            listState.scrollToItem(target)
            positioned = true
        } else {
            listState.glideTo(target)
        }
    }

    val density = LocalDensity.current
    val anchor = remember(density) { AnchorPadding(density) }
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            // The paddings follow the height in the layout phase: Focus Mode animates without recomposition.
            .layout { measurable, constraints ->
                anchor.heightPx = constraints.maxHeight
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .fadingEdges(top = 0.1f, bottom = 0.1f)
            .testTag("karaoke-lines"),
        contentPadding = anchor,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(lines, key = { index, line -> karaokeOccurrenceKey(index, line.timestampMs) }) { index, line ->
            KaraokeRow(
                line = line,
                wordPositionMs = wordPositionMs,
                isPlaying = isPlaying,
                translation = shownTranslations.getOrNull(index),
                distance = abs(index - activeIndex).coerceAtMost(2),
                fontSize = (if (isLandscape) 27f else 23f) * fontScale,
                canSeek = canSeek,
                reducedMotion = isReducedMotion,
                romanizationMode = romanizationMode,
                reading = readingResults[line.text],
                onSeekTo = onSeekTo,
                onDoubleTap = onDoubleTap
            )
        }
    }
}

@Composable
private fun KaraokeRow(
    line: KaraokeLine,
    wordPositionMs: (() -> Long)?,
    isPlaying: Boolean,
    translation: String?,
    /** 0 — active, 1 — next to it, 2 — anything further. */
    distance: Int,
    fontSize: Float,
    canSeek: Boolean,
    reducedMotion: Boolean,
    romanizationMode: RomanizationDisplayMode,
    reading: ReadingResult?,
    onSeekTo: (Long) -> Unit,
    onDoubleTap: (() -> Unit)?
) {
    val text = line.text
    val timestampMs = line.timestampMs
    val tokens = LirixThemeTokens.colors
    val haptic = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnSeekTo by rememberUpdatedState(onSeekTo)
    val depth = animateFloatAsState(
        targetValue = distance.toFloat(),
        animationSpec = tween(if (reducedMotion) 0 else 240, easing = MatteEasing),
        label = "KaraokeDepth"
    )
    val nearAlpha = if (tokens.isDark) 0.66f else 0.72f
    val farAlpha = if (tokens.isDark) 0.5f else 0.58f
    val seekLabel = stringResource(R.string.karaoke_seek_to_line)
    val fill = if (wordPositionMs != null && line.words.isNotEmpty()) {
        rememberWordFill(line, distance == 0, wordPositionMs, isPlaying, wholeWords = reducedMotion) {
            // A line that is not sung yet is dimmed by its layer; the rest of the active one takes over that dimming.
            lerp(farAlpha, 1f, depth.value.coerceIn(0f, 1f))
        }
    } else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                if (canSeek) onLongClick(seekLabel) { currentOnSeekTo(timestampMs); true }
            }
            .pointerInput(timestampMs, canSeek) {
                detectTapGestures(
                    // The row consumes touches, so the deck's own double-tap never sees them.
                    onDoubleTap = {
                        currentOnDoubleTap?.let { toggle ->
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            toggle()
                        }
                    },
                    onLongPress = {
                        if (canSeek) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnSeekTo(timestampMs)
                        }
                    }
                )
            }
            .drawBehind {
                val active = (1f - depth.value).coerceIn(0f, 1f)
                if (active <= 0f) return@drawBehind
                val width = 3.dp.toPx()
                val inset = 4.dp.toPx()
                val full = (size.height - inset * 2).coerceAtLeast(0f)
                val height = full * lerp(0.25f, 1f, active)
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                drawRoundRect(
                    tokens.accentPrimary, Offset(x, (size.height - height) / 2f), Size(width, height),
                    CornerRadius(width / 2f), alpha = active
                )
            }
            .padding(start = 14.dp, top = 2.dp, bottom = 2.dp)
            .graphicsLayer {
                val d = depth.value
                val scale = if (d <= 1f) lerp(1f, NEAR_SCALE, d) else lerp(NEAR_SCALE, FAR_SCALE, d - 1f)
                scaleX = scale
                scaleY = scale
                alpha = if (d <= 1f) lerp(1f, nearAlpha, d) else lerp(nearAlpha, farAlpha, d - 1f)
                transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
                // Nothing overlaps inside a line, so it does not need its own offscreen buffer.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
    ) {
        RomanizedKaraokeLine(
            originalText = text,
            reading = reading,
            displayMode = romanizationMode,
            fontFamily = LiterataFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * 1.28f).sp,
            textColor = tokens.textPrimary,
            rubyColor = tokens.accentPrimary.copy(alpha = 0.9f),
            fill = fill
        )
        if (translation != null) ActiveTranslation(translation, fontSize, depth)
    }
}

/** Unfolds under the active line; the height is animated in the layout phase only. */
@Composable
private fun ActiveTranslation(text: String, lyricFontSize: Float, depth: State<Float>) {
    val present by remember(depth) { derivedStateOf { depth.value < 0.999f } }
    if (!present) return
    Box(
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val shown = (1f - depth.value).coerceIn(0f, 1f)
            layout(placeable.width, (placeable.height * shown).roundToInt()) {
                placeable.placeWithLayer(0, 0) { alpha = shown }
            }
        }
    ) {
        Text(
            text = text,
            fontFamily = GolosTextFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (lyricFontSize * 0.61f).sp,
            lineHeight = (lyricFontSize * 0.83f).sp,
            color = LirixThemeTokens.colors.textSecondary,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/** False while the reader browses the lines by hand, and for a moment after. */
@Composable
private fun rememberFollowsPlayback(state: LazyListState, isPlaying: Boolean): State<Boolean> {
    val follows = remember(state) { mutableStateOf(true) }
    LaunchedEffect(state) {
        state.interactionSource.interactions.collectLatest { interaction ->
            when (interaction) {
                is DragInteraction.Start -> follows.value = false
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    delay(MANUAL_SCROLL_HOLD_MS)
                    follows.value = true
                }
            }
        }
    }
    // Pressing Play is a clear wish to see the current line.
    LaunchedEffect(isPlaying) { if (isPlaying) follows.value = true }
    return follows
}

/**
 * Glides [index] to the anchor. The distance is re-read on every frame, so lines above that change
 * height on the way (the previous translation folds) cannot push the target off its place.
 */
private suspend fun LazyListState.glideTo(index: Int) {
    fun offset(): Int? = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset
    if (offset() == null) scrollToItem((index - 1).coerceAtLeast(0))
    val start = offset() ?: run { scrollToItem(index); return }
    scroll {
        animate(1f, 0f, animationSpec = tween(420, easing = MatteEasing)) { left, _ ->
            offset()?.let { scrollBy(it - start * left) }
        }
        offset()?.let { scrollBy(it.toFloat()) }
    }
}

/** Content paddings as a share of the list height, readable in the layout phase. */
@Stable
private class AnchorPadding(private val density: Density) : PaddingValues {
    var heightPx by mutableIntStateOf(0)
    private fun share(fraction: Float): Dp = with(density) { (heightPx * fraction).toDp() }
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 0.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 0.dp
    override fun calculateTopPadding(): Dp = share(ACTIVE_LINE_ANCHOR)
    // The last line can still reach the anchor.
    override fun calculateBottomPadding(): Dp = share(1f - ACTIVE_LINE_ANCHOR)
}
