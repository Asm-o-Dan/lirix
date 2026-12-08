package com.lirix.app.ui.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.TopArtistItem
import com.lirix.app.analytics.TopTrackItem
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.displayArtist
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens

private fun rankLabel(rank: Int) = "%02d".format(rank)

/**
 * Ranked top tracks (a #1 spotlight, then staggered rows with covers and level underlines) and top
 * artists (the leader as an inverted accent block, then dotted rows). [compact] tightens it for a story.
 */
@Composable
internal fun WrappedLeaderboard(stats: WrappedStats, progress: () -> Float, modifier: Modifier = Modifier, maxArtists: Int = 5, compact: Boolean = false) {
    val colors = LirixThemeTokens.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 18.dp)) {
        LeaderTracks(stats, progress, compact)
        LeaderArtists(stats, progress, maxArtists, compact)
        if (stats.topTracks.isEmpty() && stats.topArtists.isEmpty()) {
            Text(stringResource(R.string.wrapped_no_tracks), style = LirixMobileTypography.bodyMedium, color = colors.textPrimary)
        }
    }
}

/** Top tracks block; nothing without tracks. */
@Composable
internal fun LeaderTracks(stats: WrappedStats, progress: () -> Float, compact: Boolean, modifier: Modifier = Modifier) {
    val tracks = stats.topTracks
    if (tracks.isEmpty()) return
    val unknown = stringResource(R.string.unknown_artist)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp)) {
        SectionLabel(stringResource(R.string.wrapped_top_tracks))
        val levels = relativeLevels(tracks.map { it.playCount.toLong() })
        TrackSpotlight(tracks.first(), unknown, Modifier.rise(progress, 0))
        tracks.drop(1).forEachIndexed { index, track ->
            TrackRow(index + 2, track, unknown, levels[index + 1], progress, compact,
                Modifier.padding(start = (index * 6).dp).rise(progress, index + 1))
        }
    }
}

/** Top artists block, at most [maxArtists]; nothing without artists. */
@Composable
internal fun LeaderArtists(stats: WrappedStats, progress: () -> Float, maxArtists: Int, compact: Boolean, modifier: Modifier = Modifier) {
    val artists = stats.topArtists.take(maxArtists)
    if (artists.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp)) {
        SectionLabel(stringResource(R.string.wrapped_top_artists))
        ArtistHeadliner(artists.first(), Modifier.rise(progress, 3))
        artists.drop(1).forEachIndexed { index, artist -> ArtistRow(index + 2, artist, Modifier.rise(progress, 4)) }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text.uppercase(), style = WrappedType.micro, color = LirixThemeTokens.colors.textPrimary, modifier = Modifier.semantics { heading() })
}

/** #1 track: sleeve with a record peeking out, a glowing "01" poster numeral, names and plays. */
@Composable
private fun TrackSpotlight(track: TopTrackItem, unknown: String, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val artist = displayArtist(track.artist, unknown)
    val plays = stringResource(R.string.wrapped_stat_plays, track.playCount)
    val spoken = listOf(rankLabel(1), track.title, artist, plays).joinToString(", ")
    val shape = RoundedCornerShape(colors.cardCornerRadius.coerceIn(6.dp, 16.dp))
    Row(
        modifier.fillMaxWidth().clip(shape).background(colors.appBackground.copy(alpha = 0.62f))
            .border(1.dp, colors.accentPrimary.copy(alpha = 0.45f), shape)
            .clearAndSetSemantics { contentDescription = spoken }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VinylSleeve(track.albumArtUri, track.title, track.artist, 72.dp, tilt = -4f)
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(rankLabel(1), style = WrappedType.numeral(34.sp), color = WrappedPalette.displayAccent(colors), maxLines = 1)
            Text(track.title, style = WrappedType.serif(17.sp), color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(artist, style = LirixMobileTypography.bodySmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        PlayCount(track.playCount, big = true)
    }
}

/** Plays as a tabular figure over the micro label "plays". */
@Composable
private fun PlayCount(count: Int, big: Boolean = false) {
    val colors = LirixThemeTokens.colors
    Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 44.dp)) {
        Text("$count", style = WrappedType.numeral(if (big) 26.sp else 19.sp), color = colors.textPrimary, maxLines = 1)
        Text(stringResource(R.string.wrapped_metric_plays).uppercase(), style = WrappedType.micro.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
            color = colors.textPrimary, maxLines = 1)
    }
}

