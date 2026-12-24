package com.lirix.app.ui.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.TopTrackItem
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.components.LirixIcons
import com.lirix.app.ui.components.MatteTab
import com.lirix.app.ui.components.MatteTextTabs
import com.lirix.app.ui.components.mattePress
import com.lirix.app.ui.components.matteRaised
import com.lirix.app.ui.components.softLine
import com.lirix.app.ui.displayArtist
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What sounds right now, as far as «Итоги» care: the record on the turntable and the marked row. */
internal data class WrappedNowPlaying(
    val trackKey: String,
    val title: String,
    val artist: String,
    val artUri: String?,
    val isPlaying: Boolean
)

/** Type of the «Итоги» page: one grotesque, the serif only for the total. */
internal object OverviewType {
    val title = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em)
    val total = TextStyle(fontFamily = LiterataFontFamily, fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Normal,
        letterSpacing = (-0.025).em, fontFeatureSettings = "tnum")
    val totalUnit = SpanStyle(fontSize = 19.sp, letterSpacing = 0.em)
    val body = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 14.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
    val row = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 15.sp, lineHeight = 20.sp)
    val note = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 13.sp, lineHeight = 17.sp, fontFeatureSettings = "tnum")
    val axis = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 12.sp, lineHeight = 15.sp, fontFeatureSettings = "tnum")
}

/** Periods on the page; "today" is too short for a summary and stays with the engine and old links. */
internal val overviewPeriods = listOf(AnalyticsTimeframe.WEEK, AnalyticsTimeframe.MONTH, AnalyticsTimeframe.ALL_TIME)

/** Side margin of the page. */
internal val OverviewMargin = 18.dp

private enum class OverviewSlot { FILL }

/** Marks the block of [FillingColumn] that takes the height nobody else needs. */
internal fun Modifier.fillsTheRest(): Modifier = layoutId(OverviewSlot.FILL)

/**
 * A column at least as high as its viewport: the block marked [fillsTheRest] stretches, so the page
 * ends at the bottom navigation instead of leaving a hole. On a low screen it keeps [minFill] and
 * the caller scrolls.
 */
@Composable
internal fun FillingColumn(modifier: Modifier = Modifier, minFill: Dp = 0.dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val natural = Constraints(maxWidth = constraints.maxWidth)
        val fixed = measurables.map { if (it.layoutId == OverviewSlot.FILL) null else it.measure(natural) }
        val rest = (constraints.minHeight - fixed.sumOf { it?.height ?: 0 }).coerceAtLeast(minFill.roundToPx())
        val placeables = measurables.mapIndexed { index, block ->
            fixed[index] ?: block.measure(Constraints(maxWidth = constraints.maxWidth, minHeight = rest, maxHeight = rest))
        }
        layout(constraints.maxWidth, placeables.sumOf { it.height }.coerceAtLeast(constraints.minHeight)) {
            var y = 0
            placeables.forEach { it.placeRelative(0, y); y += it.height }
        }
    }
}

/** Period title and the three text tabs in one line. */
@Composable
internal fun OverviewHeader(
    selected: AnalyticsTimeframe,
    onSelected: (AnalyticsTimeframe) -> Unit,
    animate: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val tabs = overviewPeriods.map { MatteTab(it.tabLabel(), "wrapped-period-${it.name}", it.periodLabel()) }
    Row(
        modifier.fillMaxWidth().padding(start = OverviewMargin, end = OverviewMargin - 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FitText(selected.periodLabel(), OverviewType.title, colors.textPrimary, Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }, minScale = 0.54f)
        MatteTextTabs(tabs, overviewPeriods.indexOf(selected), { onSelected(overviewPeriods[it]) }, animate = animate)
    }
}

