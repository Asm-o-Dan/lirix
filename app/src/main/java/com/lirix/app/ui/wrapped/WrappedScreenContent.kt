package com.lirix.app.ui.wrapped

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import com.lirix.app.feature.share.ShareManager
import kotlinx.coroutines.launch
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
import com.lirix.app.ui.components.EditorialLedgerRow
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
 * Stateless layout of «Итоги»: sticky header (title and period tabs), story banner, spotlight and
 * leaders, rhythm, sound, the saved-lyrics line, export and a compact achievements summary whose
 * full catalogue opens in a sheet. Opens the stories deck itself, which shares its own slides as
 * images ([onShareStory] overrides the system share sheet); [onShare] is the poster export button.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WrappedScreenContent(
    state: WrappedScreenState,
    onTimeframeSelected: (AnalyticsTimeframe) -> Unit,
    onShare: () -> Unit,
    reveal: () -> Float,
    modifier: Modifier = Modifier,
    motion: WrappedStoryMotion = rememberWrappedStoryMotion(),
    onShareStory: ((List<ImageBitmap>) -> Unit)? = null
) {
    val colors = LirixThemeTokens.colors
    val stats = state.stats
    val periodLabel = state.timeframe.periodLabel()
    val storyContent = remember(state.timeframe, periodLabel, stats, state.sound, state.metadataEnabled) {
        WrappedStoryContent.of(state.timeframe, periodLabel, stats, state.sound, state.metadataEnabled)
    }
    var openStory by remember { mutableStateOf<WrappedStoryContent?>(null) }
    val shareContext = LocalContext.current
    val shareScope = rememberCoroutineScope()
    val chooserTitle = stringResource(R.string.wrapped_story_share_chooser)
    openStory?.let { story ->
        // The story shares its own slides as images; the deck stays open behind the share sheet.
        WrappedStoryDialog(story, motion = motion, onClose = { openStory = null }, onShare = { images ->
            if (onShareStory != null) onShareStory(images)
            else shareScope.launch { ShareManager.shareImages(shareContext, images.map { it.asAndroidBitmap() }, chooserTitle) }
        })
    }
    var achievementsOpen by rememberSaveable { mutableStateOf(false) }
    if (achievementsOpen) WrappedAchievementsSheet(state.achievementGroups, state.unlockedAchievements, state.totalAchievements,
        state.metadataEnabled, onDismiss = { achievementsOpen = false })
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
                    color = colors.textPrimary, modifier = Modifier.fillMaxWidth().semantics { heading() }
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

        // How the selected period sounded: mood, genres, decades, records.
        state.sound?.let { summary -> item(key = "sound") { WrappedSoundSection(summary, state.metadataEnabled) } }

        // The one fact no other block shows: how many of the period's tracks have saved lyrics.
        if (stats != null && stats.hasListening()) item(key = "lyrics-coverage") { SavedLyricsLine(stats) }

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

        // Achievements: a compact summary here; the full catalogue opens in its own sheet.
        if (state.achievementGroups.isNotEmpty()) item(key = "achievements") {
            WrappedAchievementsCard(state.achievementGroups, state.unlockedAchievements, state.totalAchievements,
                onOpen = { achievementsOpen = true })
        }
    }
}

/** Saved-lyrics coverage of the period as one hairline-ruled ledger line, no card. */
@Composable
private fun SavedLyricsLine(stats: WrappedStats) {
    val colors = LirixThemeTokens.colors
    val withLyrics = (stats.uniqueTracksCount * stats.lyricsCoverageRatio).roundToInt().coerceIn(0, stats.uniqueTracksCount)
    val label = stringResource(R.string.wrapped_fact_saved_lyrics)
    val value = stringResource(R.string.wrapped_saved_lyrics_share, withLyrics, stats.uniqueTracksCount)
    Column(Modifier.fillMaxWidth().testTag("wrapped-lyrics-coverage")) {
        HairlineRule(color = colors.borderSubtle)
        EditorialLedgerRow(label, value, spoken = "$label: $value", modifier = Modifier.padding(vertical = 6.dp))
        HairlineRule(color = colors.borderSubtle)
    }
}
