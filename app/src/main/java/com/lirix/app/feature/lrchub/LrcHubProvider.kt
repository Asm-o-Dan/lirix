package com.lirix.app.feature.lrchub

import com.lirix.app.feature.LyricsProvider
import com.lirix.app.feature.LyricsResult
import com.lirix.app.feature.LyricsSourceIds
import com.lirix.app.lrchub.LrcHubClient
import com.lirix.app.lrchub.LrcHubFingerprint
import com.lirix.app.lrchub.LrcHubHealth
import com.lirix.app.lrchub.LrcHubReportReason
import com.lirix.app.lrchub.LrcHubReportResult
import com.lirix.app.lrchub.LrcHubResult
import com.lirix.app.lrchub.LrcHubError
import com.lirix.app.lrchub.LrcHubSubmitResult
import com.lirix.app.lrchub.LrcHubTransport
import com.lirix.app.lrchub.LrcHubUrlPolicy
import com.lirix.app.lrchub.LrcHubValidator
import com.lirix.app.lrchub.LrcHubVoteResult
import com.lirix.app.feature.lyrics.ContentRejector
import com.lirix.app.feature.lyrics.RejectionOutcome
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.ContentRejection
import com.lirix.app.storage.LyricsAttribution
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.LyricsDao
import com.lirix.app.storage.LyricsRejectionEntity
import com.lirix.app.storage.LyricsSourceAttribution
import com.lirix.app.storage.TrackEntity
import kotlinx.coroutines.CancellationException

/** Source id of one community LRC entry: `community:lrc-hub:<32 hex>`. */
fun lrcHubSourceId(entryId: String): String = LyricsSourceIds.LRC_HUB_PREFIX + entryId

/** The entry id inside a community LRC source id, or null for any other source. */
fun parseLrcHubEntryId(sourceId: String?): String? =
    sourceId?.takeIf { it.startsWith(LyricsSourceIds.LRC_HUB_PREFIX) }
        ?.removePrefix(LyricsSourceIds.LRC_HUB_PREFIX)
        ?.takeIf(LrcHubValidator::isEntryId)

/** The hub entry whose words this cache row shows, or null (manual words are never a hub entry). */
fun lrcHubEntryIdOf(cache: LyricsCacheEntity?): String? = parseLrcHubEntryId(ContentRejection.lyricsSource(cache))

/** Length of the recording now playing when it is this track, else 0 (unknown). Never a listening total. */
fun livePlaybackDurationMs(track: TrackEntity): Long {
    val snapshot = com.lirix.app.ingestion.MediaSessionCollector.livePlaybackFlow.value ?: return 0L
    return if (snapshot.title == track.title && snapshot.artist == track.artist) snapshot.durationMs.coerceAtLeast(0L) else 0L
}

/**
 * Community LRC as an automatic source, between the user's site rules and LRCLIB.
 *
 * Without the switch on and an allowed https address it returns "nothing" with no network at all.
 * A lookup sends only the track fingerprint and duration; every entry is validated again by the
 * client, and entries this track rejected or this device reported are skipped.
 */
