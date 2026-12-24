package com.lirix.app.ui.wrapped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.TopTrackItem
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.displayArtist
import com.lirix.app.ui.formatGroupedNumber
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.roundToLong

/**
 * Full-bleed stage of one slide: the slide's own backdrop (tinted by the #1 cover on the top-track
 * slide) behind [content]. Everything inside reads the same recoloured theme.
 */
@Composable
internal fun WrappedSlideStage(
    slide: WrappedStorySlide,
    content: WrappedStoryContent,
    animate: Boolean,
    modifier: Modifier = Modifier,
    body: @Composable BoxScope.() -> Unit
) {
    val cover = if (slide == WrappedStorySlide.TOP_TRACK) rememberCoverPalette(content.stats.topTracks.firstOrNull()?.albumArtUri) else null
    ProvideCoverColors(cover) {
        WrappedBackdrop(slide.motif(), animate, modifier.fillMaxSize(), content = body)
    }
}

/** Name of a story where it stands outside the deck. */
@Composable
internal fun WrappedStorySlide.title(): String = stringResource(when (this) {
    WrappedStorySlide.HERO -> R.string.wrapped_time_in_music
    WrappedStorySlide.TOP_TRACK -> R.string.wrapped_top_track_kicker
    WrappedStorySlide.LEADERBOARD -> R.string.wrapped_leaders_title
    WrappedStorySlide.RHYTHM -> R.string.wrapped_rhythm_title
    WrappedStorySlide.SOUND -> R.string.wrapped_sound_title
    WrappedStorySlide.FINALE -> R.string.wrapped_finale_title
})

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
    Box(modifier.testTag("wrapped-story-slide-${slide.name}"), propagateMinConstraints = true) {
        when (slide) {
            WrappedStorySlide.HERO -> HeroSlide(content, progress)
            WrappedStorySlide.TOP_TRACK -> TopTrackSlide(content, animate, progress)
            WrappedStorySlide.LEADERBOARD -> LeaderboardSlide(content, progress)
            WrappedStorySlide.RHYTHM -> RhythmSlide(content, progress)
            WrappedStorySlide.SOUND -> SoundSlide(content, progress)
            WrappedStorySlide.FINALE -> FinaleSlide(content, progress, onShare, onReplay)
        }
    }
}

/**
 * Rises and fades in with [progress] staggered by [order]; every order has fully settled by
 * progress 1, so a static slide is never left half-transparent.
 */
internal fun Modifier.rise(progress: () -> Float, order: Int): Modifier = graphicsLayer {
    val local = riseFraction(progress(), order)
    alpha = local
    translationY = (1f - local) * 28.dp.toPx()
}

/** Entrance fraction of the element at [order]: starts are staggered by 0.1 up to 0.5, each lasts 0.5. */
internal fun riseFraction(progress: Float, order: Int): Float {
    val start = (order.coerceAtLeast(0) * 0.1f).coerceAtMost(0.5f)
    return ((progress - start) / 0.5f).coerceIn(0f, 1f)
}

/** "24 h 42 min" for a number of minutes. */
@Composable
internal fun durationLabel(totalMinutes: Long): String {
    val (hours, minutes) = WrappedGeometry.hoursAndMinutes(totalMinutes)
    return if (hours > 0) stringResource(R.string.wrapped_duration_hm, hours.toInt(), minutes.toInt())
    else stringResource(R.string.wrapped_duration_m, minutes.toInt())
}

@Composable
private fun HeroSlide(content: WrappedStoryContent, progress: () -> Float) {
    val colors = LirixThemeTokens.colors
    val stats = content.stats
    val minutes = stats.totalListeningTimeMs / 60_000L
    val locale = LocalConfiguration.current.locales[0]
    val finalFigure = formatGroupedNumber(minutes, locale)
    val spokenMinutes = "$finalFigure ${stringResource(R.string.wrapped_minutes_listening)}"
    // Three poster bands: the headline, the giant figure in the optical centre, the stats at the foot.
    Column(verticalArrangement = Arrangement.SpaceBetween) {
      Column {
        WrappedKicker(content.periodLabel)
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.wrapped_time_in_music), style = WrappedType.serif(30.sp), color = colors.textPrimary,
            modifier = Modifier.rise(progress, 0))
      }
      Column(Modifier.padding(vertical = 22.dp)) {
        Box(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spokenMinutes; testTag = "wrapped-story-minutes" }) {
            // Counts up with the entrance; the spoken value is always the final figure.
            FitText(
                formatGroupedNumber((minutes * progress()).roundToLong(), locale), WrappedType.numeral(112.sp),
                WrappedPalette.displayAccent(colors), fitTo = finalFigure, minScale = 0.42f
            )
        }
        Row(Modifier.fillMaxWidth().rise(progress, 1), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.wrapped_minutes_listening).uppercase(), style = WrappedType.micro, color = colors.textPrimary,
                modifier = Modifier.weight(1f), maxLines = 2)
            Spacer(Modifier.width(12.dp))
            Text(durationLabel(minutes), style = LirixMobileTypography.titleLarge, color = colors.textPrimary, maxLines = 1)
        }
      }
      Column {
        WrappedMetricStrip(
            listOf(
                WrappedMetricSpec(formatGroupedNumber(stats.uniqueTracksCount.toLong(), locale), stringResource(R.string.wrapped_metric_tracks),
                    stringResource(R.string.wrapped_stat_tracks, stats.uniqueTracksCount)),
                WrappedMetricSpec(formatGroupedNumber(stats.uniqueArtistsCount.toLong(), locale), stringResource(R.string.wrapped_metric_artists),
                    stringResource(R.string.wrapped_stat_artists, stats.uniqueArtistsCount))
            ),
            valueSize = 44.sp, leadColor = colors.textPrimary, modifier = Modifier.rise(progress, 2)
        )
        Spacer(Modifier.height(28.dp))
        ArchetypeTicket(stats.archetype, Modifier.rise(progress, 3))
      }
    }
}