/** Total time, plays and artists, the way into the stories and the turntable. */
@Composable
internal fun OverviewTotals(
    stats: WrappedStats,
    storyCount: Int,
    nowPlaying: WrappedNowPlaying?,
    reveal: () -> Float,
    animate: Boolean,
    onPlayStories: () -> Unit,
    onTogglePlayback: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val minutes = stats.totalListeningTimeMs / 60_000L
    val spoken = "${stringResource(R.string.wrapped_time_in_music)}: ${durationLabel(minutes)}"
    Row(
        modifier.fillMaxWidth().padding(start = OverviewMargin, end = OverviewMargin, top = 10.dp, bottom = 14.dp).testTag("wrapped-hero"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Box(Modifier.clearAndSetSemantics { contentDescription = spoken; testTag = "wrapped-hero-minutes" }) {
                Text(
                    totalFigure((minutes * reveal().coerceIn(0f, 1f)).roundToLong(), minutes >= 60, colors.textSecondary),
                    style = OverviewType.total, color = colors.textPrimary, maxLines = 1, softWrap = false
                )
            }
            val plays = pluralStringResource(R.plurals.wrapped_plays_count, stats.playCount, stats.playCount)
            val artists = pluralStringResource(R.plurals.wrapped_artists_count, stats.uniqueArtistsCount, stats.uniqueArtistsCount)
            Text("$plays · $artists", Modifier.padding(top = 5.dp).testTag("wrapped-totals"), style = OverviewType.body, color = colors.textSecondary)
            if (storyCount > 0) {
                Spacer(Modifier.size(11.dp))
                MatteTextKey(stringResource(R.string.wrapped_stories_count, storyCount), onPlayStories, Modifier.testTag("wrapped-play-stories"))
            }
        }
        Spacer(Modifier.size(10.dp))
        Turntable(nowPlaying, stats.topTracks.firstOrNull(), animate, onTogglePlayback)
    }
}

/** "18 ч 24 м": figures in the serif, units small and quiet. [withHours] keeps the shape while the number runs up. */
@Composable
private fun totalFigure(minutes: Long, withHours: Boolean, unitColor: Color): AnnotatedString {
    val hourUnit = stringResource(R.string.wrapped_unit_hour)
    val minuteUnit = stringResource(R.string.wrapped_unit_minute)
    return buildAnnotatedString {
        if (withHours) {
            append("${minutes / 60}")
            withStyle(OverviewType.totalUnit.copy(color = unitColor)) { append(" $hourUnit ") }
        }
        append("${if (withHours) minutes % 60 else minutes}")
        withStyle(OverviewType.totalUnit.copy(color = unitColor)) { append(" $minuteUnit") }
    }
}

/** Raised matte button with a caption; the touch target is 48 dp, the visible key a little lower. */
@Composable
internal fun MatteTextKey(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val source = remember { MutableInteractionSource() }
    val shape = remember { RoundedCornerShape(11.dp) }
    Box(modifier.heightIn(min = 48.dp).clickable(source, null, role = Role.Button, onClick = onClick), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier.mattePress(source, 0.96f).matteRaised(colors, shape).clip(shape).heightIn(min = 42.dp).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) { Text(text, style = OverviewType.body.copy(fontWeight = FontWeight.Medium), color = colors.textPrimary, maxLines = 1) }
    }
}

/**
 * The sleeve of the current song (the period's first one when nothing is loaded) with its record
 * half out. The record turns only while music plays; a tap plays or pauses.
 */
@Composable
private fun Turntable(nowPlaying: WrappedNowPlaying?, top: TopTrackItem?, animate: Boolean, onToggle: (() -> Unit)?, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(9.dp) }
    val source = remember { MutableInteractionSource() }
    val spin = rememberVinylSpin(spinning = animate && nowPlaying?.isPlaying == true)
    val toggle = onToggle?.takeIf { nowPlaying != null }
    val label = stringResource(if (nowPlaying?.isPlaying == true) R.string.action_pause else R.string.action_play)
    Box(
        modifier.size(width = 106.dp, height = 84.dp).then(
            if (toggle != null) Modifier.clickable(source, null, role = Role.Button, onClick = toggle)
                .semantics { contentDescription = label }.testTag("wrapped-turntable")
            else Modifier.clearAndSetSemantics { }
        ).mattePress(source, 0.97f)
    ) {
        // The disc is recorded once; only its layer turns.
        VinylDisc(
            Modifier.align(Alignment.CenterEnd).size(77.dp).shadow(6.dp, CircleShape).graphicsLayer { rotationZ = spin() * 360f },
            labelStart = colors.accentPrimary, labelEnd = colors.accentSecondary
        )
        Box(
            Modifier.align(Alignment.CenterStart).size(82.dp)
                .graphicsLayer { rotationY = 14f; rotationX = 3f; cameraDistance = 9f * density }
                .matteRaised(colors, shape, 7.dp)
        ) {
            WrappedArtwork(nowPlaying?.artUri ?: top?.albumArtUri.takeIf { nowPlaying == null }, nowPlaying?.title ?: top?.title.orEmpty(), 82.dp,
                artist = nowPlaying?.artist ?: top?.artist.orEmpty(), shape = shape)
        }
    }
}

