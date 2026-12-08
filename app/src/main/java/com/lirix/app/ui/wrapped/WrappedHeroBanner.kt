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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.formatGroupedNumber
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.roundToLong

/** Measurements of the period switch, shared with the layout test that proves its labels fit. */
internal object WrappedTabMetrics {
    val outerPadding: Dp = 3.dp
    val labelPadding: Dp = 3.dp

    fun labelStyle(selected: Boolean) = TextStyle(
        fontFamily = GolosTextFontFamily, fontSize = 13.sp, lineHeight = 16.sp, letterSpacing = (-0.1).sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
    )

    /** Width each label may take in a switch [width] wide. */
    fun labelWidth(width: Dp, count: Int): Dp = (width - outerPadding * 2) / count - labelPadding * 2
}

/** Segmented period switch with a sliding indicator; each segment is a ≥ 48 dp tab whose label never ellipsizes. */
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
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceCard).border(1.dp, colors.borderSubtle, shape).padding(WrappedTabMetrics.outerPadding)
    ) {
        Row(
            Modifier.fillMaxWidth().selectableGroup().drawBehind {
                val segment = size.width / options.size
                val radius = CornerRadius(minOf(size.height / 2f, 24.dp.toPx()))
                val index = if (layoutDirection == LayoutDirection.Rtl) options.size - 1 - position else position
                drawRoundRect(indicator, topLeft = Offset(segment * index, 0f), size = Size(segment, size.height), cornerRadius = radius)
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
                    FitText(
                        option.shortLabel(), WrappedTabMetrics.labelStyle(isSelected),
                        if (isSelected) colors.onAccent() else colors.textPrimary,
                        Modifier.padding(horizontal = WrappedTabMetrics.labelPadding).clearAndSetSemantics { },
                        minScale = 0.72f, textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

/**
 * Story banner: record-groove backdrop, a fan of the top sleeves, the period's minutes (counting up
 * with [reveal]) with hours, the listener type stamp and the "Play stories" button.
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
    val shape = RoundedCornerShape(colors.cardCornerRadius.coerceAtLeast(16.dp))
    val locale = LocalConfiguration.current.locales[0]
    val minutes = stats.totalListeningTimeMs / 60_000L
    val finalFigure = formatGroupedNumber(minutes, locale)
    val spokenMinutes = "${stringResource(R.string.wrapped_time_in_music)}: $finalFigure ${stringResource(R.string.wrapped_minutes_listening)}"
    val accent = WrappedPalette.displayAccent(colors)
    WrappedBackdrop(
        WrappedMotif.BANNER, animate,
        modifier.fillMaxWidth().clip(shape).border(1.dp, colors.borderSubtle, shape).testTag("wrapped-hero"),
        baseColor = colors.surfaceCard
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(top = 4.dp)) {
                    Text(stringResource(R.string.wrapped_stories_ready).uppercase(), style = WrappedType.kicker.copy(fontSize = 11.sp),
                        color = colors.textPrimary, modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(4.dp))
                    Text(timeframe.periodLabel(), style = WrappedType.serif(21.sp), color = colors.textPrimary)
                }
                SleeveFan(stats.topTracks.take(3).map { it.albumArtUri to (it.title to it.artist) }, size = 56.dp)
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spokenMinutes; testTag = "wrapped-hero-minutes" }) {
                FitText(formatGroupedNumber((minutes * reveal().coerceIn(0f, 1f)).roundToLong(), locale), WrappedType.numeral(78.sp), accent,
                    fitTo = finalFigure, minScale = 0.45f)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.wrapped_minutes_listening).uppercase(), style = WrappedType.micro, color = colors.textPrimary,
                    modifier = Modifier.weight(1f), maxLines = 2)
                Spacer(Modifier.width(10.dp))
                Text(durationLabel(minutes), style = LirixMobileTypography.titleMedium.copy(fontWeight = FontWeight.Bold), color = colors.textPrimary, maxLines = 1)
            }
            Spacer(Modifier.height(16.dp))
            HairlineRule()
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArchetypeStamp(stats.archetype, accent, Modifier.size(46.dp).rotate(-10f))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.wrapped_archetype_label).uppercase(), style = WrappedType.micro, color = colors.textPrimary)
                    Text(stats.archetype.title(), style = WrappedType.serif(19.sp), color = colors.textPrimary)
                }
            }
            if (storiesAvailable) {
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(colors.pillCornerRadius.coerceAtMost(26.dp)))
                        .background(colors.accentPrimary).clickable(role = Role.Button, onClick = onPlayStories)
                        .padding(horizontal = 16.dp, vertical = 10.dp).testTag("wrapped-play-stories"),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(30.dp).clip(CircleShape).background(colors.onAccent()), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = colors.accentPrimary, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.wrapped_stories_play), style = LirixMobileTypography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp),
                        color = colors.onAccent(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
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
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.accentPrimary.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = WrappedPalette.displayAccent(colors))
            }
            Text(text, style = LirixMobileTypography.bodyMedium, color = colors.textSecondary)
        }
    }
}
