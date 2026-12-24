package com.lirix.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.ingestion.SyncOffsetStore
import com.lirix.app.ui.NowPlayingMode
import com.lirix.app.ui.theme.FontFeature
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val QUICK_TIMING_STEP_MS = 200L
private const val FONT_MIN = 0.8f
private const val FONT_MAX = 1.5f
private const val FONT_STEP = 0.1f
private const val TRANSPOSE_MIN = -11
private const val TRANSPOSE_MAX = 11

/** 132 px of the mockup's 302 px wide screen. */
private val QuickSlotWidth = 160.dp

/**
 * Zero-shift (CLS = 0) matte 3D thumb-zone quick bar for [NowPlayingPortraitDeck].
 * Two recessed slots of one fixed width at the edges, as in the approved mockup; reset lives in
 * the center label swap so +/- buttons never shift under the user's thumb.
 */
@Composable
internal fun PlayerQuickControlsBar(
    selectedMode: NowPlayingMode,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    hasSyncedLyrics: Boolean,
    syncOffsetMs: Long,
    onSyncOffsetChange: (Long) -> Unit,
    onResetSyncOffset: () -> Unit,
    transposeSemitones: Int,
    onTransposeChange: (Int) -> Unit,
    translationShown: Boolean,
    onToggleTranslation: () -> Unit,
    onOpenTranslations: () -> Unit,
    notesDirty: Boolean,
    onSaveNotes: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val delayMs = lyricsDelayMs(syncOffsetMs)
    val fontPct = (fontScale * 100f).roundToInt()
    val fontModified = abs(fontScale - 1.0f) >= 0.04f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val slot = Modifier.weight(1f, fill = false).widthIn(max = QuickSlotWidth).fillMaxWidth()
            // Left fixed slot: Font Scale (always accessible in 1 tap)
            FixedStepperSlot(
                modifier = slot,
                leftLabel = "A−",
                rightLabel = "A+",
                leftEnabled = fontScale > FONT_MIN + 0.01f,
                rightEnabled = fontScale < FONT_MAX - 0.01f,
                leftCd = stringResource(R.string.text_size_decrease),
                rightCd = stringResource(R.string.text_size_increase),
                topLabel = stringResource(if (fontModified) R.string.player_quick_reset else R.string.player_quick_font),
                valueLabel = "$fontPct%",
                modified = fontModified,
                resetCd = stringResource(R.string.player_quick_reset_font_cd),
                onLeftStep = { onFontScaleChange((((fontScale - FONT_STEP) * 10f).roundToInt() / 10f).coerceIn(FONT_MIN, FONT_MAX)) },
                onRightStep = { onFontScaleChange((((fontScale + FONT_STEP) * 10f).roundToInt() / 10f).coerceIn(FONT_MIN, FONT_MAX)) },
                onReset = { onFontScaleChange(1.0f) }
            )

            Spacer(Modifier.width(8.dp))

            // Right fixed slot: mode-relevant quick control (same exact width & height -> CLS = 0)
            when (selectedMode) {
                NowPlayingMode.KARAOKE -> {
                    val delayModified = delayMs != 0L
                    val secText = stringResource(R.string.player_quick_seconds, formatSecondsSigned(delayMs))
                    val currentOffset by rememberUpdatedState(syncOffsetMs)
                    FixedStepperSlot(
                        modifier = slot
                            .then(if (delayModified) Modifier.testTag("player-sync-offset-indicator") else Modifier),
                        leftLabel = "−",
                        rightLabel = "+",
                        leftEnabled = hasSyncedLyrics && delayMs > SyncOffsetStore.MIN_OFFSET_MS,
                        rightEnabled = hasSyncedLyrics && delayMs < SyncOffsetStore.MAX_OFFSET_MS,
                        leftCd = stringResource(R.string.timing_lyrics_earlier, QUICK_TIMING_STEP_MS.toInt()),
                        rightCd = stringResource(R.string.timing_lyrics_later, QUICK_TIMING_STEP_MS.toInt()),
                        topLabel = stringResource(if (delayModified) R.string.player_quick_reset else R.string.player_quick_shift),
                        valueLabel = secText,
                        modified = delayModified,
                        resetCd = stringResource(R.string.player_quick_reset_shift_cd),
                        repeatable = true,
                        onLeftStep = {
                            if (hasSyncedLyrics) {
                                onSyncOffsetChange(offsetForLyricsDelay(lyricsDelayMs(currentOffset) - QUICK_TIMING_STEP_MS))
                            }
                        },
                        onRightStep = {
                            if (hasSyncedLyrics) {
                                onSyncOffsetChange(offsetForLyricsDelay(lyricsDelayMs(currentOffset) + QUICK_TIMING_STEP_MS))
                            }
                        },
                        onReset = onResetSyncOffset
                    )
                }

                NowPlayingMode.CHORDS -> {
                    val toneModified = transposeSemitones != 0
                    val toneValue = if (transposeSemitones > 0) "+$transposeSemitones" else "$transposeSemitones"
                    FixedStepperSlot(
                        modifier = slot,
                        leftLabel = "−",
                        rightLabel = "+",
                        leftEnabled = transposeSemitones > TRANSPOSE_MIN,
                        rightEnabled = transposeSemitones < TRANSPOSE_MAX,
                        leftCd = stringResource(R.string.player_quick_tone_down_cd),
                        rightCd = stringResource(R.string.player_quick_tone_up_cd),
                        topLabel = stringResource(if (toneModified) R.string.player_quick_reset else R.string.player_quick_tone),
                        valueLabel = toneValue,
                        modified = toneModified,
                        resetCd = stringResource(R.string.player_quick_reset_tone_cd),
                        onLeftStep = { onTransposeChange((transposeSemitones - 1).coerceIn(TRANSPOSE_MIN, TRANSPOSE_MAX)) },
                        onRightStep = { onTransposeChange((transposeSemitones + 1).coerceIn(TRANSPOSE_MIN, TRANSPOSE_MAX)) },
                        onReset = { onTransposeChange(0) }
                    )
                }

                NowPlayingMode.LYRICS -> FixedActionSlot(
                    label = stringResource(if (translationShown) R.string.player_quick_translation_on else R.string.player_quick_translation_off),
                    onClick = onToggleTranslation,
                    onLongClick = onOpenTranslations,
                    onLongClickLabel = stringResource(R.string.menu_translations),
                    modifier = slot
                )

                NowPlayingMode.NOTES -> FixedActionSlot(
                    label = stringResource(R.string.player_quick_save_notes),
                    onClick = onSaveNotes,
                    enabled = notesDirty,
                    modifier = slot
                )
            }
        }

        // Fixed-height direction hint line for karaoke shift so the scrubber never jumps vertically.
        val hintText = if (selectedMode == NowPlayingMode.KARAOKE && delayMs != 0L) {
            val absSec = formatSecondsUnsigned(abs(delayMs))
            if (delayMs < 0L) stringResource(R.string.player_shift_earlier_hint, absSec)
            else stringResource(R.string.player_shift_later_hint, absSec)
        } else {
            ""
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .padding(end = 4.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            if (hintText.isNotEmpty()) {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = colors.accentPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FixedStepperSlot(
    modifier: Modifier,
    leftLabel: String,
    rightLabel: String,
    leftEnabled: Boolean,
    rightEnabled: Boolean,
    leftCd: String,
    rightCd: String,
    topLabel: String,
    valueLabel: String,
    modified: Boolean,
    resetCd: String,
    repeatable: Boolean = false,
    onLeftStep: () -> Unit,
    onRightStep: () -> Unit,
    onReset: () -> Unit
) {
    val colors = LirixThemeTokens.colors
    val slotShape = remember { RoundedCornerShape(13.dp) }

    Row(
        modifier = modifier
            .height(48.dp)
            .matteRecessed(colors, slotShape),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        StepperKey(
            label = leftLabel,
            contentDesc = leftCd,
            enabled = leftEnabled,
            repeatable = repeatable,
            onStep = onLeftStep
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(vertical = 4.dp)
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (modified) {
                        Modifier.clickable(role = Role.Button, onClickLabel = resetCd, onClick = onReset)
                    } else {
                        Modifier
                    }
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = topLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    fontWeight = if (modified) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (modified) colors.accentPrimary else colors.textMuted,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = FontFeature.tabularFigures()
                ),
                color = if (modified) colors.accentPrimary else colors.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }

        StepperKey(
            label = rightLabel,
            contentDesc = rightCd,
            enabled = rightEnabled,
            repeatable = repeatable,
            onStep = onRightStep
        )
    }
}

@Composable
private fun StepperKey(
    label: String,
    contentDesc: String,
    enabled: Boolean,
    repeatable: Boolean,
    onStep: () -> Unit
) {
    val colors = LirixThemeTokens.colors
    val haptic = LocalHapticFeedback.current
    val step by rememberUpdatedState(onStep)
    val isEnabled by rememberUpdatedState(enabled)
    val keyShape = remember { RoundedCornerShape(10.dp) }
    var held by remember { mutableStateOf(false) }
    val press = animateFloatAsState(if (held) 1f else 0f, tween(110, easing = MatteEasing), label = "StepperPress")

    // The whole 48 dp square answers; the raised cap inside is 40 dp.
    Box(
        modifier = Modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = contentDesc
                if (enabled) onClick { step(); true } else disabled()
            }
            .pointerInput(repeatable) {
                detectTapGestures(
                    onPress = {
                        if (!isEnabled) return@detectTapGestures
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        held = true
                        try {
                            step()
                            if (repeatable) coroutineScope {
                                val repeating = launch {
                                    delay(380)
                                    while (isEnabled) {
                                        step()
                                        delay(110)
                                    }
                                }
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    repeating.cancel()
                                }
                            } else tryAwaitRelease()
                        } finally {
                            held = false
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(40.dp)
                .graphicsLayer {
                    val scale = 1f - 0.08f * press.value
                    scaleX = scale
                    scaleY = scale
                }
                .matteRaised(colors, keyShape, if (enabled) 3.dp else 0.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FixedActionSlot(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null
) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(13.dp) }
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .mattePress(source, pressedScale = 0.97f)
            .matteRaised(colors, shape, if (enabled) 4.dp else 0.dp)
            .clip(shape)
            .combinedClickable(
                interactionSource = source, indication = LocalIndication.current, enabled = enabled,
                role = Role.Button, onLongClickLabel = onLongClickLabel, onLongClick = onLongClick, onClick = onClick
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatSecondsSigned(delayMs: Long): String {
    val sec = delayMs / 1000.0
    val formatted = String.format(java.util.Locale.US, "%.1f", abs(sec))
    return when {
        delayMs > 0L -> "+$formatted"
        delayMs < 0L -> "−$formatted"
        else -> "0.0"
    }
}

private fun formatSecondsUnsigned(absDelayMs: Long): String =
    String.format(java.util.Locale.US, "%.1f", absDelayMs / 1000.0)
