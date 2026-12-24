package com.lirix.app.ui.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.feature.share.ShareManager
import com.lirix.app.storage.AchievementEntity
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.launch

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
 * Stateless layout of «Итоги»: one page of the approved mockup that ends exactly at the bottom
 * navigation. Period tabs, the total with the turntable, three main tracks, the rhythm of the day
 * in the free height, achievements and sharing. Everything deeper lives in the stories and in the
 * achievements sheet. The page scrolls only where it cannot fit (landscape, large type).
 *
 * The stories share their own slides as images ([onShareStory] overrides the system share sheet);
 * [onShare] receives the stories of the period when the footer button is tapped.
 */
@Composable
internal fun WrappedScreenContent(
    state: WrappedScreenState,
    onTimeframeSelected: (AnalyticsTimeframe) -> Unit,
    onShare: (WrappedStoryContent) -> Unit,
    reveal: () -> Float,
    modifier: Modifier = Modifier,
    motion: WrappedStoryMotion = rememberWrappedStoryMotion(),
    onShareStory: ((List<ImageBitmap>) -> Unit)? = null,
    nowPlaying: WrappedNowPlaying? = null,
    onTogglePlayback: (() -> Unit)? = null,
    onOpenTrack: ((String) -> Unit)? = null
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
        state.metadataEnabled, onDismiss = { achievementsOpen = false }, facts = AchievementFacts.of(stats, state.sound))

    BoxWithConstraints(modifier.fillMaxSize().background(colors.appBackground)) {
        val viewport = maxHeight
        FillingColumn(
            Modifier.testTag("wrapped-screen").verticalScroll(rememberScrollState()).heightIn(min = viewport),
            minFill = 176.dp
        ) {
            OverviewHeader(state.timeframe, onTimeframeSelected, animate = motion.animate)
            val listening = stats?.takeIf { it.hasListening() }
            if (listening == null) {
                Box(Modifier.fillsTheRest().fillMaxWidth().padding(horizontal = 40.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(if (stats == null) R.string.wrapped_gathering_stats else R.string.wrapped_empty_stats),
                        style = OverviewType.body, color = colors.textSecondary, textAlign = TextAlign.Center
                    )
                }
            } else {
                Column {
                    OverviewTotals(
                        listening, storyContent?.slides?.size ?: 0, nowPlaying, reveal, motion.animate,
                        onPlayStories = { openStory = storyContent }, onTogglePlayback = onTogglePlayback
                    )
                    SoftRule()
                    if (listening.topTracks.isNotEmpty()) {
                        OverviewTopTracks(listening.topTracks, nowPlaying?.trackKey, onOpenTrack)
                        SoftRule()
                    }
                }
                OverviewRhythm(listening.hourlyListeningMs, reveal, Modifier.fillsTheRest())
            }
            Column {
                SoftRule(Modifier.padding(horizontal = OverviewMargin))
                OverviewFooter(
                    state.unlockedAchievements, state.totalAchievements,
                    achievementsAvailable = state.achievementGroups.isNotEmpty(), shareEnabled = storyContent != null,
                    onAchievements = { achievementsOpen = true }, onShare = { storyContent?.let(onShare) }
                )
            }
        }
    }
}