/** Turns of the record, 14 s each; it stops where it is and goes on from there. */
@Composable
private fun rememberVinylSpin(spinning: Boolean): () -> Float {
    val turns = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            turns.floatValue = (turns.floatValue + (now - last) / 14e9f) % 1f
            last = now
        }
    }
    return remember { { turns.floatValue } }
}

/** The three most played songs; a tap opens the song in the player, the current one is marked. */
@Composable
internal fun OverviewTopTracks(
    tracks: List<TopTrackItem>,
    currentKey: String?,
    onOpenTrack: ((String) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val unknown = stringResource(R.string.unknown_artist)
    Column(modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp).testTag("wrapped-leaders")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = OverviewMargin), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.wrapped_main_tracks), Modifier.semantics { heading() }, style = OverviewType.note, color = colors.textMuted)
            Text(stringResource(R.string.wrapped_plays_caption), Modifier.clearAndSetSemantics { }, style = OverviewType.note, color = colors.textMuted)
        }
        tracks.take(3).forEachIndexed { index, track ->
            val current = track.trackKey == currentKey
            val artist = displayArtist(track.artist, unknown)
            val spoken = "${track.title}, $artist, " + pluralStringResource(R.plurals.wrapped_plays_count, track.playCount, track.playCount)
            Row(
                Modifier.fillMaxWidth()
                    .then(if (onOpenTrack != null) Modifier.clickable(role = Role.Button) { onOpenTrack(track.trackKey) } else Modifier)
                    .semantics { contentDescription = spoken }
                    .testTag("wrapped-top-track-$index")
                    .heightIn(min = 48.dp).padding(horizontal = OverviewMargin),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WrappedArtwork(track.albumArtUri, track.title, 38.dp, artist = track.artist, shape = RoundedCornerShape(7.dp))
                val name = buildAnnotatedString {
                    append(track.title)
                    withStyle(SpanStyle(color = if (current) colors.accentPrimary else colors.textSecondary)) { append(" · $artist") }
                }
                Text(name, Modifier.weight(1f).padding(horizontal = 12.dp).clearAndSetSemantics { }, style = OverviewType.row,
                    color = if (current) colors.accentPrimary else colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${track.playCount}", Modifier.clearAndSetSemantics { }, style = OverviewType.note,
                    color = if (current) colors.accentPrimary else colors.textSecondary)
            }
        }
    }
}

/** Loudest hour of the day; null when no hour has any listening. */
internal fun peakHour(hourlyMs: List<Long>): Int? = hourlyMs.indices.maxByOrNull { hourlyMs[it] }?.takeIf { hourlyMs[it] > 0L }

/** Hour under a touch at [x] of a chart [width] wide. */
internal fun hourAt(x: Float, width: Float, hours: Int = 24, rtl: Boolean = false): Int {
    if (width <= 0f) return 0
    val hour = (x / width * hours).toInt().coerceIn(0, hours - 1)
    return if (rtl) hours - 1 - hour else hour
}

/**
 * Listening by the hour of day: 24 bars and a readout that names the peak until another hour is
 * tapped or scrubbed. Vertical scrolling stays with the page.
 */
