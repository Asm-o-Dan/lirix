package com.lirix.app.ui.wrapped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.SoundSummaryEngine
import com.lirix.app.feature.share.PosterThemeSnapshot
import com.lirix.app.ui.displayArtist
import com.lirix.app.ui.formatGroupedNumber
import com.lirix.app.ui.label
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily
import kotlin.math.roundToLong

/** Renders one story slide. [animate] false settles every entrance immediately. */
@Composable
internal fun WrappedStorySlideContent(
    slide: WrappedStorySlide,
    content: WrappedStoryContent,
    animate: Boolean,
    onShare: () -> Unit,
    onReplay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val enter = remember(slide) { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(slide, animate) {
        if (animate) enter.animateTo(1f, tween(1_100, easing = FastOutSlowInEasing)) else enter.snapTo(1f)
    }
    val progress = { enter.value }
    Box(modifier.testTag("wrapped-story-slide-${slide.name}")) {
        when (slide) {
            WrappedStorySlide.HERO -> HeroSlide(content, progress)
            WrappedStorySlide.TOP_TRACK -> TopTrackSlide(content, animate, progress)
            WrappedStorySlide.LEADERBOARD -> LeaderboardSlide(content, progress)
            WrappedStorySlide.RHYTHM -> RhythmSlide(content, progress)
            WrappedStorySlide.SOUND -> SoundSlide(content, progress)
            WrappedStorySlide.FINALE -> FinaleSlide(content, onShare, onReplay)
        }
    }
}

@Composable
private fun Kicker(text: String) {
    Text(
        text.uppercase(), style = LirixMobileTypography.labelLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp),
        color = LirixThemeTokens.colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.semantics { heading() }
    )
}

