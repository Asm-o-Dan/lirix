package com.lirix.app.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.KaraokeLine
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * The song that stays with the reader in every hub tab: cover, «Title · Artist», the line being
 * sung, Play and a thin progress line. A tap or a pull up opens the player. Without timed lyrics
 * the second line is the artist.
 */
@Composable
internal fun MiniPlayer(
    title: String,
    artist: String,
    artUri: String?,
    isPlaying: Boolean,
    clock: PlaybackUiClock,
    durationMs: Long,
    lines: List<KaraokeLine>,
    onOpen: () -> Unit,
    onTogglePlayback: () -> Unit,
    modifier: Modifier = Modifier,
    coverModifier: Modifier = Modifier,
    reducedMotion: Boolean = false
) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(16.dp) }
    val source = remember { MutableInteractionSource() }
    var pull by remember { mutableFloatStateOf(0f) }
    val openLabel = stringResource(R.string.mini_player_open)
    Box(
        modifier
            .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
            .fillMaxWidth()
            .mattePress(source, 0.985f)
            .matteRaised(colors, shape, 8.dp)
            .clip(shape)
            .draggable(
                rememberDraggableState { pull += it }, Orientation.Vertical,
                onDragStarted = { pull = 0f },
                onDragStopped = { velocity -> if (pull < -PULL_TO_OPEN_PX || velocity < -FLING_TO_OPEN) onOpen() }
            )
            .testTag("mini-player")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .clickable(source, null, onClickLabel = openLabel, role = Role.Button, onClick = onOpen)
                    .semantics { contentDescription = "$title, $artist" }
                    .testTag("mini-player-open")
                    .padding(start = 10.dp, top = 8.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumSleeve(artUri, coverModifier, size = 44.dp, tiltY = 0f, tiltX = 0f)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f).clearAndSetSemantics { }) {
                    val name = buildAnnotatedString {
                        append(title)
                        if (lines.isNotEmpty() && artist.isNotBlank()) withStyle(SpanStyle(color = colors.textSecondary)) { append(" · $artist") }
                    }
                    Text(name, style = titleStyle, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    if (lines.isEmpty()) SecondLine(artist) else LiveLine(clock, lines, reducedMotion)
                }
            }
            MattePlayDisc(isPlaying, onTogglePlayback, Modifier.padding(horizontal = 8.dp), size = 48.dp, elevation = 4.dp)
        }
        if (durationMs > 0L) MiniProgress(clock, durationMs, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun SecondLine(text: String) = Text(
    text, style = lineStyle, color = LirixThemeTokens.colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis
)

/** The line being sung; wakes up only at line boundaries. */
@Composable
private fun LiveLine(clock: PlaybackUiClock, lines: List<KaraokeLine>, reducedMotion: Boolean) {
    val starts = remember(lines) { lines.map { it.timestampMs } }
    PlaybackClockContent(clock, lyricTimestamps = starts) { at ->
        val line = lines.lastOrNull { it.timestampMs <= at }?.text?.takeIf { it.isNotBlank() } ?: "♪"
        Crossfade(line, animationSpec = if (reducedMotion) snap() else tween(180), label = "MiniLyric") { SecondLine(it) }
    }
}

/** Two pixels of progress along the lower edge of the plate. */
@Composable
private fun MiniProgress(clock: PlaybackUiClock, durationMs: Long, modifier: Modifier) {
    val colors = LirixThemeTokens.colors
    PlaybackClockContent(clock, intervalMs = 500L) { lyricPosition ->
        val share = karaokeMediaSeekPosition(lyricPosition, clock.syncOffsetMs, durationMs).toFloat() / durationMs
        Canvas(modifier.padding(horizontal = 14.dp).fillMaxWidth().height(2.dp)) {
            val radius = CornerRadius(size.height / 2f)
            val done = size.width * share.coerceIn(0f, 1f)
            drawRoundRect(colors.softLine, cornerRadius = radius)
            drawRoundRect(colors.accentPrimary, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - done else 0f, 0f), Size(done, size.height), radius)
        }
    }
}

private const val PULL_TO_OPEN_PX = 24f
private const val FLING_TO_OPEN = 600f
private val titleStyle = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
private val lineStyle = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 13.sp, lineHeight = 17.sp)
