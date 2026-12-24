package com.lirix.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.GamificationEngine
import com.lirix.app.analytics.SoundAchievements
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.SoundSummaryEngine
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.analytics.WrappedStatsEngine
import com.lirix.app.storage.AchievementEntity
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.share.StoriesShareDialog
import com.lirix.app.ui.wrapped.WrappedNowPlaying
import com.lirix.app.ui.wrapped.WrappedScreenContent
import com.lirix.app.ui.wrapped.WrappedScreenState
import com.lirix.app.ui.wrapped.WrappedStoryContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-level in-memory snapshot cache for «Итоги» so switching to the Wrapped tab renders
 * immediately on Frame 0 instead of flashing an empty state while Room queries and analytics run.
 */
internal object WrappedScreenSnapshotCache {
    private val soundAchievementsSeeded = AtomicBoolean(false)

    @Volatile
    private var statsByTimeframe: Map<AnalyticsTimeframe, WrappedStats> = emptyMap()

    @Volatile
    private var soundByTimeframe: Map<AnalyticsTimeframe, SoundSummary> = emptyMap()

    @Volatile
    private var evaluatedAchievements: List<AchievementEntity> = emptyList()

    fun stats(timeframe: AnalyticsTimeframe): WrappedStats? = statsByTimeframe[timeframe]

    fun sound(timeframe: AnalyticsTimeframe): SoundSummary? = soundByTimeframe[timeframe]

    fun achievements(): List<AchievementEntity> = evaluatedAchievements

    fun putStats(timeframe: AnalyticsTimeframe, stats: WrappedStats) {
        statsByTimeframe = statsByTimeframe + (timeframe to stats)
    }

    fun putSound(timeframe: AnalyticsTimeframe, sound: SoundSummary) {
        soundByTimeframe = soundByTimeframe + (timeframe to sound)
    }

    fun putAchievements(achievements: List<AchievementEntity>) {
        evaluatedAchievements = achievements
    }

    suspend fun seedSoundAchievementsOnce(db: AppDatabase) {
        if (!soundAchievementsSeeded.compareAndSet(false, true)) return
        withContext(Dispatchers.IO) {
            db.achievementDao().insertAll(SoundAchievements.definitions())
        }
    }

    /**
     * One-shot background warmup for the default timeframe so even the very first visit to
     * «Итоги» after app launch has stats ready on Frame 0.
     */
    suspend fun prewarm(db: AppDatabase, timeframe: AnalyticsTimeframe = AnalyticsTimeframe.MONTH) {
        if (stats(timeframe) != null) return
        runCatching {
            seedSoundAchievementsOnce(db)
            val (tracks, sessions, rawAchievements, metadata) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val tracksDeferred = async { db.musicDao().observeRecentTracks().first() }
                    val sessionsDeferred = async { db.musicDao().observeAllSessions().first() }
                    val achievementsDeferred = async { db.achievementDao().observeAchievements().first() }
                    val metadataDeferred = async { db.trackMetadataDao().observeAllFound().first() }
                    PrewarmSnapshot(
                        tracks = tracksDeferred.await(),
                        sessions = sessionsDeferred.await(),
                        rawAchievements = achievementsDeferred.await(),
                        metadata = metadataDeferred.await()
                    )
                }
            }
            val nowMs = System.currentTimeMillis()
            withContext(Dispatchers.Default) {
                val stats = WrappedStatsEngine.calculateStats(
                    tracks = tracks,
                    sessions = sessions,
                    timeframe = timeframe,
                    referenceTimestampMs = nowMs
                )
                val sound = SoundSummaryEngine.build(tracks, sessions, metadata, timeframe, nowMs)
                val achievements = GamificationEngine.checkAchievements(rawAchievements, tracks, sessions, metadata)
                putStats(timeframe, stats)
                putSound(timeframe, sound)
                putAchievements(achievements)
            }
        }
    }

    private data class PrewarmSnapshot(
        val tracks: List<com.lirix.app.storage.TrackEntity>,
        val sessions: List<com.lirix.app.storage.ListeningSessionEntity>,
        val rawAchievements: List<AchievementEntity>,
        val metadata: List<com.lirix.app.storage.TrackMetadataEntity>
    )
}

/**
 * Theme-aware listening summary with a screen-owned, system-scaled reveal animation.
 * Collects data; the layout, the stories and their sharing live in [WrappedScreenContent].
 * [current] is the song of the mini-player: its record lies on the turntable.
 */
