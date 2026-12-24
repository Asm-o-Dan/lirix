package com.lirix.app.ui.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.feature.share.PosterThemeSnapshot
import com.lirix.app.ui.displayArtist
import com.lirix.app.ui.formatGroupedNumber
import com.lirix.app.ui.share.LocalShareCanvas
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens

@Composable
internal fun FinaleSlide(content: WrappedStoryContent, progress: () -> Float, onShare: () -> Unit, onReplay: () -> Unit) {
    val colors = LirixThemeTokens.colors
    // An exported picture is the poster alone, in the middle of it; the actions belong to the live deck only.
    val picture = LocalShareCanvas.current
    Column(verticalArrangement = Arrangement.SpaceBetween) {
      if (picture) WrappedKicker(stringResource(R.string.wrapped_finale_title), Modifier.padding(bottom = 18.dp))
      Column {
        if (!picture) WrappedKicker(stringResource(R.string.wrapped_finale_title), Modifier.padding(bottom = 18.dp))
        WrappedPosterPreview(content, Modifier.rise(progress, 0))
      }
      if (picture) Spacer(Modifier.height(18.dp))
      else Column(Modifier.padding(top = 16.dp)) {
        Text(stringResource(R.string.wrapped_finale_hint), style = LirixMobileTypography.bodyMedium, color = colors.textPrimary)
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(colors.pillCornerRadius.coerceAtMost(28.dp)))
                .background(colors.accentPrimary).clickable(role = Role.Button, onClick = onShare)
                .padding(horizontal = 20.dp, vertical = 12.dp).testTag("wrapped-story-share"),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Share, contentDescription = null, tint = colors.onAccent(), modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(10.dp))
            Text(stringResource(R.string.wrapped_share_stories_cta), style = LirixMobileTypography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp),
                color = colors.onAccent(), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onReplay, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wrapped-story-replay")) {
            Icon(Icons.Default.Replay, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.wrapped_story_replay), color = colors.textPrimary, style = LirixMobileTypography.labelLarge)
        }
      }
    }
}

/**
 * Collectible poster in the colours the export captures through [PosterThemeSnapshot]: ambient
 * glow and grooves, brand header with a sleeve fan, the minutes, tracks 01..03 and the archetype stamp.
 */
@Composable
private fun WrappedPosterPreview(content: WrappedStoryContent, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val theme = PosterThemeSnapshot.fromColors(colors)
    val background = Color(theme.background)
    val primary = Color(theme.primary)
    val border = Color(theme.border)
    val accent = WrappedPalette.displayAccent(colors)
    val glow = WrappedPalette.blobAlpha(colors)
    val decor = WrappedPalette.decorAlpha(colors)
    val stats = content.stats
    val locale = LocalConfiguration.current.locales[0]
    val minutes = stats.totalListeningTimeMs / 60_000L
    val unknown = stringResource(R.string.unknown_artist)
    val description = stringResource(R.string.wrapped_poster_preview_cd, content.periodLabel)
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier.fillMaxWidth().shadow(22.dp, shape).clip(shape).background(background)
            .drawBehind {
                val corner = Offset(size.width, 0f)
                drawCircle(Brush.radialGradient(0f to colors.accentPrimary.copy(alpha = glow), 1f to Color.Transparent, center = corner, radius = size.width * 0.9f), size.width * 0.9f, corner)
                val low = Offset(0f, size.height)
                drawCircle(Brush.radialGradient(0f to colors.accentSecondary.copy(alpha = glow), 1f to Color.Transparent, center = low, radius = size.width * 0.8f), size.width * 0.8f, low)
                for (i in 1..9) drawCircle(colors.accentPrimary.copy(alpha = decor), 22.dp.toPx() * i, low, style = Stroke(0.8.dp.toPx()))
            }
            .border(1.dp, border, shape)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(18.dp).testTag("wrapped-story-poster")
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("${stringResource(R.string.app_name).uppercase()} · ${stringResource(R.string.animated_summary_header).uppercase()}",
                    style = WrappedType.kicker.copy(fontSize = 11.sp), color = primary, maxLines = 2)
                Text(content.periodLabel, style = WrappedType.micro, color = primary, maxLines = 1)
            }
            SleeveFan(stats.topTracks.take(3).map { it.albumArtUri to (it.title to it.artist) }, size = 44.dp)
        }
        Spacer(Modifier.height(6.dp))
        FitText(formatGroupedNumber(minutes, locale), WrappedType.numeral(66.sp), accent, minScale = 0.5f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.wrapped_minutes_listening).uppercase(), style = WrappedType.micro, color = primary, modifier = Modifier.weight(1f), maxLines = 2)
            Text(durationLabel(minutes), style = LirixMobileTypography.labelLarge, color = primary, maxLines = 1)
        }
        Spacer(Modifier.height(12.dp))
        HairlineRule(color = primary.copy(alpha = 0.25f))
        stats.topTracks.take(3).forEachIndexed { index, track ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("%02d".format(index + 1), style = WrappedType.serif(17.sp), color = accent, modifier = Modifier.width(30.dp), maxLines = 1)
                WrappedArtwork(track.albumArtUri, track.title, 34.dp, artist = track.artist, shape = RoundedCornerShape(3.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = LirixMobileTypography.labelLarge, color = primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(displayArtist(track.artist, unknown), style = LirixMobileTypography.labelSmall, color = primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${track.playCount}", style = WrappedType.numeral(16.sp), color = primary, maxLines = 1)
            }
        }
        HairlineRule(color = primary.copy(alpha = 0.25f))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).border(1.dp, primary.copy(alpha = 0.3f), CircleShape), contentAlignment = Alignment.Center) {
                ArchetypeStamp(stats.archetype, primary, Modifier.size(40.dp).rotate(-10f))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.wrapped_archetype_label).uppercase(), style = WrappedType.micro, color = primary, maxLines = 1)
                Text(stats.archetype.title(), style = WrappedType.serif(18.sp), color = primary, maxLines = 2)
            }
        }
    }
}
