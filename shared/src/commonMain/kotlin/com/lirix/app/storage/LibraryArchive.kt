package com.lirix.app.storage

import com.lirix.app.storage.blacklist.BlacklistRuleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.security.MessageDigest

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class LibrarySnapshot(
    val tracks: List<TrackEntity> = emptyList(), val sessions: List<ListeningSessionEntity> = emptyList(),
    val lyrics: List<LyricsCacheEntity> = emptyList(), val achievements: List<AchievementEntity> = emptyList(),
    val blacklist: List<BlacklistRuleEntity> = emptyList(), val sourceRules: List<CustomLyricsRuleEntity> = emptyList(),
    val rejections: List<LyricsRejectionEntity> = emptyList(),
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val trackMetadata: List<TrackMetadataEntity> = emptyList()
)
@Serializable
data class LibraryArchive(val version: Int = 2, val origin: String, val exportedAt: Long,
                          val data: LibrarySnapshot, val checksum: String)
data class LibraryMergePlan(val data: LibrarySnapshot, val newTracks: Int, val newSessions: Int,
                            val lyricConflicts: Int, val updatedTracks: Int)

object LibraryArchives {
    const val MAX_BYTES = 64 * 1024 * 1024
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private fun checksum(snapshot: LibrarySnapshot) = MessageDigest.getInstance("SHA-256")
        .digest(json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    fun encode(snapshot: LibrarySnapshot, origin: String): String {
        validate(snapshot)
        return json.encodeToString(LibraryArchive(origin = origin, exportedAt = System.currentTimeMillis(), data = snapshot, checksum = checksum(snapshot)))
    }
    fun decode(text: String): LibraryArchive {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Архив больше 64 МБ" }
        val archive = json.decodeFromString<LibraryArchive>(text)
        require(archive.version in 1..2) { "Неподдерживаемая версия архива" }
        validate(archive.data)
        require(archive.checksum.equals(checksum(archive.data), true)) { "Контрольная сумма архива не совпадает" }
        return archive
    }
    private val validMetadataStatuses = TrackMetadataStatus.entries.map { it.name }.toSet()
    private fun validate(data: LibrarySnapshot) {
        require(data.tracks.size <= 100_000 && data.sessions.size <= 500_000 && data.lyrics.size <= 100_000 && data.trackMetadata.size <= 100_000) { "Слишком много записей в архиве" }
        require(data.tracks.all { it.trackKey.isNotBlank() && it.trackKey.length <= 256 && it.title.isNotBlank() && it.playCount >= 0 && it.totalDurationMs >= 0 }) { "Некорректные треки в архиве" }
        require(data.sessions.all { it.trackKey.isNotBlank() && it.durationMs >= 0 && it.endTimeMs >= it.startTimeMs }) { "Некорректные сессии в архиве" }
        require(data.sourceRules.all { it.ruleJson.length <= 500_000 }) { "Слишком большое правило источника" }
        require(data.trackMetadata.all { it.trackKey.isNotBlank() && it.trackKey.length <= 256 && it.status in validMetadataStatuses && it.sources.length <= 512 && (it.genres?.length ?: 0) <= 512 }) { "Некорректные метаданные треков в архиве" }
    }
    private const val NOTES_SEPARATOR = "\n\n── С другого устройства ──\n"
    fun mergeNotes(local: String, incoming: String): String = (local.split(NOTES_SEPARATOR) + incoming.split(NOTES_SEPARATOR))
        .filter { it.isNotBlank() }.distinct().joinToString(NOTES_SEPARATOR)
    /** The newest explicit user choice wins; without one, the automatic union is kept (SPEC-MEDIA-FAV-01 D3). */
    internal fun mergeFavorite(local: TrackEntity?, incoming: TrackEntity): Pair<Boolean, Long?> {
        if (local == null) return incoming.isFavorite to incoming.favoriteUserSetAt
        val localAt = local.favoriteUserSetAt
        val incomingAt = incoming.favoriteUserSetAt
        return when {
            localAt != null && incomingAt != null ->
                if (incomingAt > localAt) incoming.isFavorite to incomingAt else local.isFavorite to localAt
            localAt != null -> local.isFavorite to localAt
            incomingAt != null -> incoming.isFavorite to incomingAt
            else -> (local.isFavorite || incoming.isFavorite) to null
        }
    }
    private fun identity(session: ListeningSessionEntity) = Triple(session.trackKey, session.sourcePackage, session.startTimeMs)

    /**
     * Merges track metadata across devices/archives (LRX-04, AGENTS 7.1):
     * - A manual user genre (`genre=user`) always takes precedence over automatic catalogue genres.
     * - If both sides have a manual genre, the newer edit wins (tie keeps local).
     * - Among automatic rows, `FOUND` beats `NOT_FOUND` / `AMBIGUOUS`; otherwise newer wins,
     *   filling missing fields from the secondary row.
     */
    internal fun mergeTrackMetadata(local: TrackMetadataEntity?, incoming: TrackMetadataEntity): TrackMetadataEntity {
        if (local == null) return incoming
        val localManual = local.hasManualGenre()
        val incomingManual = incoming.hasManualGenre()
        return when {
            localManual && !incomingManual -> {
                val base = if (incoming.status == TrackMetadataStatus.FOUND.name) {
                    combineFields(primary = local, secondary = incoming, preferPrimaryGenres = true)
                } else local
                ensureManualGenre(base, local.genres, maxOf(local.fetchedAt, incoming.fetchedAt))
            }
            !localManual && incomingManual -> {
                val base = if (local.status == TrackMetadataStatus.FOUND.name) {
                    combineFields(primary = incoming, secondary = local, preferPrimaryGenres = true)
                } else incoming
                ensureManualGenre(base, incoming.genres, maxOf(local.fetchedAt, incoming.fetchedAt))
            }
            localManual && incomingManual -> {
                val incomingNewer = incoming.fetchedAt > local.fetchedAt
                val primary = if (incomingNewer) incoming else local
                val secondary = if (incomingNewer) local else incoming
                ensureManualGenre(
                    combineFields(primary = primary, secondary = secondary, preferPrimaryGenres = true),
                    primary.genres,
                    maxOf(local.fetchedAt, incoming.fetchedAt)
                )
            }
            else -> {
                val localFound = local.status == TrackMetadataStatus.FOUND.name
                val incomingFound = incoming.status == TrackMetadataStatus.FOUND.name
                when {
                    localFound && !incomingFound -> local
                    !localFound && incomingFound -> incoming
                    localFound && incomingFound -> {
                        val incomingNewer = incoming.fetchedAt > local.fetchedAt
                        val primary = if (incomingNewer) incoming else local
                        val secondary = if (incomingNewer) local else incoming
                        combineFields(primary = primary, secondary = secondary, preferPrimaryGenres = true)
                    }
                    else -> if (incoming.fetchedAt > local.fetchedAt) incoming else local
                }
            }
        }
    }

    private fun combineFields(
        primary: TrackMetadataEntity,
        secondary: TrackMetadataEntity,
        preferPrimaryGenres: Boolean
    ): TrackMetadataEntity {
        val mergedSources = TrackMetadataEntity.parseSources(secondary.sources).toMutableMap()
        mergedSources.putAll(TrackMetadataEntity.parseSources(primary.sources))
        return primary.copy(
            status = TrackMetadataStatus.FOUND.name,
            genres = if (preferPrimaryGenres) primary.genres ?: secondary.genres else secondary.genres ?: primary.genres,
            releaseYear = primary.releaseYear ?: secondary.releaseYear,
            durationMs = primary.durationMs ?: secondary.durationMs,
            isrc = primary.isrc ?: secondary.isrc,
            bpm = primary.bpm ?: secondary.bpm,
            musicalKey = primary.musicalKey ?: secondary.musicalKey,
            musicalMode = primary.musicalMode ?: secondary.musicalMode,
            energy = primary.energy ?: secondary.energy,
            valence = primary.valence ?: secondary.valence,
            danceability = primary.danceability ?: secondary.danceability,
            acousticness = primary.acousticness ?: secondary.acousticness,
            instrumentalness = primary.instrumentalness ?: secondary.instrumentalness,
            liveness = primary.liveness ?: secondary.liveness,
            speechiness = primary.speechiness ?: secondary.speechiness,
            loudnessDb = primary.loudnessDb ?: secondary.loudnessDb,
            tags = primary.tags ?: secondary.tags,
            sources = TrackMetadataEntity.formatSources(mergedSources),
            fetchedAt = maxOf(primary.fetchedAt, secondary.fetchedAt)
        )
    }

    private fun ensureManualGenre(entity: TrackMetadataEntity, manualGenres: String?, fetchedAt: Long): TrackMetadataEntity {
        val sources = TrackMetadataEntity.parseSources(entity.sources).toMutableMap()
        sources[TrackMetadataEntity.GENRE_SOURCE_KEY] = TrackMetadataEntity.MANUAL_GENRE_SOURCE
        return entity.copy(
            status = TrackMetadataStatus.FOUND.name,
            genres = manualGenres,
            sources = TrackMetadataEntity.formatSources(sources),
            fetchedAt = fetchedAt
        )
    }

    fun plan(local: LibrarySnapshot, incoming: LibrarySnapshot, preferIncomingLyrics: Boolean = false): LibraryMergePlan {
        validate(local); validate(incoming)
        val sessions = local.sessions.associateBy(::identity).toMutableMap()
        var newSessions = 0
        for (session in incoming.sessions) {
            val id = identity(session)
            val old = sessions[id]
            if (old == null) { sessions[id] = session.copy(id = 0, isCompleted = true); newSessions++ }
            else {
                val confirmed = listOf(old, session).filter { it.listeningIntervalsJson.isNotBlank() }
                if (confirmed.isEmpty()) {
                    sessions[id] = old.copy(endTimeMs = maxOf(old.endTimeMs, session.endTimeMs), durationMs = maxOf(old.durationMs, session.durationMs), isCompleted = old.isCompleted || session.isCompleted)
                } else {
                    val projected = com.lirix.app.analytics.ListeningIntervals.project(confirmed, Long.MIN_VALUE, Long.MAX_VALUE)
                    val spans = projected.flatMap { com.lirix.app.analytics.ListeningIntervals.read(it) }.sortedBy { it.startMs }
                    sessions[id] = old.copy(endTimeMs = maxOf(old.endTimeMs, session.endTimeMs), durationMs = spans.sumOf { it.durationMs },
                        listeningIntervalsJson = com.lirix.app.analytics.ListeningIntervals.encode(spans), isCompleted = old.isCompleted || session.isCompleted)
                }
            }
        }
        val sessionList = sessions.values.toList()
        val perTrack = sessionList.groupBy { it.trackKey }
        val tracks = local.tracks.associateBy { it.trackKey }.toMutableMap()
        var newTracks = 0; var updated = 0
        for (track in incoming.tracks) {
            val old = tracks[track.trackKey]
            val favorite = mergeFavorite(old, track)
            val merged = if (old == null) { newTracks++; track } else old.copy(
                isFavorite = favorite.first, favoriteUserSetAt = favorite.second, userNotes = mergeNotes(old.userNotes, track.userNotes),
                playCount = maxOf(old.playCount, track.playCount), totalDurationMs = maxOf(old.totalDurationMs, track.totalDurationMs),
                firstPlayedAt = minOf(old.firstPlayedAt, track.firstPlayedAt), lastPlayedAt = maxOf(old.lastPlayedAt, track.lastPlayedAt),
                plainLyrics = if (preferIncomingLyrics) track.plainLyrics ?: old.plainLyrics else old.plainLyrics ?: track.plainLyrics,
                syncedLyrics = if (preferIncomingLyrics) track.syncedLyrics ?: old.syncedLyrics else old.syncedLyrics ?: track.syncedLyrics,
                albumArtUri = old.albumArtUri ?: track.albumArtUri)
            tracks[track.trackKey] = merged.copy(
                playCount = maxOf(merged.playCount, perTrack[track.trackKey]?.size ?: 0),
                totalDurationMs = maxOf(merged.totalDurationMs, perTrack[track.trackKey]?.sumOf { it.durationMs } ?: 0))
            if (old != null && tracks[track.trackKey] != old) updated++
        }
        val lyrics = local.lyrics.associateBy { it.trackKey }.toMutableMap()
        var conflicts = 0
        for (incomingLyrics in incoming.lyrics) {
            val old = lyrics[incomingLyrics.trackKey]
            if (old == null) { lyrics[incomingLyrics.trackKey] = incomingLyrics; continue }
            val conflict = isManualLyricsProvider(old.provider) && isManualLyricsProvider(incomingLyrics.provider) &&
                (old.plainLyrics != incomingLyrics.plainLyrics || old.syncedLyricsLrc != incomingLyrics.syncedLyricsLrc || old.chordsAmDm != incomingLyrics.chordsAmDm)
            if (conflict) conflicts++
            val chooseIncoming = if (conflict) preferIncomingLyrics else when {
                isManualLyricsProvider(old.provider) -> false
                isManualLyricsProvider(incomingLyrics.provider) -> true
                else -> incomingLyrics.updatedAt > old.updatedAt
            }
            val preferred = if (chooseIncoming) incomingLyrics else old
            val secondary = if (chooseIncoming) old else incomingLyrics
            val preferredAttribution = LyricsAttribution.decode(preferred.sourceAttributionJson)
            val secondaryAttribution = LyricsAttribution.decode(secondary.sourceAttributionJson)
            val attribution = LyricsAttribution(
                if (preferred.plainLyrics == null && preferred.syncedLyricsLrc == null) secondaryAttribution.lyrics else preferredAttribution.lyrics,
                if (preferred.chordsAmDm == null) secondaryAttribution.chords else preferredAttribution.chords
            ).encode()
            lyrics[incomingLyrics.trackKey] = preferred.copy(plainLyrics = preferred.plainLyrics ?: secondary.plainLyrics,
                syncedLyricsLrc = preferred.syncedLyricsLrc ?: secondary.syncedLyricsLrc,
                chordsAmDm = preferred.chordsAmDm ?: secondary.chordsAmDm, userNotes = mergeNotes(old.userNotes.orEmpty(), incomingLyrics.userNotes.orEmpty()),
                sourceAttributionJson = attribution)
        }
        // Cached USER edits and the library always expose the same selected version.
        for (cache in lyrics.values) tracks[cache.trackKey]?.let { track ->
            tracks[cache.trackKey] = track.copy(plainLyrics = cache.plainLyrics ?: track.plainLyrics, syncedLyrics = cache.syncedLyricsLrc ?: track.syncedLyrics)
        }
        val achievements = local.achievements.associateBy { it.id }.toMutableMap()
        incoming.achievements.forEach { a ->
            val old = achievements[a.id]
            achievements[a.id] = if (old == null) a else old.copy(isUnlocked = old.isUnlocked || a.isUnlocked,
                unlockedAt = listOfNotNull(old.unlockedAt, a.unlockedAt).minOrNull(), currentProgress = maxOf(old.currentProgress, a.currentProgress))
        }
        fun <T> keepLocal(a: List<T>, b: List<T>, key: (T) -> String) = (b + a).associateBy(key).values.toList()
        val rejections = (local.rejections + incoming.rejections).groupBy { it.trackKey to it.sourceId }.values.map { group -> group.maxBy { it.rejectedAt } }
        val metadata = local.trackMetadata.associateBy { it.trackKey }.toMutableMap()
        for (incomingMeta in incoming.trackMetadata) {
            metadata[incomingMeta.trackKey] = mergeTrackMetadata(metadata[incomingMeta.trackKey], incomingMeta)
        }
        return LibraryMergePlan(LibrarySnapshot(tracks.values.toList(), sessionList, lyrics.values.toList(), achievements.values.toList(),
            keepLocal(local.blacklist, incoming.blacklist) { it.id }, keepLocal(local.sourceRules, incoming.sourceRules) { it.id }, rejections,
            metadata.values.toList()), newTracks, newSessions, conflicts, updated)
    }

    suspend fun snapshot(database: AppDatabase): LibrarySnapshot = withContext(Dispatchers.IO) {
        database.libraryTransaction { readSnapshot(database) }
    }
    private suspend fun readSnapshot(db: AppDatabase) = LibrarySnapshot(db.musicDao().getAllTracks(), db.musicDao().getAllSessions(),
        db.lyricsDao().getAllLyrics(), db.achievementDao().getAllAchievements(), db.blacklistDao().getAllRules(),
        db.lyricsDao().getAllRules(), db.lyricsDao().getAllRejections(), db.trackMetadataDao().getAll())

    suspend fun merge(database: AppDatabase, incoming: LibrarySnapshot, preferIncomingLyrics: Boolean = false): LibraryMergePlan = withContext(Dispatchers.IO) {
        database.libraryTransaction {
            val plan = plan(readSnapshot(database), incoming, preferIncomingLyrics)
            val music = database.musicDao(); val lyrics = database.lyricsDao()
            plan.data.tracks.forEach { music.insertOrUpdateTrack(it) }
            plan.data.sessions.forEach { if (it.id == 0L) music.insertSession(it) else music.updateSession(it) }
            plan.data.lyrics.forEach { lyrics.saveLyrics(it) }
            plan.data.achievements.forEach { database.achievementDao().insertOrUpdate(it) }
            plan.data.blacklist.forEach { database.blacklistDao().insertRule(it) }
            plan.data.sourceRules.forEach { lyrics.saveRule(it) }
            plan.data.rejections.forEach { lyrics.insertRejection(it) }
            plan.data.trackMetadata.forEach { database.trackMetadataDao().save(it) }
            plan
        }
    }
}