/** Plays, share of time and the repeat count of the #1 track, as metric lockups. */
@Composable
internal fun topTrackMetrics(stats: WrappedStats, track: TopTrackItem): List<WrappedMetricSpec> {
    val share = listeningSharePercent(track.durationMs, stats.totalListeningTimeMs)
    val obsession = stats.topObsession?.takeIf { it.trackKey.isNotEmpty() && it.trackKey == track.trackKey }
    return buildList {
        add(WrappedMetricSpec("${track.playCount}", stringResource(R.string.wrapped_metric_plays), stringResource(R.string.wrapped_stat_plays, track.playCount)))
        if (share != null) add(WrappedMetricSpec(stringResource(R.string.wrapped_percent, share), stringResource(R.string.wrapped_metric_share),
            stringResource(R.string.wrapped_listening_share, share)))
        if (obsession != null) add(WrappedMetricSpec("${obsession.playCountInPeriod}×", stringResource(R.string.wrapped_metric_repeat),
            stringResource(R.string.wrapped_obsession_badge, obsession.playCountInPeriod)))
    }
}

@Composable
private fun TopTrackSlide(content: WrappedStoryContent, animate: Boolean, progress: () -> Float) {
    val colors = LirixThemeTokens.colors
    val stats = content.stats
    val track = stats.topTracks.firstOrNull() ?: return
    val artist = displayArtist(track.artist, stringResource(R.string.unknown_artist))
    val spin = if (animate) {
        rememberInfiniteTransition(label = "wrapped-vinyl").animateFloat(
            0f, 1f, infiniteRepeatable(tween(6_000, easing = LinearEasing), RepeatMode.Restart), label = "wrapped-vinyl-spin"
        )
    } else null
    Column(verticalArrangement = Arrangement.SpaceBetween) {
        WrappedKicker(stringResource(R.string.wrapped_top_track_kicker))
        Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
            VinylSleeve(
                track.albumArtUri, track.title, track.artist, 204.dp, describe = true, tilt = -3f,
                spin = { spin?.value ?: 0.08f },
                modifier = Modifier.graphicsLayer {
                    val p = progress()
                    scaleX = 0.86f + 0.14f * p; scaleY = 0.86f + 0.14f * p
                    alpha = p.coerceIn(0f, 1f)
                    translationX = (1f - p) * -24.dp.toPx()
                }
            )
        }
      Column {
        Text(track.title, style = WrappedType.serif(32.sp), color = colors.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.rise(progress, 1))
        Spacer(Modifier.height(4.dp))
        Text(artist, style = LirixMobileTypography.titleLarge, color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.rise(progress, 1))
        Spacer(Modifier.height(16.dp))
        WrappedPill(stringResource(R.string.wrapped_top_track_badge), icon = Icons.Default.Star,
            container = colors.accentPrimary, content = colors.onAccent(), modifier = Modifier.rise(progress, 2))
        Spacer(Modifier.height(22.dp))
        WrappedMetricStrip(topTrackMetrics(stats, track), Modifier.rise(progress, 3), valueSize = 34.sp)
      }
    }
}

@Composable
private fun LeaderboardSlide(content: WrappedStoryContent, progress: () -> Float) {
    Column(verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            WrappedKicker(stringResource(R.string.wrapped_leaders_title))
            Spacer(Modifier.height(18.dp))
            LeaderTracks(content.stats, progress, compact = true)
        }
        LeaderArtists(content.stats, progress, maxArtists = 3, compact = true, modifier = Modifier.padding(top = 18.dp))
    }
}

@Composable
private fun RhythmSlide(content: WrappedStoryContent, progress: () -> Float) {
    val rhythm = listeningRhythm(content.stats) ?: return
    Column(verticalArrangement = Arrangement.SpaceBetween) {
        Column {
            WrappedKicker(stringResource(R.string.wrapped_rhythm_title))
            Spacer(Modifier.height(18.dp))
            RhythmDay(rhythm, progress, clockSize = 196.dp)
        }
        RhythmWeek(rhythm, progress, Modifier.padding(top = 22.dp))
    }
}
