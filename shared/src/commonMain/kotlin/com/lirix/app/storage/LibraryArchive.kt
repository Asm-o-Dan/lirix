package com.lirix.app.storage

import com.lirix.app.storage.blacklist.BlacklistRuleEntity
import com.lirix.app.translations.SongTranslationEntity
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
    val trackMetadata: List<TrackMetadataEntity> = emptyList(),
    // Version 3. Every new field needs a new version: the checksum covers all of them.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val translations: List<SongTranslationEntity> = emptyList(),
    /** Songs taken out of the library list; their history stays. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val hiddenTracks: List<String> = emptyList()
)
@Serializable
data class LibraryArchive(val version: Int = 2, val origin: String, val exportedAt: Long,
                          val data: LibrarySnapshot, val checksum: String)
data class LibraryMergePlan(val data: LibrarySnapshot, val newTracks: Int, val newSessions: Int,
                            val lyricConflicts: Int, val updatedTracks: Int,
                            val newLyrics: Int = 0, val newTranslations: Int = 0, val newRules: Int = 0,
                            /** Songs whose text or chords were edited differently on both sides. */
                            val conflictTracks: List<TrackEntity> = emptyList(),
                            /** False when the file holds nothing this library does not have. */
                            val changesAnything: Boolean = false)

object LibraryArchives {
    const val MAX_BYTES = 64 * 1024 * 1024
    const val CURRENT_VERSION = 3
    internal val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    internal fun archive(snapshot: LibrarySnapshot, origin: String, checksum: String, exportedAt: Long = System.currentTimeMillis()) =
        LibraryArchive(if (snapshot.translations.isEmpty() && snapshot.hiddenTracks.isEmpty()) 2 else CURRENT_VERSION,
            origin, exportedAt, snapshot, checksum)
    private fun checksum(snapshot: LibrarySnapshot) = MessageDigest.getInstance("SHA-256")
        .digest(json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    fun encode(snapshot: LibrarySnapshot, origin: String): String {
        validate(snapshot)
        return json.encodeToString(archive(snapshot, origin, checksum(snapshot)))
    }
    fun decode(text: String): LibraryArchive {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Архив больше 64 МБ" }
        val archive = json.decodeFromString<LibraryArchive>(text)
        require(archive.version in 1..CURRENT_VERSION) { "Неподдерживаемая версия архива" }
        validate(archive.data)
        require(archive.checksum.equals(checksum(archive.data), true)) { "Контрольная сумма архива не совпадает" }
        return archive
    }
    private val validMetadataStatuses = TrackMetadataStatus.entries.map { it.name }.toSet()
    private fun isValid(track: TrackEntity) = track.trackKey.isNotBlank() && track.trackKey.length <= 256 && track.title.isNotBlank() &&
        track.playCount >= 0 && track.totalDurationMs >= 0
    private fun isValid(meta: TrackMetadataEntity) = meta.trackKey.isNotBlank() && meta.trackKey.length <= 256 &&
        meta.status in validMetadataStatuses && meta.sources.length <= 512 && (meta.genres?.length ?: 0) <= 512
    private fun isValid(translation: SongTranslationEntity) = translation.trackKey.isNotBlank() && translation.trackKey.length <= 256 &&
        translation.language.isNotBlank() && translation.documentJson.length <= 2_000_000
    internal fun validate(data: LibrarySnapshot) {
        require(data.tracks.size <= 100_000 && data.sessions.size <= 500_000 && data.lyrics.size <= 100_000 && data.trackMetadata.size <= 100_000 &&
            data.translations.size <= 100_000 && data.hiddenTracks.size <= 100_000) { "Слишком много записей в архиве" }
        require(data.tracks.all(::isValid)) { "Некорректные треки в архиве" }
        require(data.sessions.all { it.trackKey.isNotBlank() && it.durationMs >= 0 && it.endTimeMs >= it.startTimeMs }) { "Некорректные сессии в архиве" }
        require(data.sourceRules.all { it.ruleJson.length <= 500_000 }) { "Слишком большое правило источника" }
        require(data.trackMetadata.all(::isValid)) { "Некорректные метаданные треков в архиве" }
        require(data.translations.all(::isValid)) { "Некорректные переводы в архиве" }
    }

    /**
     * What is worth taking to another device: no broken rows (one of them must not block the rest), no covers and
     * built-in rules that mean something only here, and every text once.
     */
    fun portable(data: LibrarySnapshot): LibrarySnapshot {
        val library = data.tracks.filter(::isValid)
        val known = library.mapTo(HashSet()) { it.trackKey }
        val lyrics = data.lyrics.filter { it.hasContent() && (it.trackKey in known || isManualLyricsProvider(it.provider)) }
        val saved = lyrics.associateBy { it.trackKey }
        return data.copy(
            tracks = library.map { track ->
                val text = saved[track.trackKey]
                track.copy(albumArtUri = track.albumArtUri?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
                    plainLyrics = track.plainLyrics?.takeIf { it != text?.plainLyrics },
                    syncedLyrics = track.syncedLyrics?.takeIf { it != text?.syncedLyricsLrc })
            },
            // The clock may have been moved back while a song was playing.
            sessions = data.sessions.filter { it.trackKey in known && it.durationMs >= 0 }
                .map { if (it.endTimeMs < it.startTimeMs) it.copy(endTimeMs = it.startTimeMs) else it },
            lyrics = lyrics,
            sourceRules = data.sourceRules.filter { !it.isBuiltIn && it.ruleJson.length <= 500_000 },
            trackMetadata = data.trackMetadata.filter { it.trackKey in known && isValid(it) },
            translations = data.translations.filter { it.trackKey in known && isValid(it) },
            hiddenTracks = data.hiddenTracks.filter { it in known }
        )
    }
    private fun LyricsCacheEntity.hasContent() =
        !plainLyrics.isNullOrBlank() || !syncedLyricsLrc.isNullOrBlank() || !chordsAmDm.isNullOrBlank() || !userNotes.isNullOrBlank()
    private val TIMES = Regex("""\[[^\]]*]|<[^>]*>""")
    /** The text alone, without times and blank lines: tells one version of the words from another. */
    private fun wordsOf(plain: String?, synced: String?) = (plain?.takeIf { it.isNotBlank() } ?: synced.orEmpty().replace(TIMES, ""))
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    private fun LyricsCacheEntity.words() = wordsOf(plainLyrics, syncedLyricsLrc)
    /** The user has already answered "wrong text" or "wrong chords" here: a file does not bring them back. */
    private fun LyricsCacheEntity.withoutRejected(rejected: Set<Pair<String, String>>): LyricsCacheEntity {
        if (rejected.isEmpty()) return this
        val attribution = LyricsAttribution.decode(sourceAttributionJson)
        val wrongWords = ContentRejection.lyricsSource(this)?.let { (trackKey to it) in rejected } == true
        val wrongChords = ContentRejection.chordsSource(this)?.let { (trackKey to ContentRejection.CHORDS_PREFIX + it) in rejected } == true
        if (!wrongWords && !wrongChords) return this
        return copy(plainLyrics = plainLyrics.takeIf { !wrongWords }, syncedLyricsLrc = syncedLyricsLrc.takeIf { !wrongWords },
            chordsAmDm = chordsAmDm.takeIf { !wrongChords }, provider = if (wrongWords) "none" else provider,
            sourceAttributionJson = attribution.copy(lyrics = attribution.lyrics.takeIf { !wrongWords }, chords = attribution.chords.takeIf { !wrongChords }).encode())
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
        validate(incoming)
        val oldTracks = local.tracks.associateBy { it.trackKey }
        // Rows of this device keep their places: two rows with one identity stay two rows, as in the database.
        val sessions = local.sessions.toMutableList()
        val sessionIndex = HashMap<Triple<String, String, Long>, Int>(sessions.size)
        sessions.forEachIndexed { index, session -> sessionIndex.putIfAbsent(identity(session), index) }
        val fileSessions = HashMap<String, Int>()
        val addedSessions = HashMap<String, Int>()
        val addedDuration = HashMap<String, Long>()
        var newSessions = 0
        for (session in incoming.sessions) {
            val key = session.trackKey
            fileSessions[key] = (fileSessions[key] ?: 0) + 1
            val index = sessionIndex[identity(session)]
            if (index == null) {
                sessionIndex[identity(session)] = sessions.size
                sessions += session.copy(id = 0, isCompleted = true)
                newSessions++
                addedSessions[key] = (addedSessions[key] ?: 0) + 1
                addedDuration[key] = (addedDuration[key] ?: 0) + session.durationMs
            } else {
                val old = sessions[index]
                val merged = mergeSessions(old, session)
                sessions[index] = merged
                addedDuration[key] = (addedDuration[key] ?: 0) + (merged.durationMs - old.durationMs).coerceAtLeast(0)
            }
        }
        val tracks = oldTracks.toMutableMap()
        val hiddenThere = incoming.hiddenTracks.toHashSet()
        for (track in incoming.tracks) {
            val old = tracks[track.trackKey]
            val favorite = mergeFavorite(old, track)
            tracks[track.trackKey] = if (old == null) track else old.copy(
                isFavorite = favorite.first, favoriteUserSetAt = favorite.second, userNotes = mergeNotes(old.userNotes, track.userNotes),
                firstPlayedAt = minOf(old.firstPlayedAt, track.firstPlayedAt), lastPlayedAt = maxOf(old.lastPlayedAt, track.lastPlayedAt),
                plainLyrics = if (preferIncomingLyrics) track.plainLyrics ?: old.plainLyrics else old.plainLyrics ?: track.plainLyrics,
                syncedLyrics = if (preferIncomingLyrics) track.syncedLyrics ?: old.syncedLyrics else old.syncedLyrics ?: track.syncedLyrics,
                albumArtUri = old.albumArtUri ?: track.albumArtUri)
        }
        // A counter grows only by the share of plays that are new here, so loading one's own copy changes nothing.
        val fileTracks = incoming.tracks.associateBy { it.trackKey }
        for (key in fileTracks.keys + fileSessions.keys) {
            val track = tracks[key] ?: continue
            val old = oldTracks[key] ?: continue
            val file = fileTracks[key]
            val added = addedSessions[key] ?: 0
            val addedPlays = file?.let { (it.playCount.toLong() * added + fileSessions.getOrDefault(key, 1) / 2) / fileSessions.getOrDefault(key, 1) } ?: added.toLong()
            tracks[key] = track.copy(
                playCount = maxOf(old.playCount + addedPlays, (file?.playCount ?: 0).toLong(), track.playCount.toLong())
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                totalDurationMs = maxOf(old.totalDurationMs + (addedDuration[key] ?: 0), file?.totalDurationMs ?: 0, track.totalDurationMs))
        }
        val lyrics = local.lyrics.associateBy { it.trackKey }.toMutableMap()
        val conflicts = mutableListOf<String>()
        var newLyrics = 0
        val localLyrics = lyrics.toMap()
        val rejected = local.rejections.mapTo(HashSet()) { it.trackKey to it.sourceId }
        for (fileLyrics in incoming.lyrics) {
            val incomingLyrics = fileLyrics.withoutRejected(rejected)
            if (!incomingLyrics.hasContent()) continue
            val old = lyrics[incomingLyrics.trackKey]
            if (old == null || !old.hasContent()) {
                // An empty row is either a failed search or a text the user removed here on purpose.
                if (old != null && isManualLyricsProvider(old.provider)) continue
                lyrics[incomingLyrics.trackKey] = incomingLyrics
                newLyrics++
                continue
            }
            val oldWords = old.words(); val fileWords = incomingLyrics.words()
            // Different fields complete each other; only one field written in two ways needs a decision.
            val conflict = isManualLyricsProvider(old.provider) && isManualLyricsProvider(incomingLyrics.provider) &&
                (differs(oldWords, fileWords) || differs(old.syncedLyricsLrc, incomingLyrics.syncedLyricsLrc) ||
                    differs(old.chordsAmDm, incomingLyrics.chordsAmDm))
            if (conflict) conflicts += incomingLyrics.trackKey
            val chooseIncoming = if (conflict) preferIncomingLyrics else when {
                isManualLyricsProvider(old.provider) -> false
                isManualLyricsProvider(incomingLyrics.provider) -> true
                oldWords.isNotEmpty() && fileWords.isNotEmpty() && old.syncedLyricsLrc.isNullOrBlank() != incomingLyrics.syncedLyricsLrc.isNullOrBlank() ->
                    old.syncedLyricsLrc.isNullOrBlank()
                else -> incomingLyrics.updatedAt > old.updatedAt && (incomingLyrics.plainLyrics != old.plainLyrics ||
                    incomingLyrics.syncedLyricsLrc != old.syncedLyricsLrc || incomingLyrics.chordsAmDm != old.chordsAmDm)
            }
            val preferred = if (chooseIncoming) incomingLyrics else old
            val secondary = if (chooseIncoming) old else incomingLyrics
            // The words and their times are one version: the times of another text would hide the chosen words.
            val sameWords = oldWords == fileWords
            val removedOnPurpose = isManualLyricsProvider(preferred.provider) && preferred.plainLyrics != null
            val takesWords = preferred.words().isEmpty() && secondary.words().isNotEmpty() && !removedOnPurpose
            val takesChords = preferred.chordsAmDm == null && secondary.chordsAmDm != null
            val attribution = if (!takesWords && !takesChords) preferred.sourceAttributionJson else {
                val own = LyricsAttribution.decode(preferred.sourceAttributionJson)
                val other = LyricsAttribution.decode(secondary.sourceAttributionJson)
                LyricsAttribution(if (takesWords) other.lyrics else own.lyrics, if (takesChords) other.chords else own.chords).encode()
            }
            val notes = mergeNotes(old.userNotes.orEmpty(), incomingLyrics.userNotes.orEmpty())
            lyrics[incomingLyrics.trackKey] = preferred.copy(
                plainLyrics = if (takesWords) secondary.plainLyrics else preferred.plainLyrics ?: secondary.plainLyrics.takeIf { sameWords },
                syncedLyricsLrc = if (takesWords) secondary.syncedLyricsLrc else preferred.syncedLyricsLrc ?: secondary.syncedLyricsLrc.takeIf { sameWords },
                chordsAmDm = preferred.chordsAmDm ?: secondary.chordsAmDm,
                userNotes = if (notes.isEmpty()) old.userNotes else notes,
                sourceAttributionJson = attribution)
        }
        // Cached USER edits and the library always expose the same selected version.
        for (key in fileTracks.keys + incoming.lyrics.map { it.trackKey }) {
            val cache = lyrics[key] ?: continue
            val track = tracks[key] ?: continue
            val old = oldTracks[key]
            val chosen = cache.words()
            // The words here stayed as they were, so the song row does too, even if it never had them.
            tracks[key] = if (old != null && cache == localLyrics[key] && (chosen.isNotEmpty() || cache.plainLyrics != null))
                track.copy(plainLyrics = old.plainLyrics, syncedLyrics = old.syncedLyrics)
            else track.copy(plainLyrics = cache.plainLyrics ?: track.plainLyrics,
                syncedLyrics = cache.syncedLyricsLrc ?: track.syncedLyrics?.takeIf { chosen.isEmpty() || wordsOf(null, it) == chosen })
        }
        val addedKeys = fileTracks.keys.filter { it !in oldTracks }
        val updated = oldTracks.values.count { tracks[it.trackKey] != it }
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
        // One translation from two devices: the one chosen last is shown first.
        val translations = local.translations.associateBy(::identity).toMutableMap()
        var newTranslations = 0
        for (translation in incoming.translations) {
            val old = translations[identity(translation)]
            if (old == null) newTranslations++
            if (old == null || translation.selectedAt > old.selectedAt) translations[identity(translation)] = translation
        }
        val merged = LibrarySnapshot(tracks.values.toList(), sessions, lyrics.values.toList(), achievements.values.toList(),
            keepLocal(local.blacklist, incoming.blacklist) { it.id }, keepLocal(local.sourceRules, incoming.sourceRules) { it.id }, rejections,
            metadata.values.toList(), translations.values.toList(),
            // A song this device has never seen stays hidden; one that is on show here stays on show.
            (local.hiddenTracks + addedKeys.filter { it in hiddenThere }).distinct())
        return LibraryMergePlan(merged, addedKeys.count { it !in hiddenThere }, newSessions, conflicts.size, updated, newLyrics, newTranslations,
            merged.blacklist.size - local.blacklist.size + merged.sourceRules.size - local.sourceRules.size,
            conflicts.mapNotNull { tracks[it] }, !sameContent(local, merged))
    }

    private fun identity(translation: SongTranslationEntity) = Triple(translation.trackKey, translation.language, translation.sourceUrl)
    private fun differs(a: String?, b: String?) = !a.isNullOrBlank() && !b.isNullOrBlank() && a != b
    private fun mergeSessions(old: ListeningSessionEntity, session: ListeningSessionEntity): ListeningSessionEntity {
        if (session.copy(id = old.id, isCompleted = old.isCompleted) == old) return old
        val confirmed = listOf(old, session).filter { it.listeningIntervalsJson.isNotBlank() }
        // A row whose end lies before its start (the clock was moved back) is left alone.
        val end = if (session.endTimeMs > maxOf(old.startTimeMs, old.endTimeMs)) session.endTimeMs else old.endTimeMs
        if (confirmed.isEmpty()) return old.copy(endTimeMs = end, durationMs = maxOf(old.durationMs, session.durationMs))
        val projected = com.lirix.app.analytics.ListeningIntervals.project(confirmed, Long.MIN_VALUE, Long.MAX_VALUE)
        val spans = projected.flatMap { com.lirix.app.analytics.ListeningIntervals.read(it) }.sortedBy { it.startMs }
        return old.copy(endTimeMs = end, durationMs = spans.sumOf { it.durationMs },
            listeningIntervalsJson = com.lirix.app.analytics.ListeningIntervals.encode(spans))
    }
    private fun sameContent(a: LibrarySnapshot, b: LibrarySnapshot) = a.tracks.toSet() == b.tracks.toSet() && a.sessions == b.sessions &&
        a.lyrics.toSet() == b.lyrics.toSet() && a.achievements.toSet() == b.achievements.toSet() && a.blacklist.toSet() == b.blacklist.toSet() &&
        a.sourceRules.toSet() == b.sourceRules.toSet() && a.rejections.toSet() == b.rejections.toSet() &&
        a.trackMetadata.toSet() == b.trackMetadata.toSet() && a.translations.toSet() == b.translations.toSet()

    suspend fun snapshot(database: AppDatabase): LibrarySnapshot = withContext(Dispatchers.IO) {
        database.libraryTransaction { readSnapshot(database) }
    }
    private suspend fun readSnapshot(db: AppDatabase) = LibrarySnapshot(db.musicDao().getAllTracks(), db.musicDao().getAllSessions(),
        db.lyricsDao().getAllLyrics(), db.achievementDao().getAllAchievements(), db.blacklistDao().getAllRules(),
        db.lyricsDao().getAllRules(), db.lyricsDao().getAllRejections(), db.trackMetadataDao().getAll(),
        db.lyricsDao().getAllTranslations())

    /**
     * Adds the file to the library in one transaction and writes only the rows that change. [LibrarySnapshot.hiddenTracks]
     * live outside the database: the caller hides [LibraryMergePlan.data]'s ones.
     */
    suspend fun merge(database: AppDatabase, incoming: LibrarySnapshot, preferIncomingLyrics: Boolean = false): LibraryMergePlan = withContext(Dispatchers.IO) {
        database.libraryTransaction {
            val local = readSnapshot(database)
            val plan = plan(local, incoming, preferIncomingLyrics)
            val music = database.musicDao(); val lyrics = database.lyricsDao()
            changed(local.tracks, plan.data.tracks) { music.insertOrUpdateTrack(it) }
            changed(local.sessions, plan.data.sessions.filter { it.id != 0L }) { music.updateSession(it) }
            plan.data.sessions.filter { it.id == 0L }.chunked(500).forEach { music.restoreSessions(it) }
            changed(local.lyrics, plan.data.lyrics) { lyrics.saveLyrics(it) }
            changed(local.achievements, plan.data.achievements) { database.achievementDao().insertOrUpdate(it) }
            changed(local.blacklist, plan.data.blacklist) { database.blacklistDao().insertRule(it) }
            changed(local.sourceRules, plan.data.sourceRules) { lyrics.saveRule(it) }
            changed(local.rejections, plan.data.rejections) { lyrics.insertRejection(it) }
            changed(local.trackMetadata, plan.data.trackMetadata) { database.trackMetadataDao().save(it) }
            changed(local.translations, plan.data.translations) { database.songTranslationDao().save(it) }
            plan
        }
    }
    private inline fun <T> changed(before: List<T>, after: List<T>, write: (T) -> Unit) {
        val known = before.toHashSet()
        after.forEach { if (it !in known) write(it) }
    }
}
