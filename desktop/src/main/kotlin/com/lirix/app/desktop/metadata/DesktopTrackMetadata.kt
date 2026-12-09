package com.lirix.app.desktop.metadata

import com.lirix.app.analytics.WrappedStatsEngine
import com.lirix.app.feature.lyrics.AutomaticLookupEligibility
import com.lirix.app.metadata.MetadataOutcome
import com.lirix.app.metadata.ResolvedMetadata
import com.lirix.app.metadata.TrackMetadataResolver
import com.lirix.app.metadata.TrackQuery
import com.lirix.app.platform.logError
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.TrackMetadataDao
import com.lirix.app.storage.TrackMetadataEntity
import com.lirix.app.storage.TrackMetadataStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.prefs.Preferences

/**
 * Desktop user consent and optional personal Last.fm key for track metadata
 * (SPEC track_metadata_and_avatar_v1.md, LRX-04 slice 2).
 *
 * Off by default: nothing leaves the machine until the user explicitly turns it on (AGENTS §9).
 */
class DesktopTrackMetadataSettings(
    private val preferences: Preferences = Preferences.userRoot().node("com/lirix/desktop/track_metadata")
) {
    private val _enabled = MutableStateFlow(preferences.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _lastFmKey = MutableStateFlow(preferences.get(KEY_LASTFM, "").orEmpty())
    val lastFmKey: StateFlow<String> = _lastFmKey.asStateFlow()

    fun setEnabled(value: Boolean) {
        preferences.putBoolean(KEY_ENABLED, value)
        _enabled.value = value
    }

    fun setLastFmKey(value: String) {
        val clean = value.trim()
        require(clean.isEmpty() || TrackMetadataResolver.lastFmKeyPattern.matches(clean)) { "Invalid Last.fm key" }
        preferences.put(KEY_LASTFM, clean)
        _lastFmKey.value = clean
    }

    companion object {
        private const val KEY_ENABLED = "enabled"
        private const val KEY_LASTFM = "lastfm_key"
    }
}

/**
 * Opt-in Desktop metadata loader & manual genre coordinator (track_metadata_and_avatar_v1.md, LRX-04).
 *
 * Parity with Android `TrackMetadataCoordinator`:
 * - Only queries the single track currently playing after [listenDelayMs] (20 s), never the whole library.
 * - Hard rate cap of [maxPerHour] (30) lookups per rolling hour.
 * - Confirmed automatic answers are final; `NOT_FOUND` / `AMBIGUOUS` wait [retryAfterMs] (7 days).
 * - User-edited manual genres (`genre=user`) strictly take precedence over automatic lookups and
 *   survive both `NOT_FOUND`/`AMBIGUOUS` outcomes and downloaded cache clearing (AGENTS 7.1).
 * - Results are always written under the exact [TrackEntity.trackKey] captured before lookup (AGENTS 7.2).
 */
class DesktopTrackMetadataCoordinator(
    private val dao: TrackMetadataDao,
    private val enabled: () -> Boolean,
    private val lastFmKey: () -> String,
    private val resolve: suspend (TrackQuery, String?) -> MetadataOutcome,
    private val clock: () -> Long = System::currentTimeMillis,
    private val listenDelayMs: Long = 20_000L,
    private val maxPerHour: Int = 30,
    private val retryAfterMs: Long = 7L * 24 * 60 * 60 * 1000
) {
    private val recent = ArrayDeque<Long>()
    private var pending: Job? = null

    /** Returns the saved row when a lookup ran and produced a storable outcome; null when skipped/failed. */
    suspend fun lookup(track: TrackEntity, durationMs: Long): TrackMetadataEntity? {
        if (!enabled()) return null
        if (track.title.isBlank() || track.artist.isBlank() || !AutomaticLookupEligibility.isEligible(track.title, track.artist)) return null
        if (WrappedStatsEngine.isUnknownArtist(track.artist)) return null

        val stored = dao.get(track.trackKey)
        if (stored != null) {
            if (stored.hasConfirmedAutomaticResult()) return null
            if (stored.hasAutomaticLookupResult() && clock() - stored.fetchedAt < retryAfterMs) return null
        }
        if (!takeBudget()) return null

        val outcome = resolve(
            TrackQuery(track.title.trim(), track.artist.trim(), durationMs.coerceAtLeast(0L)),
            lastFmKey().takeIf { it.isNotBlank() }
        )
        // Consent may have been withdrawn while the network request was in flight: discard.
        if (!enabled()) return null

        val automatic = when (outcome) {
            is MetadataOutcome.Found -> outcome.metadata.toEntity(track.trackKey, clock())
            MetadataOutcome.NotFound -> TrackMetadataEntity(track.trackKey, TrackMetadataStatus.NOT_FOUND.name, fetchedAt = clock())
            MetadataOutcome.Ambiguous -> TrackMetadataEntity(track.trackKey, TrackMetadataStatus.AMBIGUOUS.name, fetchedAt = clock())
            MetadataOutcome.Unavailable -> return null
        }
        // Re-read before saving so a manual genre set while the lookup was in flight is never overwritten (AGENTS 7.1).
        val merged = TrackMetadataEntity.mergeWithAutomatic(dao.get(track.trackKey), automatic)
        dao.save(merged)
        return merged
    }

    /** Saves or clears a user-edited manual genre for [trackKey] (AGENTS 7.1, 7.2). */
    suspend fun saveManualGenre(trackKey: String, rawInput: String): TrackMetadataEntity? {
        val updated = TrackMetadataEntity.applyManualGenre(dao.get(trackKey), trackKey, rawInput, clock())
        if (updated == null) dao.deleteByKey(trackKey) else dao.save(updated)
        return updated
    }

    /** Clears downloaded catalogue cache while preserving every user-entered manual genre (AGENTS 7.1). */
    suspend fun clearDownloadedCache(): Int {
        var affected = 0
        dao.getAll().forEach { row ->
            val kept = TrackMetadataEntity.stripAutomaticCatalogData(row)
            if (kept == null) {
                affected += dao.deleteByKey(row.trackKey)
            } else if (kept != row) {
                dao.save(kept)
                affected++
            }
        }
        return affected
    }

    /** Schedules a delayed lookup for the actively playing track; cancels when paused, stopped or switched. */
    @Synchronized
    fun onPlaybackChanged(scope: CoroutineScope, track: TrackEntity?, isPlaying: Boolean, durationMs: Long) {
        pending?.cancel()
        pending = null
        if (!enabled() || !isPlaying || track == null) return
        val boundTrack = track
        pending = scope.launch(Dispatchers.IO) {
            try {
                delay(listenDelayMs)
                lookup(boundTrack, durationMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logError("DesktopTrackMetadata", "Metadata lookup failed", e)
            }
        }
    }

    @Synchronized
    fun cancelPending() {
        pending?.cancel()
        pending = null
    }

    @Synchronized
    private fun takeBudget(): Boolean {
        val now = clock()
        while (recent.isNotEmpty() && now - recent.first() >= 60 * 60_000L) recent.removeFirst()
        if (recent.size >= maxPerHour) return false
        recent.addLast(now)
        return true
    }

    companion object {
        fun create(
            dao: TrackMetadataDao,
            settings: DesktopTrackMetadataSettings,
            resolver: TrackMetadataResolver = TrackMetadataResolver()
        ): DesktopTrackMetadataCoordinator = DesktopTrackMetadataCoordinator(
            dao = dao,
            enabled = { settings.enabled.value },
            lastFmKey = { settings.lastFmKey.value },
            resolve = { query, key -> resolver.resolve(query, key) }
        )

        fun ResolvedMetadata.toEntity(trackKey: String, now: Long) = TrackMetadataEntity(
            trackKey = trackKey,
            status = TrackMetadataStatus.FOUND.name,
            genres = TrackMetadataEntity.join(genres),
            releaseYear = releaseYear,
            durationMs = durationMs,
            isrc = isrc,
            bpm = features?.bpm,
            musicalKey = features?.musicalKey,
            musicalMode = features?.musicalMode,
            energy = features?.energy,
            valence = features?.valence,
            danceability = features?.danceability,
            acousticness = features?.acousticness,
            instrumentalness = features?.instrumentalness,
            liveness = features?.liveness,
            speechiness = features?.speechiness,
            loudnessDb = features?.loudnessDb,
            tags = TrackMetadataEntity.join(tags),
            sources = sources.entries.joinToString(";") { "${it.key}=${it.value}" },
            fetchedAt = now
        )
    }
}
