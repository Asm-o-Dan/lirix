package com.lirix.app.ui.wrapped

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.storage.AchievementEntity
import com.lirix.app.ui.WrappedSoundSection
import com.lirix.app.ui.achievementCategoryLabel
import com.lirix.app.ui.achievementCategoryOrder
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily
import kotlin.math.roundToInt

/** Everything the summary screen shows for the selected period; [stats] is null while it is calculated. */
internal data class WrappedScreenState(
    val timeframe: AnalyticsTimeframe,
    val stats: WrappedStats?,
    val sound: SoundSummary?,
    val metadataEnabled: Boolean,
    val achievementGroups: Map<String, List<AchievementEntity>>,
    val unlockedAchievements: Int,
    val totalAchievements: Int
)

/**
 * Stateless layout of «Итоги»: sticky period header, story banner, spotlight and leaders,
 * rhythm, profile, sound, facts, export and achievements. Opens the stories deck itself and
 * hands the export request to [onShare] after the deck is closed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WrappedScreenContent(
    state: WrappedScreenState,
    onTimeframeSelected: (AnalyticsTimeframe) -> Unit,
    onShare: () -> Unit,
    reveal: () -> Float,
    profile: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    motion: WrappedStoryMotion = rememberWrappedStoryMotion()
) {
    val colors = LirixThemeTokens.colors
    val stats = state.stats
    val periodLabel = state.timeframe.periodLabel()
    val storyContent = remember(state.timeframe, periodLabel, stats, state.sound, state.metadataEnabled) {
        WrappedStoryContent.of(state.timeframe, periodLabel, stats, state.sound, state.metadataEnabled)
    }
    var openStory by remember { mutableStateOf<WrappedStoryContent?>(null) }
    openStory?.let { story ->
        WrappedStoryDialog(story, motion = motion, onClose = { openStory = null }, onShare = { openStory = null; onShare() })
    }
    val rhythm = remember(stats) { stats?.let(::listeningRhythm) }

    LazyColumn(
        modifier.fillMaxSize().background(colors.appBackground).testTag("wrapped-screen"),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        stickyHeader(key = "header") {
            Column(
                Modifier.fillMaxWidth().background(colors.appBackground).padding(top = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.wrapped_screen_title),
                    style = LirixMobileTypography.titleLarge.copy(fontFamily = LiterataFontFamily, fontWeight = FontWeight.Bold),
                    color = colors.textPrimary, modifier = Modifier.semantics { heading() }
                )
                WrappedTimeframeSelector(state.timeframe, onTimeframeSelected, animate = motion.animate)
            }
        }

        when {
            stats == null -> item(key = "gathering") {
                Text(stringResource(R.string.wrapped_gathering_stats), style = LirixMobileTypography.bodyMedium, color = colors.textSecondary)
            }
            !stats.hasListening() -> item(key = "empty") { WrappedEmptyCard(stringResource(R.string.wrapped_empty_stats)) }
            else -> {
                item(key = "hero") {
                    WrappedHeroBanner(
                        stats = stats, timeframe = state.timeframe, reveal = reveal, animate = motion.animate,
                        storiesAvailable = storyContent != null, onPlayStories = { openStory = storyContent }
                    )
                }
                if (stats.topTracks.isNotEmpty()) item(key = "spotlight") { WrappedTopTrackSpotlight(stats, animate = motion.animate) }
                if (stats.topTracks.size >= 2 || stats.topArtists.isNotEmpty()) item(key = "leaders") { WrappedLeadersCard(stats, reveal) }
                rhythm?.let { item(key = "rhythm") { WrappedRhythmCard(it, reveal) } }
            }
        }

        // Local profile: avatar and genres, only from data that is really stored.
        item(key = "profile") { profile() }

        // How the selected period sounded: mood, genres, decades, records.
        state.sound?.let { summary -> item(key = "sound") { WrappedSoundSection(summary, state.metadataEnabled) } }

        if (stats != null) item(key = "facts") { FactsCard(stats) }

        item(key = "share") {
            val enabled = stats != null
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(colors.cardCornerRadius))
                    .background(if (enabled) colors.accentPrimary else colors.surfaceElevated)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onShare)
                    .padding(horizontal = 16.dp, vertical = 12.dp).testTag("wrapped-share"),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                val content = if (enabled) colors.onAccent() else colors.textSecondary
                Icon(Icons.Default.Share, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.wrapped_share_button), style = LirixMobileTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = content, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }

        item(key = "achievements-header") { WrappedAchievementsHeader(state.unlockedAchievements, state.totalAchievements) }
        if (!state.metadataEnabled && state.achievementGroups.containsKey("SOUND")) item(key = "achievements-sound-hint") {
            Text(stringResource(R.string.achievement_sound_needs_data), style = LirixMobileTypography.bodySmall, color = colors.textSecondary)
        }
        for (category in achievementCategoryOrder) {
            val group = state.achievementGroups[category] ?: continue
            item(key = "achievements-$category") {
                Text(
                    stringResource(R.string.achievement_group_title, achievementCategoryLabel(category), group.count { it.isUnlocked }, group.size),
                    style = LirixMobileTypography.labelLarge, color = colors.textSecondary,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading() }
                )
            }
            items(group, key = { it.id }) { WrappedAchievementRow(it) }
        }
    }
}

/** Honest facts: unique tracks and how many of them have saved lyrics. */
@Composable
private fun FactsCard(stats: WrappedStats) {
    val colors = LirixThemeTokens.colors
    val withLyrics = (stats.uniqueTracksCount * stats.lyricsCoverageRatio).roundToInt()
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(colors.cardCornerRadius)).background(colors.surfaceCard)
            .border(1.dp, colors.borderSubtle, RoundedCornerShape(colors.cardCornerRadius)).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FactRow(stringResource(R.string.wrapped_fact_unique_tracks), "${stats.uniqueTracksCount}")
        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.5f), thickness = 1.dp)
        FactRow(stringResource(R.string.wrapped_fact_saved_lyrics), stringResource(R.string.wrapped_saved_lyrics_count, withLyrics))
    }
}

@Composable
private fun FactRow(label: String, value: String) {
    val colors = LirixThemeTokens.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = LirixMobileTypography.bodyMedium, color = colors.textSecondary, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(16.dp))
        Text(value, style = LirixMobileTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
