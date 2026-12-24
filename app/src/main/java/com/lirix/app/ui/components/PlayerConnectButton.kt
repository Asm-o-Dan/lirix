package com.lirix.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.lirix.app.R
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.roundToInt

/** Gap between Prev · Play · Next while only they are left (Focus Mode). */
private val FocusGap = 26.dp

@Composable
private fun TransportKey(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    strong: Boolean = false,
    highlighted: Boolean = false,
    iconSize: Dp = 22.dp
) {
    val colors = LirixThemeTokens.colors
    MatteKey(onClick = onClick, enabled = enabled) {
        Icon(
            icon,
            description,
            tint = when {
                !enabled -> colors.textMuted
                highlighted -> colors.accentPrimary
                strong -> colors.textPrimary
                else -> colors.textSecondary
            },
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Tactile transport row of the approved mockup: Connect · Prev · Play/Pause · Next · Share spread
 * over the full width. In Focus Mode the two side keys fade away and the other three glide together.
 * It is one layout for both states, so nothing is recreated and only placement is animated.
 */
@Composable
fun PlayerTransportRow(
    isPlaying: Boolean, connected: Boolean,
    onConnect: () -> Unit, onPrevious: () -> Unit, onTogglePlayback: () -> Unit,
    onNext: () -> Unit, onShare: () -> Unit,
    canPrevious: Boolean = true, canNext: Boolean = true,
    focusMode: Boolean = false,
    reducedMotion: Boolean = false
) {
    val focus = animateFloatAsState(
        if (focusMode) 1f else 0f,
        tween(if (reducedMotion) 0 else 240, easing = MatteEasing),
        label = "TransportFocus"
    )
    Layout(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("player-transport"),
        content = {
            TransportKey(LirixIcons.Computer, stringResource(R.string.player_connect_device), onConnect,
                enabled = !focusMode, highlighted = connected, iconSize = 19.dp)
            TransportKey(LirixIcons.Previous, stringResource(R.string.action_previous), onPrevious, canPrevious, strong = true)
            MattePlayDisc(isPlaying, onTogglePlayback)
            TransportKey(LirixIcons.Next, stringResource(R.string.action_next), onNext, canNext, strong = true)
            TransportKey(LirixIcons.Share, stringResource(R.string.action_share_card), onShare,
                enabled = !focusMode, iconSize = 19.dp)
        }
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val keys = measurables.map { it.measure(loose) }
        val width = constraints.maxWidth
        val height = keys.maxOf { it.height }
        val spread = (width - keys.sumOf { it.width }).coerceAtLeast(0) / (keys.size - 1).toFloat()
        val focusGap = FocusGap.toPx()
        val focusWidth = keys[1].width + keys[2].width + keys[3].width + focusGap * 2
        layout(width, height) {
            val progress = focus.value
            var spreadX = 0f
            var focusX = (width - focusWidth) / 2f
            keys.forEachIndexed { index, key ->
                val side = index == 0 || index == keys.lastIndex
                val y = (height - key.height) / 2
                if (side) {
                    // Not placed at all once gone: no touch target and nothing for TalkBack.
                    if (progress < 1f) key.placeRelativeWithLayer(spreadX.roundToInt(), y) {
                        alpha = (1f - progress * 1.4f).coerceIn(0f, 1f)
                        scaleX = lerp(1f, 0.75f, progress)
                        scaleY = scaleX
                    }
                } else {
                    key.placeRelative(lerp(spreadX, focusX, progress).roundToInt(), y)
                    focusX += key.width + focusGap
                }
                spreadX += key.width + spread
            }
        }
    }
}