@Composable
internal fun OverviewRhythm(hourlyMs: List<Long>, reveal: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val peak = remember(hourlyMs) { peakHour(hourlyMs) }
    Column(modifier.fillMaxWidth().padding(start = OverviewMargin, end = OverviewMargin, top = 12.dp, bottom = 8.dp).testTag("wrapped-rhythm-card")) {
        if (peak == null) {
            Text(stringResource(R.string.wrapped_day_rhythm), style = OverviewType.note, color = colors.textMuted)
            Text(stringResource(R.string.wrapped_day_rhythm_empty), Modifier.padding(top = 6.dp), style = OverviewType.body, color = colors.textSecondary)
            return@Column
        }
        var hour by remember(hourlyMs) { mutableIntStateOf(peak) }
        val haptic = LocalHapticFeedback.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val select by rememberUpdatedState { next: Int ->
            if (next != hour) {
                hour = next
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
        val clock = "%02d:00".format(hour)
        val duration = shortDuration(hourlyMs[hour])
        val readout = if (hour == peak) stringResource(R.string.wrapped_hour_peak, clock, duration) else stringResource(R.string.wrapped_hour_value, clock, duration)
        val title = stringResource(R.string.wrapped_day_rhythm)
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = OverviewType.note, color = colors.textMuted)
            Text(readout, style = OverviewType.note.copy(fontWeight = FontWeight.SemiBold), color = colors.accentPrimary)
        }
        val highest = hourlyMs[peak].toFloat()
        Canvas(
            Modifier.fillMaxWidth().weight(1f)
                .semantics {
                    contentDescription = title
                    stateDescription = readout
                    progressBarRangeInfo = ProgressBarRangeInfo(hour.toFloat(), 0f..23f, 22)
                    setProgress { target -> select(target.roundToInt().coerceIn(0, 23)); true }
                }
                .testTag("wrapped-hours")
                .pointerInput(hourlyMs, rtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        select(hourAt(down.position.x, size.width.toFloat(), hourlyMs.size, rtl))
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                        select(hourAt(drag.position.x, size.width.toFloat(), hourlyMs.size, rtl))
                        horizontalDrag(drag.id) { change ->
                            if (change.positionChange() != Offset.Zero) change.consume()
                            select(hourAt(change.position.x, size.width.toFloat(), hourlyMs.size, rtl))
                        }
                    }
                }
        ) {
            val gap = 3.5.dp.toPx()
            val step = (size.width + gap) / hourlyMs.size
            val field = minOf(size.height - 12.dp.toPx(), MAX_BAR_HEIGHT.toPx()).coerceAtLeast(24.dp.toPx())
            val radius = CornerRadius(2.5.dp.toPx())
            val grow = reveal().coerceIn(0f, 1f)
            val quiet = colors.barColor
            hourlyMs.forEachIndexed { index, ms ->
                val level = if (ms <= 0L) 0.03f else (ms / highest).coerceAtLeast(0.08f)
                val height = field * level * grow
                val slot = if (rtl) hourlyMs.lastIndex - index else index
                drawRoundRect(
                    if (index == hour) colors.accentPrimary else quiet,
                    Offset(slot * step, size.height - height), Size(step - gap, height), radius
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("00", "06", "12", "18", "23").forEach { Text(it, style = OverviewType.axis, color = colors.textMuted) }
        }
    }
}

/** Bars grow with the free space, but never into skyscrapers. */
private val MAX_BAR_HEIGHT = 190.dp

/** Quiet bars: the muted text colour, softened, in every theme. */
private val LirixColors.barColor: Color get() = textMuted.copy(alpha = if (isDark) 0.53f else 0.78f)

/** Achievements and sharing: two text buttons on the hairline that closes the page. */
@Composable
internal fun OverviewFooter(
    unlocked: Int,
    total: Int,
    achievementsAvailable: Boolean,
    shareEnabled: Boolean,
    onAchievements: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    Row(
        modifier.fillMaxWidth().padding(horizontal = OverviewMargin - 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        if (achievementsAvailable) FooterButton(
            stringResource(R.string.wrapped_achievements_line, unlocked, total), colors.textSecondary, onAchievements,
            Modifier.weight(1f, fill = false).testTag("wrapped-achievements-open"), chevron = true
        ) else Spacer(Modifier.size(1.dp))
        FooterButton(stringResource(R.string.wrapped_share_short), if (shareEnabled) colors.textPrimary else colors.textMuted, onShare,
            Modifier.testTag("wrapped-share"), enabled = shareEnabled)
    }
}

@Composable
private fun FooterButton(text: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, chevron: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier.clip(RoundedCornerShape(9.dp)).clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(text, Modifier.weight(1f, fill = false), style = OverviewType.body.copy(fontWeight = FontWeight.Medium), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (chevron) Icon(LirixIcons.ChevronRight, contentDescription = null, tint = LirixThemeTokens.colors.textMuted, modifier = Modifier.size(15.dp))
    }
}

/** 1 dp rule in the soft line colour of the mockup. */
@Composable
internal fun SoftRule(modifier: Modifier = Modifier) = HairlineRule(modifier, LirixThemeTokens.colors.softLine)

/** "1 ч 54 м" / "32 м"; under a minute of listening still counts as one. */
@Composable
internal fun shortDuration(ms: Long): String {
    val minutes = if (ms > 0L) (ms / 60_000f).roundToInt().coerceAtLeast(1) else 0
    return if (minutes >= 60) stringResource(R.string.wrapped_short_hm, minutes / 60, minutes % 60) else stringResource(R.string.wrapped_short_m, minutes)
}

@Composable
private fun AnalyticsTimeframe.tabLabel(): String = stringResource(when (this) {
    AnalyticsTimeframe.TODAY -> R.string.wrapped_period_short_today
    AnalyticsTimeframe.WEEK -> R.string.wrapped_tab_week
    AnalyticsTimeframe.MONTH -> R.string.wrapped_tab_month
    AnalyticsTimeframe.ALL_TIME -> R.string.wrapped_tab_all
})