/** Rises and fades in with [progress] staggered by [order]; static when progress is already 1. */
private fun Modifier.rise(progress: () -> Float, order: Int): Modifier = graphicsLayer {
    val local = ((progress() - order * 0.12f) / 0.6f).coerceIn(0f, 1f)
    alpha = local
    translationY = (1f - local) * 28.dp.toPx()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroSlide(content: WrappedStoryContent, progress: () -> Float) {
    val colors = LirixThemeTokens.colors
    val stats = content.stats
    val minutes = stats.totalListeningTimeMs / 60_000L
    val locale = LocalConfiguration.current.locales[0]
    val spokenMinutes = "${formatGroupedNumber(minutes, locale)} ${stringResource(R.string.wrapped_minutes_listening)}"
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Kicker(content.periodLabel)
        Text(stringResource(R.string.wrapped_time_in_music), style = LirixMobileTypography.titleMedium, color = colors.textPrimary,
            modifier = Modifier.rise(progress, 0))
        Column(Modifier.clearAndSetSemantics { contentDescription = spokenMinutes; testTag = "wrapped-story-minutes" }) {
            // Counts up with the entrance; the spoken value is always the final figure.
            Text(
                text = formatGroupedNumber((minutes * progress()).roundToLong(), locale),
                style = LirixMobileTypography.displayLarge.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.Bold,
                    fontSize = 84.sp, lineHeight = 92.sp),
                color = WrappedPalette.displayAccent(colors), maxLines = 1, softWrap = false
            )
            Text(stringResource(R.string.wrapped_minutes_listening), style = LirixMobileTypography.titleMedium, color = colors.textPrimary)
        }
        FlowRow(Modifier.rise(progress, 1), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WrappedPill(stringResource(R.string.wrapped_stat_tracks, stats.uniqueTracksCount), container = colors.textPrimary.copy(alpha = 0.10f))
            WrappedPill(stringResource(R.string.wrapped_stat_artists, stats.uniqueArtistsCount), container = colors.textPrimary.copy(alpha = 0.10f))
        }
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.rise(progress, 2).fillMaxWidth().clip(RoundedCornerShape(colors.cardCornerRadius.coerceAtLeast(16.dp)))
                .background(colors.textPrimary.copy(alpha = 0.08f))
                .border(1.dp, colors.textPrimary.copy(alpha = 0.16f), RoundedCornerShape(colors.cardCornerRadius.coerceAtLeast(16.dp)))
                .padding(18.dp).testTag("wrapped-story-archetype"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Star, contentDescription = null, tint = WrappedPalette.displayAccent(colors), modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.wrapped_archetype_label), style = LirixMobileTypography.labelLarge, color = colors.textPrimary)
            }
            Text(stats.archetype.title(), style = LirixMobileTypography.headlineSmall.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary)
            Text(stats.archetype.reason(), style = LirixMobileTypography.bodyMedium, color = colors.textPrimary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TopTrackSlide(content: WrappedStoryContent, animate: Boolean, progress: () -> Float) {
    val colors = LirixThemeTokens.colors
    val stats = content.stats
    val track = stats.topTracks.firstOrNull() ?: return
    val share = listeningSharePercent(track.durationMs, stats.totalListeningTimeMs)
    val obsession = stats.topObsession?.takeIf { it.trackKey.isNotEmpty() && it.trackKey == track.trackKey }
    val pulse = if (animate) {
        rememberInfiniteTransition(label = "wrapped-halo").animateFloat(
            0.92f, 1.08f, infiniteRepeatable(tween(1_600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "wrapped-halo-scale"
        )
    } else null
    Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) { Kicker(stringResource(R.string.wrapped_top_track_kicker)) }
        Box(Modifier.padding(vertical = 12.dp).size(260.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(260.dp).graphicsLayer {
                    val scale = pulse?.value ?: 1f
                    scaleX = scale; scaleY = scale
                    alpha = progress()
                }.drawBehind {
                    drawCircle(Brush.radialGradient(listOf(colors.accentPrimary.copy(alpha = 0.55f), colors.accentSecondary.copy(alpha = 0.20f), Color.Transparent)))
                }
            )
            WrappedArtwork(
                track.albumArtUri, track.title, 196.dp, describe = true,
                shape = RoundedCornerShape(colors.cardCornerRadius.coerceAtLeast(16.dp)),
                modifier = Modifier.graphicsLayer {
                    val p = progress()
                    scaleX = 0.85f + 0.15f * p; scaleY = 0.85f + 0.15f * p
                    rotationZ = (1f - p) * -6f
                }
            )
        }
        Text(track.title, style = LirixMobileTypography.headlineSmall.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.Bold),
            color = colors.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.rise(progress, 1))
        Text(displayArtist(track.artist, stringResource(R.string.unknown_artist)), style = LirixMobileTypography.titleMedium,
            color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.rise(progress, 1))
        WrappedPill(stringResource(R.string.wrapped_top_track_badge), icon = Icons.Default.Star,
            container = colors.accentPrimary, content = colors.onAccent(), modifier = Modifier.rise(progress, 2))
        FlowRow(Modifier.rise(progress, 3), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WrappedPill(stringResource(R.string.wrapped_stat_plays, track.playCount), container = colors.textPrimary.copy(alpha = 0.10f))
            if (share != null) WrappedPill(stringResource(R.string.wrapped_listening_share, share), container = colors.textPrimary.copy(alpha = 0.10f))
            if (obsession != null) WrappedPill(stringResource(R.string.wrapped_obsession_badge, obsession.playCountInPeriod),
                icon = Icons.Default.Repeat, container = colors.textPrimary.copy(alpha = 0.10f))
        }
    }
}

@Composable
private fun LeaderboardSlide(content: WrappedStoryContent, progress: () -> Float) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Kicker(stringResource(R.string.wrapped_leaders_title))
        WrappedLeaderboard(content.stats, progress, maxArtists = 3)
    }
}