/** Ranks 02..05: accent rank, mini cover with its record, names, plays and an acoustic level underline. */
@Composable
private fun TrackRow(rank: Int, track: TopTrackItem, unknown: String, level: Float, progress: () -> Float, compact: Boolean, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val artist = displayArtist(track.artist, unknown)
    val spoken = listOf(rankLabel(rank), track.title, artist, stringResource(R.string.wrapped_stat_plays, track.playCount)).joinToString(", ")
    val accent = WrappedPalette.displayAccent(colors)
    val cover = if (compact) 38.dp else 42.dp
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(rankLabel(rank), style = WrappedType.serif(20.sp), color = accent, maxLines = 1, modifier = Modifier.width(34.dp))
            Box(Modifier.size(width = cover * 1.32f, height = cover)) {
                VinylDisc(Modifier.size(cover * 0.9f).align(Alignment.CenterStart).offset(x = cover * 0.40f),
                    labelStart = colors.accentPrimary, labelEnd = colors.accentSecondary)
                WrappedArtwork(track.albumArtUri, track.title, cover, artist = track.artist, shape = RoundedCornerShape(3.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist, style = LirixMobileTypography.bodySmall, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            PlayCount(track.playCount)
        }
        Spacer(Modifier.height(6.dp))
        AcousticUnderline(level, progress, Modifier.padding(start = 34.dp))
    }
}

/** Hairline with the level drawn as a gradient bar of short equaliser ticks. */
@Composable
private fun AcousticUnderline(level: Float, progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val y = size.height / 2f
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun x(at: Float) = if (rtl) size.width - at else at
        drawLine(colors.textPrimary.copy(alpha = 0.16f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        val reach = size.width * (level * progress()).coerceIn(0.03f, 1f)
        val brush = Brush.horizontalGradient(listOf(colors.accentSecondary, colors.accentPrimary), x(0f), x(reach))
        drawLine(brush, Offset(x(0f), y), Offset(x(reach), y), 2.dp.toPx(), cap = StrokeCap.Round)
        val step = 5.dp.toPx()
        var at = 0f
        var i = 0
        while (at < reach) {
            val h = size.height * (0.35f + 0.65f * (((i * 7) % 5) / 4f))
            drawLine(brush, Offset(x(at), y - h / 2f), Offset(x(at), y + h / 2f), 1.dp.toPx())
            at += step; i++
        }
    }
}

/** #1 artist as an inverted block in the accent with its plays. */
@Composable
private fun ArtistHeadliner(artist: TopArtistItem, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val fill = colors.accentPrimary
    val ink = WrappedPalette.onColor(fill)
    val plays = stringResource(R.string.wrapped_stat_plays, artist.playCount)
    val spoken = listOf(rankLabel(1), artist.artist, plays).joinToString(", ")
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(colors.cardCornerRadius.coerceIn(4.dp, 14.dp))).background(fill)
            .drawBehind {
                val c = Offset(if (layoutDirection == LayoutDirection.Rtl) 0f else size.width, size.height)
                for (i in 1..6) drawCircle(ink.copy(alpha = 0.10f), 14.dp.toPx() * i, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
            .clearAndSetSemantics { contentDescription = spoken }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(rankLabel(1), style = WrappedType.numeral(38.sp), color = ink, maxLines = 1)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            FitText(stringResource(R.string.wrapped_top_artist).uppercase(), WrappedType.micro, ink, minScale = 0.7f)
            Text(artist.artist, style = WrappedType.serif(22.sp), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 6.dp)) {
            Text("${artist.playCount}", style = WrappedType.numeral(24.sp), color = ink, maxLines = 1)
            Text(stringResource(R.string.wrapped_metric_plays).uppercase(), style = WrappedType.micro.copy(fontSize = 9.sp, letterSpacing = 0.8.sp), color = ink, maxLines = 1)
        }
    }
}

/** Rank, name, dotted leader and plays. */
@Composable
private fun ArtistRow(rank: Int, artist: TopArtistItem, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val spoken = listOf(rankLabel(rank), artist.artist, stringResource(R.string.wrapped_stat_plays, artist.playCount)).joinToString(", ")
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(rankLabel(rank), style = WrappedType.serif(17.sp), color = WrappedPalette.displayAccent(colors), modifier = Modifier.width(34.dp), maxLines = 1)
        LeaderLine(Modifier.weight(1f)) {
            Text(artist.artist, style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("${artist.playCount}", style = WrappedType.numeral(17.sp), color = colors.textPrimary, maxLines = 1)
    }
}

/**
 * Card with the #1 track: the sleeve and its record over the cover's own glow, the title block and
 * a metric strip (plays, share of time, repeat count when earned).
 */
@Composable
internal fun WrappedTopTrackSpotlight(stats: WrappedStats, animate: Boolean, modifier: Modifier = Modifier) {
    val track = stats.topTracks.firstOrNull() ?: return
    val cover = rememberCoverPalette(track.albumArtUri)
    ProvideCoverColors(cover) {
        val colors = LirixThemeTokens.colors
        val shape = RoundedCornerShape(colors.cardCornerRadius)
        WrappedBackdrop(
            WrappedMotif.CARD, animate,
            modifier.fillMaxWidth().clip(shape).border(1.dp, colors.borderSubtle, shape).testTag("wrapped-top-track"),
            baseColor = colors.surfaceCard
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VinylSleeve(track.albumArtUri, track.title, track.artist, 92.dp, describe = true, tilt = -3f)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        WrappedKicker(stringResource(R.string.wrapped_top_track_kicker))
                        Text(track.title, style = WrappedType.serif(20.sp), color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(displayArtist(track.artist, stringResource(R.string.unknown_artist)), style = LirixMobileTypography.bodyMedium,
                            color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(14.dp))
                WrappedMetricStrip(topTrackMetrics(stats, track), valueSize = 28.sp)
            }
        }
    }
}

/** Screen card holding the leaderboard; hidden by the caller when there is nothing ranked. */
@Composable
internal fun WrappedLeadersCard(stats: WrappedStats, progress: () -> Float, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(colors.cardCornerRadius)).background(colors.surfaceCard)
            .border(1.dp, colors.borderSubtle, RoundedCornerShape(colors.cardCornerRadius)).padding(16.dp).testTag("wrapped-leaders"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        WrappedKicker(stringResource(R.string.wrapped_leaders_title))
        WrappedLeaderboard(stats, progress)
    }
}