@Composable
internal fun WrappedScreen(
    current: CurrentTrack? = null,
    onTogglePlayback: (() -> Unit)? = null,
    onOpenTrack: ((TrackEntity) -> Unit)? = null
) {
    val context = LocalContext.current
    val db = remember(context) { AppDatabase.getInstance(context) }

    val tracksFlow = remember(db) { db.musicDao().observeRecentTracks() }
    val sessionsFlow = remember(db) { db.musicDao().observeAllSessions() }
    val achievementsFlow = remember(db) { db.achievementDao().observeAchievements() }
    val metadataFlow = remember(db) { db.trackMetadataDao().observeAllFound() }

    val tracks by tracksFlow.collectAsStateWithLifecycle(initialValue = null)
    val sessions by sessionsFlow.collectAsStateWithLifecycle(initialValue = null)
    val rawAchievements by achievementsFlow.collectAsStateWithLifecycle(initialValue = null)
    val metadata by metadataFlow.collectAsStateWithLifecycle(initialValue = null)
    val metadataEnabled by remember(context) { com.lirix.app.feature.metadata.TrackMetadataSettings.of(context) }.enabled.collectAsStateWithLifecycle()

    var selectedTimeframe by rememberSaveable { mutableStateOf(AnalyticsTimeframe.MONTH) }
    var calculatedStats by remember(selectedTimeframe) {
        mutableStateOf(WrappedScreenSnapshotCache.stats(selectedTimeframe)?.let { selectedTimeframe to it })
    }
    var soundSummary by remember(selectedTimeframe) {
        mutableStateOf(WrappedScreenSnapshotCache.sound(selectedTimeframe)?.let { selectedTimeframe to it })
    }
    var evaluatedAchievements by remember {
        mutableStateOf(WrappedScreenSnapshotCache.achievements())
    }

    // Seed sound achievements at most once per process so visiting «Итоги» never triggers Room writes.
    LaunchedEffect(db) {
        WrappedScreenSnapshotCache.seedSoundAchievementsOnce(db)
    }
    val calendarPeriod by remember { com.lirix.app.analytics.calendarPeriodChanges() }
        .collectAsStateWithLifecycle(initialValue = com.lirix.app.analytics.calendarPeriodTick())

    val stats = calculatedStats?.takeIf { it.first == selectedTimeframe }?.second
    val reveal = remember(selectedTimeframe) {
        Animatable(if (WrappedScreenSnapshotCache.stats(selectedTimeframe) != null) 1f else 0f)
    }
    // Screen-owned: scrolling, theme changes and cached revisits stay crisp without replaying the reveal.
    LaunchedEffect(selectedTimeframe, stats != null) {
        if (stats != null && reveal.value < 1f) {
            reveal.snapTo(0f)
            // Compose applies the system animation duration scale, including immediate completion at 0.
            reveal.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
        }
    }
    // Captured when "Share" is tapped, so live updates cannot reshuffle the pictures.
    var sharing by remember { mutableStateOf<WrappedStoryContent?>(null) }
    sharing?.let { StoriesShareDialog(it, onClose = { sharing = null }) }

    LaunchedEffect(selectedTimeframe, tracks, sessions, calendarPeriod) {
        val loadedTracks = tracks ?: return@LaunchedEffect
        val loadedSessions = sessions ?: return@LaunchedEffect
        val period = selectedTimeframe
        val result = withContext(Dispatchers.Default) {
            WrappedStatsEngine.calculateStats(
                tracks = loadedTracks,
                sessions = loadedSessions,
                timeframe = period,
                referenceTimestampMs = System.currentTimeMillis()
            )
        }
        WrappedScreenSnapshotCache.putStats(period, result)
        calculatedStats = period to result
    }

    LaunchedEffect(selectedTimeframe, tracks, sessions, metadata, calendarPeriod) {
        val loadedTracks = tracks ?: return@LaunchedEffect
        val loadedSessions = sessions ?: return@LaunchedEffect
        val loadedMetadata = metadata ?: return@LaunchedEffect
        val period = selectedTimeframe
        val result = withContext(Dispatchers.Default) {
            SoundSummaryEngine.build(loadedTracks, loadedSessions, loadedMetadata, period, System.currentTimeMillis())
        }
        WrappedScreenSnapshotCache.putSound(period, result)
        soundSummary = period to result
    }

    LaunchedEffect(rawAchievements, tracks, sessions, metadata) {
        val loadedAchievements = rawAchievements ?: return@LaunchedEffect
        val loadedTracks = tracks ?: return@LaunchedEffect
        val loadedSessions = sessions ?: return@LaunchedEffect
        val loadedMetadata = metadata ?: return@LaunchedEffect
        val evaluated = withContext(Dispatchers.Default) {
            GamificationEngine.checkAchievements(loadedAchievements, loadedTracks, loadedSessions, loadedMetadata)
        }
        WrappedScreenSnapshotCache.putAchievements(evaluated)
        evaluatedAchievements = evaluated
    }
    val achievementGroups = remember(evaluatedAchievements) { com.lirix.app.ui.wrapped.achievementGroups(evaluatedAchievements) }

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
        onShare = { sharing = it },
        reveal = { reveal.value },
        nowPlaying = current?.let {
            WrappedNowPlaying(it.track.trackKey, it.track.title, it.track.artist, it.track.albumArtUri, it.isPlaying)
        },
        onTogglePlayback = onTogglePlayback,
        onOpenTrack = onOpenTrack?.let { open -> { key -> tracks?.firstOrNull { it.trackKey == key }?.let(open) } }
    )
}
