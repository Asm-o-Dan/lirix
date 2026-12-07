package com.lirix.app.ui.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.displayArtist
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily

/** One ranked entry: rank, optional cover, names, value and a bar relative to the leader. */
@Composable
internal fun WrappedRankedRow(
    rank: Int,
    title: String,
    subtitle: String?,
    value: String,
    level: Float,
    progress: () -> Float,
    modifier: Modifier = Modifier,
    artworkUri: String? = null,
    showArtwork: Boolean = true
) {
    val colors = LirixThemeTokens.colors
    val leader = rank == 1
    val spoken = listOfNotNull("%02d".format(rank), title, subtitle, value).joinToString(", ")
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "%02d".format(rank),
            style = LirixMobileTypography.titleMedium.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.Bold),
            color = if (leader) WrappedPalette.displayAccent(colors) else colors.textPrimary,
            modifier = Modifier.width(30.dp), maxLines = 1
        )
        if (showArtwork) WrappedArtwork(artworkUri, title, 44.dp, shape = RoundedCornerShape(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) Text(subtitle, style = LirixMobileTypography.bodySmall, color = colors.textSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(value, style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary,
                    maxLines = 1, modifier = Modifier.widthIn(max = 140.dp), overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.textPrimary.copy(alpha = 0.10f))) {
                Box(
                    Modifier.fillMaxWidth((level * progress()).coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(colors.accentPrimary, colors.accentSecondary)))
                )
            }
        }
    }
}

/** Ranked top tracks (with covers) and top artists of the period. */
@Composable
internal fun WrappedLeaderboard(stats: WrappedStats, progress: () -> Float, modifier: Modifier = Modifier, maxArtists: Int = 5) {
    val colors = LirixThemeTokens.colors
    val unknown = stringResource(R.string.unknown_artist)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (stats.topTracks.isNotEmpty()) {
            SectionLabel(stringResource(R.string.wrapped_top_tracks))
            val levels = relativeLevels(stats.topTracks.map { it.playCount.toLong() })
            stats.topTracks.forEachIndexed { index, track ->
                WrappedRankedRow(
                    rank = index + 1, title = track.title, subtitle = displayArtist(track.artist, unknown),
                    value = stringResource(R.string.wrapped_stat_plays, track.playCount), level = levels[index],
                    progress = progress, artworkUri = track.albumArtUri
                )
            }
        }
        val artists = stats.topArtists.take(maxArtists)
        if (artists.isNotEmpty()) {
            if (stats.topTracks.isNotEmpty()) Spacer(Modifier.height(4.dp))
            SectionLabel(stringResource(R.string.wrapped_top_artists))
            val levels = relativeLevels(artists.map { it.playCount.toLong() })
            artists.forEachIndexed { index, artist ->
                WrappedRankedRow(
                    rank = index + 1, title = artist.artist, subtitle = null,
                    value = stringResource(R.string.wrapped_stat_plays, artist.playCount), level = levels[index],
                    progress = progress, showArtwork = false
                )
            }
        }
        if (stats.topTracks.isEmpty() && artists.isEmpty()) {
            Text(stringResource(R.string.wrapped_no_tracks), style = LirixMobileTypography.bodyMedium, color = colors.textSecondary)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(), style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
        color = LirixThemeTokens.colors.textSecondary, modifier = Modifier.semantics { heading() }
    )
}

/** Card with the #1 track: large cover, names, plays, share of time and the repeat badge when earned. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WrappedTopTrackSpotlight(stats: WrappedStats, modifier: Modifier = Modifier) {
    val track = stats.topTracks.firstOrNull() ?: return
    val colors = LirixThemeTokens.colors
    val unknown = stringResource(R.string.unknown_artist)
    val share = listeningSharePercent(track.durationMs, stats.totalListeningTimeMs)
    val obsession = stats.topObsession?.takeIf { it.trackKey.isNotEmpty() && it.trackKey == track.trackKey }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(colors.cardCornerRadius)).background(colors.surfaceCard)
            .border(1.dp, colors.borderSubtle, RoundedCornerShape(colors.cardCornerRadius)).padding(16.dp)
            .testTag("wrapped-top-track"),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WrappedArtwork(track.albumArtUri, track.title, 96.dp, shape = RoundedCornerShape(colors.cardCornerRadius.coerceAtLeast(12.dp)), describe = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.wrapped_top_track_kicker), style = LirixMobileTypography.labelMedium, color = colors.textSecondary,
                modifier = Modifier.semantics { heading() })
            Text(track.title, style = LirixMobileTypography.titleMedium.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(displayArtist(track.artist, unknown), style = LirixMobileTypography.bodyMedium, color = colors.textSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WrappedPill(stringResource(R.string.wrapped_stat_plays, track.playCount))
                if (share != null) WrappedPill(stringResource(R.string.wrapped_listening_share, share))
                if (obsession != null) WrappedPill(stringResource(R.string.wrapped_obsession_badge, obsession.playCountInPeriod), icon = Icons.Default.Repeat)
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
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.wrapped_leaders_title), style = LirixMobileTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textPrimary, modifier = Modifier.semantics { heading() })
        WrappedLeaderboard(stats, progress)
    }
}