@Composable
private fun RhythmSlide(content: WrappedStoryContent, progress: () -> Float) {
    val colors = LirixThemeTokens.colors
    val rhythm = listeningRhythm(content.stats) ?: return
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Kicker(stringResource(R.string.wrapped_rhythm_title))
        Text(stringResource(R.string.wrapped_rhythm_peak_slot, rhythm.dominantSlot.label()),
            style = LirixMobileTypography.headlineSmall.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.SemiBold), color = colors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            TimeOfDayDial(rhythm, progress, Modifier.weight(1f).widthIn(max = 220.dp))
            TimeOfDayLegend(rhythm, Modifier.weight(1f))
        }
        if (rhythm.dayLevels.isNotEmpty()) {
            Text(stringResource(R.string.wrapped_rhythm_week), style = LirixMobileTypography.labelLarge, color = colors.textPrimary,
                modifier = Modifier.semantics { heading() })
            WeeklyBars(rhythm, progress)
            rhythm.peakDayIndex?.let {
                Text(stringResource(R.string.wrapped_rhythm_peak_day, weekdayLabel(it, full = true)), style = LirixMobileTypography.bodyMedium, color = colors.textPrimary)
            }
            Text(stringResource(if (rhythm.daysByDuration) R.string.wrapped_rhythm_basis_time else R.string.wrapped_rhythm_basis_plays),
                style = LirixMobileTypography.bodySmall, color = colors.textPrimary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundSlide(content: WrappedStoryContent, progress: () -> Float) {
    val colors = LirixThemeTokens.colors
    val summary = content.sound ?: return
    Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.testTag("wrapped-story-sound")) {
        Kicker(stringResource(R.string.wrapped_sound_title))
        when (soundAvailability(summary, content.metadataEnabled)) {
            SoundAvailability.READY -> SoundReady(summary, progress)
            else -> Text(
                soundExplanation(summary, content.metadataEnabled),
                style = LirixMobileTypography.titleMedium, color = colors.textPrimary, modifier = Modifier.testTag("wrapped-story-sound-note")
            )
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SoundReady(summary: SoundSummary, progress: () -> Float) {
    val colors = LirixThemeTokens.colors
    summary.mood?.let {
        Text(it.label(), style = LirixMobileTypography.headlineMedium.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.Bold), color = colors.textPrimary)
    }
    if (summary.meters.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            summary.meters.forEach { meter ->
                val label = meter.trait.label()
                val value = stringResource(R.string.wrapped_percent, meter.percent)
                Column(
                    Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics { contentDescription = "$label, $value" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(value, style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.Bold), color = colors.textPrimary, maxLines = 1)
                    Box(Modifier.weight(1f).widthIn(max = 36.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.textPrimary.copy(alpha = 0.10f)),
                        contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight((meter.percent / 100f * progress()).coerceIn(0.02f, 1f)).clip(RoundedCornerShape(8.dp))
                            .background(Brush.verticalGradient(listOf(colors.accentSecondary, colors.accentPrimary))))
                    }
                    Text(label, style = LirixMobileTypography.labelSmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        summary.averageBpm?.let { WrappedPill("${stringResource(R.string.wrapped_sound_tempo)}: ${stringResource(R.string.wrapped_sound_tempo_value, it)}", container = colors.textPrimary.copy(alpha = 0.10f)) }
        summary.majorPercent?.let { WrappedPill("${stringResource(R.string.wrapped_sound_major)}: ${stringResource(R.string.wrapped_percent, it)}", container = colors.textPrimary.copy(alpha = 0.10f)) }
    }
    if (summary.genres.isNotEmpty()) {
        Text(stringResource(R.string.wrapped_genres_title), style = LirixMobileTypography.labelLarge, color = colors.textPrimary, modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            summary.genres.forEachIndexed { index, genre ->
                WrappedPill(
                    "${genre.genre} ${stringResource(R.string.wrapped_percent, genre.percent)}",
                    container = if (index == 0) colors.accentPrimary else colors.textPrimary.copy(alpha = 0.10f),
                    content = if (index == 0) colors.onAccent() else colors.textPrimary
                )
            }
        }
    }
    if (summary.decades.isNotEmpty()) {
        Text(stringResource(R.string.wrapped_decades_title), style = LirixMobileTypography.labelLarge, color = colors.textPrimary, modifier = Modifier.semantics { heading() })
        val levels = relativeLevels(summary.decades.map { it.percent.toLong() })
        summary.decades.forEachIndexed { index, decade ->
            val label = stringResource(R.string.wrapped_decade, decade.decade)
            val value = stringResource(R.string.wrapped_percent, decade.percent)
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "$label, $value" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(label, style = LirixMobileTypography.bodySmall, color = colors.textPrimary, modifier = Modifier.widthIn(min = 52.dp), maxLines = 1)
                Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(colors.textPrimary.copy(alpha = 0.10f))) {
                    Box(Modifier.fillMaxWidth((levels[index] * progress()).coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(colors.accentPrimary))
                }
                Text(value, style = LirixMobileTypography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary, maxLines = 1)
            }
        }
    }
    Text(stringResource(R.string.wrapped_sound_note, summary.tracksWithData, summary.tracksListened), style = LirixMobileTypography.bodySmall, color = colors.textPrimary)
}

@Composable
private fun FinaleSlide(content: WrappedStoryContent, onShare: () -> Unit, onReplay: () -> Unit) {
    val colors = LirixThemeTokens.colors
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Kicker(stringResource(R.string.wrapped_finale_title))
        WrappedPosterPreview(content)
        Text(stringResource(R.string.wrapped_finale_hint), style = LirixMobileTypography.bodyMedium, color = colors.textPrimary)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(colors.pillCornerRadius.coerceAtMost(28.dp)))
                .background(colors.accentPrimary).clickable(role = Role.Button, onClick = onShare)
                .padding(horizontal = 20.dp, vertical = 12.dp).testTag("wrapped-story-share"),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Share, contentDescription = null, tint = colors.onAccent(), modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(10.dp))
            Text(stringResource(R.string.wrapped_share_stories_cta), style = LirixMobileTypography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.onAccent(), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onReplay, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wrapped-story-replay")) {
            Icon(Icons.Default.Replay, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.wrapped_story_replay), color = colors.textPrimary, style = LirixMobileTypography.labelLarge)
        }
    }
}

