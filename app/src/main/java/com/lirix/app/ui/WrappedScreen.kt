package com.lirix.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.GamificationEngine
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.analytics.WrappedStatsEngine
import com.lirix.app.feature.share.PosterArtworkLoader
import com.lirix.app.feature.share.PosterThemeSnapshot
import com.lirix.app.feature.share.ShareCardGenerator
import com.lirix.app.feature.share.WrappedShareSection
import com.lirix.app.storage.AchievementEntity
import com.lirix.app.storage.AppDatabase
import com.lirix.app.ui.components.ShareFormatDialog
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.wrapped.WrappedScreenContent
import com.lirix.app.ui.wrapped.WrappedScreenState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Theme-aware listening summary with a screen-owned, system-scaled reveal animation.
 * Collects data and owns the poster export; the layout and the stories live in [WrappedScreenContent].
 */
@Composable
fun WrappedScreen() {
    val lirixColors = LirixThemeTokens.colors
    val context = LocalContext.current
    val db = remember { AppDatabase.getInstance(context) }

    val tracks by db.musicDao().observeRecentTracks().collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by db.musicDao().observeAllSessions().collectAsStateWithLifecycle(initialValue = emptyList())
    val rawAchievements by db.achievementDao().observeAchievements().collectAsStateWithLifecycle(initialValue = emptyList())
    val metadata by remember { db.trackMetadataDao().observeAllFound() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val metadataEnabled by remember { com.lirix.app.feature.metadata.TrackMetadataSettings.of(context) }.enabled.collectAsStateWithLifecycle()
    var soundSummary by remember { mutableStateOf<Pair<AnalyticsTimeframe, com.lirix.app.analytics.SoundSummary>?>(null) }
    // Achievements added after the database was created are seeded here; existing rows are never replaced.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { db.achievementDao().insertAll(com.lirix.app.analytics.SoundAchievements.definitions()) }
    }
    val calendarPeriod by remember { com.lirix.app.analytics.calendarPeriodChanges() }
        .collectAsStateWithLifecycle(initialValue = com.lirix.app.analytics.calendarPeriodTick())

    var selectedTimeframe by rememberSaveable { mutableStateOf(AnalyticsTimeframe.MONTH) }
    var calculatedStats by remember { mutableStateOf<Pair<AnalyticsTimeframe, WrappedStats>?>(null) }
    val stats = calculatedStats?.takeIf { it.first == selectedTimeframe }?.second
    val reveal = remember(selectedTimeframe) { Animatable(0f) }
    // Screen-owned: scrolling, theme changes and live statistics must not replay the reveal.
    LaunchedEffect(selectedTimeframe, stats != null) {
        if (stats != null) {
            reveal.snapTo(0f)
            // Compose applies the system animation duration scale, including immediate completion at 0.
            reveal.animateTo(1f, tween(durationMillis = 1500, easing = LinearEasing))
        }
    }
    var evaluatedAchievements by remember { mutableStateOf<List<AchievementEntity>>(emptyList()) }
    var showShareDialog by remember { mutableStateOf(false) }

    if (showShareDialog && stats != null) {
        val currentStats = remember { stats!! }
        val exportTimeframe = remember { selectedTimeframe }
        val exportTheme = remember { PosterThemeSnapshot.fromColors(lirixColors) }
        val posterLabels = remember { com.lirix.app.feature.share.PosterTextSnapshot.from(context) }
        val exportLabels = remember {
            com.lirix.app.feature.share.animation.CounterRollLabels(
                header = context.getString(R.string.animated_summary_header),
                minutes = context.getString(R.string.animated_summary_minutes),
                tracks = context.getString(R.string.animated_summary_tracks),
                artists = context.getString(R.string.animated_summary_artists),
                topTracks = context.getString(R.string.animated_summary_top_tracks),
                plays = context.getString(R.string.animated_summary_plays)
            )
        }
        ShareFormatDialog(
            onDismissRequest = { showShareDialog = false },
            animatorProvider = {
                val palette = com.lirix.app.feature.share.animation.ThemeAnimationPalette.fromColors(lirixColors)
                val timeframeStr = when (exportTimeframe) {
                    com.lirix.app.analytics.AnalyticsTimeframe.WEEK -> context.getString(R.string.wrapped_period_week)
                    com.lirix.app.analytics.AnalyticsTimeframe.MONTH -> context.getString(R.string.wrapped_period_month)
                    com.lirix.app.analytics.AnalyticsTimeframe.TODAY -> context.getString(R.string.wrapped_period_today)
                    com.lirix.app.analytics.AnalyticsTimeframe.ALL_TIME -> context.getString(R.string.wrapped_period_all_time)
                }
                com.lirix.app.feature.share.animation.CounterRollAnimator(
                    palette = palette,
                    totalMinutes = (currentStats.totalListeningTimeMs / 60000).toInt(),
                    uniqueTracks = currentStats.uniqueTracksCount,
                    uniqueArtists = currentStats.uniqueArtistsCount,
                    periodLabel = timeframeStr,
                    topTracks = currentStats.topTracks.take(3).map { Triple(it.title, it.artist, it.playCount) },
                    labels = exportLabels
                )
            },
            onFormatSelected = { format ->
                val artwork = currentStats.topTracks.associate { track ->
                    track.trackKey to PosterArtworkLoader.load(context, track.albumArtUri)
                }
                val cardBitmap = withContext(Dispatchers.Default) { ShareCardGenerator.generateWrappedCard(
                    context = context,
                    stats = currentStats,
                    timeframe = exportTimeframe,
                    format = format,
                    section = WrappedShareSection.FULL,
                    theme = exportTheme,
                    artworkByTrackKey = artwork,
                    labels = posterLabels
                ) }
                cardBitmap
            }
        )
    }

    LaunchedEffect(selectedTimeframe, tracks, sessions, calendarPeriod) {
        val period = selectedTimeframe
        val result = withContext(Dispatchers.Default) {
            WrappedStatsEngine.calculateStats(
                tracks = tracks,
                sessions = sessions,
                timeframe = period,
                referenceTimestampMs = System.currentTimeMillis()
            )
        }
        calculatedStats = period to result
    }

    LaunchedEffect(selectedTimeframe, tracks, sessions, metadata, calendarPeriod) {
        val period = selectedTimeframe
        soundSummary = period to withContext(Dispatchers.Default) {
            com.lirix.app.analytics.SoundSummaryEngine.build(tracks, sessions, metadata, period, System.currentTimeMillis())
        }
    }

    LaunchedEffect(rawAchievements, tracks, sessions, metadata) {
        withContext(Dispatchers.Default) {
            evaluatedAchievements = GamificationEngine.checkAchievements(rawAchievements, tracks, sessions, metadata)
        }
    }
    // Grouped by kind; inside a group completed ones first, then the closest to completion.
    val achievementGroups = remember(evaluatedAchievements) {
        evaluatedAchievements.groupBy { if (it.category in achievementCategoryOrder) it.category else "SPECIAL" }
            .mapValues { (_, list) ->
                list.sortedWith(compareByDescending<AchievementEntity> { it.isUnlocked }
                    .thenByDescending { it.currentProgress.toFloat() / it.maxProgress.coerceAtLeast(1) }.thenBy { it.id })
            }
    }

    val unlockedCount = evaluatedAchievements.count { it.isUnlocked }
    val totalCount = evaluatedAchievements.size.coerceAtLeast(1)

    WrappedScreenContent(
        state = WrappedScreenState(
            timeframe = selectedTimeframe,
            stats = stats,
            sound = soundSummary?.takeIf { it.first == selectedTimeframe }?.second,
            metadataEnabled = metadataEnabled,
            achievementGroups = achievementGroups,
            unlockedAchievements = unlockedCount,
            totalAchievements = totalCount
        ),
        onTimeframeSelected = { selectedTimeframe = it },
        onShare = { if (stats != null) showShareDialog = true },
        reveal = { reveal.value },
        profile = { ProfileCard(tracks) }
    )
}