class LrcHubLyricsProvider(
    private val settings: LrcHubSettings,
    private val clientFactory: (origin: String) -> LrcHubClient = { origin -> LrcHubClient(origin, LrcHubHttpTransport()) },
    private val durationMsProvider: (TrackEntity) -> Long = ::livePlaybackDurationMs
) : LyricsProvider {

    override suspend fun getLyrics(track: TrackEntity): LyricsResult = getLyrics(track, emptySet(), false)

    override suspend fun getLyrics(track: TrackEntity, rejectedSourceIds: Set<String>, forceNetwork: Boolean): LyricsResult {
        val origin = settings.activeOrigin() ?: return nothing()
        if (!LrcHubFingerprint.canIdentify(track.artist, track.title)) return nothing()
        val result = try {
            clientFactory(origin).lookup(track.artist, track.title, durationMsProvider(track))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { return nothing() }
        val entries = (result as? LrcHubResult.Ok)?.value ?: return nothing()
        val reported = settings.reportedIds.value
        val entry = entries.firstOrNull { lrcHubSourceId(it.id) !in rejectedSourceIds && it.id !in reported } ?: return nothing()
        val sourceId = lrcHubSourceId(entry.id)
        val attribution = LyricsSourceAttribution(sourceId, origin, "key:${entry.author}")
        return LyricsResult(
            hasLyrics = true,
            lyricsText = entry.lrcText,
            source = SOURCE_NAME,
            syncedLyrics = entry.lrcText,
            plainLyrics = LrcHubValidator.syncedToPlain(entry.lrcText),
            sourceId = sourceId,
            sourceAttributionJson = LyricsAttribution(lyrics = attribution).encode()
        )
    }

    private fun nothing() = LyricsResult(false, "", SOURCE_NAME, sourceId = LyricsSourceIds.NONE)

    companion object {
        const val SOURCE_NAME = "LRC Hub"

        /** The provider for background lookups, or null when the application has not installed the settings. */
        fun fromInstalledSettings(): LrcHubLyricsProvider? = LrcHubSettings.current()?.let { LrcHubLyricsProvider(it) }
    }
}

/**
 * The write side (publish, like, report). Each call reads the switch and the address again and
 * signs with this device's key, created on the first write. The caller captures the track and the
 * entry id at the tap, so a track change during the request cannot redirect it.
 */
class LrcHubActions(
    private val settings: LrcHubSettings,
    private val transport: LrcHubTransport = LrcHubHttpTransport()
) {
    private fun client(): LrcHubClient? = settings.activeOrigin()?.let { origin ->
        LrcHubClient(origin, transport, identity = { settings.getOrCreateIdentity() })
    }

    suspend fun publish(artist: String, title: String, durationMs: Long, lrcText: String): LrcHubResult<LrcHubSubmitResult> =
        client()?.submit(artist, title, durationMs, lrcText) ?: LrcHubResult.Failed(LrcHubError.NotConfigured)

    suspend fun setLiked(entryId: String, like: Boolean): LrcHubResult<LrcHubVoteResult> {
        val result = client()?.vote(entryId, like) ?: return LrcHubResult.Failed(LrcHubError.NotConfigured)
        if (result is LrcHubResult.Ok) settings.markLiked(entryId, result.value.liked)
        return result
    }

    /** Marks the entry reported on this device whatever the server answers, so it is not offered again. */
    suspend fun report(entryId: String, reason: LrcHubReportReason): LrcHubResult<LrcHubReportResult> {
        settings.markReported(entryId)
        return client()?.report(entryId, reason) ?: LrcHubResult.Failed(LrcHubError.NotConfigured)
    }

    /** Checks the typed address; only while the switch is on, so nothing is sent before the user opts in. */
    suspend fun check(rawUrl: String): LrcHubResult<LrcHubHealth> {
        if (!settings.enabled.value) return LrcHubResult.Failed(LrcHubError.NotConfigured)
        val origin = LrcHubUrlPolicy.normalize(rawUrl) ?: return LrcHubResult.Failed(LrcHubError.NotConfigured)
        return LrcHubClient(origin, transport).health()
    }
}

/** A community LRC action bound at the tap: the track and the entry, never whatever plays when the answer comes. */
data class CommunityLrcTarget(val trackKey: String, val title: String, val artist: String, val entryId: String)

/**
 * Hides one community entry for one track after a report. When the stored words are that entry they
 * go through the normal "wrong lyrics" path (rejected, replaced by the next source); otherwise only
 * the rejection is recorded, so the entry is never offered for this track again. Words the user
 * wrote are never touched (ContentRejection treats them as not rejectable).
 */
class CommunityLrcRejector(
    private val lyricsDao: LyricsDao,
    private val rejector: ContentRejector,
    private val clock: () -> Long = System::currentTimeMillis
) {
    suspend fun reject(trackKey: String, entryId: String): RejectionOutcome? {
        if (!LrcHubValidator.isEntryId(entryId)) return null
        val sourceId = lrcHubSourceId(entryId)
        if (ContentRejection.lyricsSource(lyricsDao.getLyrics(trackKey)) == sourceId) {
            val outcome = rejector.reject(trackKey, chords = false)
            if (outcome !is RejectionOutcome.NotAvailable) return outcome
        }
        if (sourceId !in lyricsDao.getRejectedSourceIds(trackKey)) lyricsDao.insertRejection(LyricsRejectionEntity(trackKey, sourceId, clock()))
        return null
    }

    companion object {
        fun forDb(db: AppDatabase, networkUsable: () -> Boolean) =
            CommunityLrcRejector(db.lyricsDao(), ContentRejector.forDb(db, networkUsable))
    }
}
