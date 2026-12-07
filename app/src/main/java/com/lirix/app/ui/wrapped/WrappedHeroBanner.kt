package com.lirix.app.ui.wrapped

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.rotate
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
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.formatGroupedNumber
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily
import kotlin.math.roundToLong

/** Segmented period switch with a sliding indicator; each segment is a ≥ 48 dp tab. */
@Composable
internal fun WrappedTimeframeSelector(
    selected: AnalyticsTimeframe,
    onSelected: (AnalyticsTimeframe) -> Unit,
    animate: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val options = AnalyticsTimeframe.entries
    val shape = RoundedCornerShape(colors.pillCornerRadius.coerceAtMost(24.dp))
    val position by animateFloatAsState(
        options.indexOf(selected).toFloat(),
        if (animate) spring(dampingRatio = 0.78f, stiffness = 520f) else tween(0), label = "wrapped-period-indicator"
    )
    val indicator = colors.accentPrimary
    Box(
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceCard).border(1.dp, colors.borderSubtle, shape).padding(4.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().selectableGroup().drawBehind {
                val segment = size.width / options.size
                val radius = CornerRadius(minOf(size.height / 2f, 24.dp.toPx()))
                drawRoundRect(indicator, topLeft = Offset(segment * position, 0f), size = Size(segment, size.height), cornerRadius = radius)
            }
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                val fullLabel = option.periodLabel()
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                        .selectable(selected = isSelected, role = Role.Tab) { if (!isSelected) onSelected(option) }
                        .semantics { contentDescription = fullLabel }
                        .testTag("wrapped-period-${option.name}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        option.shortLabel(),
                        style = LirixMobileTypography.labelLarge.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium),
                        color = if (isSelected) colors.onAccent() else colors.textPrimary,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp).clearAndSetSemantics { }
                    )
                }
            }
        }
    }
}

/**
 * Story banner: layered theme backdrop, cover collage of the top tracks, the period's minutes
 * (counting up with [reveal]), the archetype teaser and the "Play stories" button.
 */
@Composable
internal fun WrappedHeroBanner(
    stats: WrappedStats,
    timeframe: AnalyticsTimeframe,
    reveal: () -> Float,
    animate: Boolean,
    storiesAvailable: Boolean,
    onPlayStories: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.cardCornerRadius.coerceAtLeast(20.dp))
    val locale = LocalConfiguration.current.locales[0]
    val minutes = stats.totalListeningTimeMs / 60_000L
    val spokenMinutes = "${stringResource(R.string.wrapped_time_in_music)}: ${formatGroupedNumber(minutes, locale)} ${stringResource(R.string.wrapped_minutes_listening)}"
    WrappedAuroraBackdrop(
        modifier.fillMaxWidth().clip(shape).border(1.dp, colors.borderSubtle, shape).testTag("wrapped-hero"),
        seed = 2f, animate = animate, baseColor = colors.surfaceCard
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.wrapped_stories_ready).uppercase(),
                        style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp),
                        color = colors.textPrimary, modifier = Modifier.semantics { heading() })
                    Text(timeframe.periodLabel(), style = LirixMobileTypography.bodyMedium, color = colors.textPrimary)
                }
                CoverCollage(stats)
            }
            Column(Modifier.clearAndSetSemantics { contentDescription = spokenMinutes; testTag = "wrapped-hero-minutes" }) {
                Text(
                    formatGroupedNumber((minutes * reveal().coerceIn(0f, 1f)).roundToLong(), locale),
                    style = LirixMobileTypography.displayMedium.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.Bold, fontSize = 60.sp, lineHeight = 66.sp),
                    color = WrappedPalette.displayAccent(colors), maxLines = 1, softWrap = false
                )
                Text(stringResource(R.string.wrapped_minutes_listening), style = LirixMobileTypography.bodyLarge, color = colors.textPrimary)
            }
            WrappedPill(
                "${stringResource(R.string.wrapped_archetype_label)}: ${stats.archetype.title()}", icon = Icons.Default.Star,
                container = colors.textPrimary.copy(alpha = 0.10f)
            )
            if (storiesAvailable) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(colors.pillCornerRadius.coerceAtMost(26.dp)))
                        .background(colors.accentPrimary).clickable(role = Role.Button, onClick = onPlayStories)
                        .padding(horizontal = 20.dp, vertical = 12.dp).testTag("wrapped-play-stories"),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = colors.onAccent(), modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.wrapped_stories_play), style = LirixMobileTypography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.onAccent(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Up to three overlapping covers of the top tracks; nothing when there are no tracks. */
@Composable
private fun CoverCollage(stats: WrappedStats) {
    val covers = stats.topTracks.take(3)
    if (covers.isEmpty()) return
    Box(Modifier.size(width = 104.dp, height = 84.dp).clearAndSetSemantics { }) {
        covers.reversed().forEachIndexed { reversedIndex, track ->
            val index = covers.size - 1 - reversedIndex
            WrappedArtwork(
                track.albumArtUri, track.title, (64 - index * 8).dp,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.align(Alignment.CenterEnd).offset(x = (-index * 22).dp).rotate(listOf(0f, -8f, 8f)[index])
            )
        }
    }
}

@Composable
internal fun WrappedEmptyCard(text: String, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.cardCornerRadius.coerceAtLeast(16.dp))
    Box(
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceCard).border(1.dp, colors.borderSubtle, shape).padding(20.dp).testTag("wrapped-empty"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(colors.accentPrimary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = WrappedPalette.displayAccent(colors))
            }
            Text(text, style = LirixMobileTypography.bodyMedium, color = colors.textSecondary)
        }
    }
}