/** Editorial preview in the colours the export captures through [PosterThemeSnapshot]. */
@Composable
private fun WrappedPosterPreview(content: WrappedStoryContent) {
    val theme = PosterThemeSnapshot.fromColors(LirixThemeTokens.colors)
    val background = Color(theme.background)
    val surface = Color(theme.surface)
    val primary = Color(theme.primary)
    val secondary = Color(theme.secondary)
    val accent = Color(theme.accent)
    val stats = content.stats
    val locale = LocalConfiguration.current.locales[0]
    val unknown = stringResource(R.string.unknown_artist)
    val description = stringResource(R.string.wrapped_poster_preview_cd, content.periodLabel)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(background).border(1.dp, Color(theme.border), RoundedCornerShape(18.dp))
            .semantics(mergeDescendants = true) { contentDescription = description }.padding(18.dp).testTag("wrapped-story-poster"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.animated_summary_header).uppercase(), style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp),
                color = secondary, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(content.periodLabel, style = LirixMobileTypography.labelMedium, color = secondary, maxLines = 1)
        }
        Text(formatGroupedNumber(stats.totalListeningTimeMs / 60_000L, locale),
            style = LirixMobileTypography.displaySmall.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.Bold), color = accent, maxLines = 1)
        Text(stringResource(R.string.wrapped_minutes_listening), style = LirixMobileTypography.bodyMedium, color = primary)
        stats.topTracks.take(3).forEachIndexed { index, track ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(surface).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("%02d".format(index + 1), style = LirixMobileTypography.labelLarge.copy(fontWeight = FontWeight.Bold), color = accent)
                WrappedArtwork(track.albumArtUri, track.title, 32.dp, shape = RoundedCornerShape(6.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = LirixMobileTypography.labelLarge, color = primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(displayArtist(track.artist, unknown), style = LirixMobileTypography.labelSmall, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
