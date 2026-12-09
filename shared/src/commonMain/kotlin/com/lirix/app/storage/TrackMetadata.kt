package com.lirix.app.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * Extra facts about a track from open catalogues and optional manual genre edits (Room v16).
 * Spec: .sdd/specs/media-core/track_metadata_and_avatar_v1.md, LRX-04.
 *
 * Manual genres are recorded with `genre=user` in [sources] and take strict precedence over
 * automatic catalogue lookups (AGENTS 7.1). A field is null when no source gave it with a
 * confirmed match; nothing is guessed. Audio features are fractions 0..1 as published by the source.
 */
@Serializable
@Entity(tableName = "track_metadata")
data class TrackMetadataEntity(
    @PrimaryKey
    val trackKey: String,
    /** [TrackMetadataStatus] name. */
    val status: String,
    /** Genres joined with [TrackMetadataEntity.SEPARATOR], most general first. */
    val genres: String? = null,
    val releaseYear: Int? = null,
    val durationMs: Long? = null,
    val isrc: String? = null,
    val bpm: Double? = null,
    /** Pitch class 0..11 (0 = C). */
    val musicalKey: Int? = null,
    /** 1 = major, 0 = minor. */
    val musicalMode: Int? = null,
    val energy: Double? = null,
    val valence: Double? = null,
    val danceability: Double? = null,
    val acousticness: Double? = null,
    val instrumentalness: Double? = null,
    val liveness: Double? = null,
    val speechiness: Double? = null,
    val loudnessDb: Double? = null,
    /** Listener tags joined with [TrackMetadataEntity.SEPARATOR]. */
    val tags: String? = null,
    /** Which source gave which group, e.g. "genre=itunes;features=reccobeats" or "genre=user". */
    val sources: String = "",
    val fetchedAt: Long
) {
    fun genreList(): List<String> = split(genres)
    fun tagList(): List<String> = split(tags)

    fun sourceMap(): Map<String, String> = parseSources(sources)

    /** True when the user explicitly set the genre(s) for this track (AGENTS 7.1). */
    fun hasManualGenre(): Boolean =
        sourceMap()[GENRE_SOURCE_KEY].equals(MANUAL_GENRE_SOURCE, ignoreCase = true) && genreList().isNotEmpty()

    /** True when any non-genre catalogue field is present. */
    fun hasNonGenreCatalogFields(): Boolean =
        releaseYear != null || durationMs != null || isrc != null || bpm != null || musicalKey != null ||
            musicalMode != null || energy != null || valence != null || danceability != null ||
            acousticness != null || instrumentalness != null || liveness != null || speechiness != null ||
            loudnessDb != null || tagList().isNotEmpty()

    /** True when an automatic catalogue lookup already returned a confirmed answer. */
    fun hasConfirmedAutomaticResult(): Boolean {
        if (status != TrackMetadataStatus.FOUND.name) return false
        if (hasNonGenreCatalogFields()) return true
        return sourceMap().any { (key, value) ->
            key != CATALOG_RETRY_KEY && !value.equals(MANUAL_GENRE_SOURCE, ignoreCase = true)
        }
    }

    /** True when any automatic catalogue lookup (confirmed or negative retry marker) has been recorded. */
    fun hasAutomaticLookupResult(): Boolean =
        status != TrackMetadataStatus.FOUND.name || hasConfirmedAutomaticResult() ||
            sourceMap().containsKey(CATALOG_RETRY_KEY)

    companion object {
        const val SEPARATOR = "|"
        const val GENRE_SOURCE_KEY = "genre"
        const val MANUAL_GENRE_SOURCE = "user"
        const val CATALOG_RETRY_KEY = "catalog"
        const val MAX_MANUAL_GENRES = 5
        const val MAX_GENRE_LENGTH = 60

        private val CONTROL_CHARS = Regex("[\\p{Cc}\\p{Cf}]")

        private fun split(value: String?) = value.orEmpty().split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

        fun join(values: List<String>): String? =
            values.map { it.replace(SEPARATOR, "/").trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
                .takeIf { it.isNotEmpty() }?.joinToString(SEPARATOR)

        fun parseManualGenres(rawInput: String): List<String> = rawInput
            .split(',', ';', '|')
            .map { CONTROL_CHARS.replace(it, "").trim().take(MAX_GENRE_LENGTH).trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .take(MAX_MANUAL_GENRES)

        fun parseSources(sources: String): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            sources.split(';').forEach { part ->
                val idx = part.indexOf('=')
                if (idx in 1 until part.lastIndex) {
                    val key = part.substring(0, idx).trim().lowercase()
                    val value = part.substring(idx + 1).trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) result[key] = value
                }
            }
            return result
        }

        fun formatSources(map: Map<String, String>): String =
            map.entries.filter { it.key.isNotBlank() && it.value.isNotBlank() }
                .joinToString(";") { "${it.key}=${it.value}" }

        /**
         * Applies a manual genre edit for [trackKey] while preserving any stored automatic catalogue
         * facts (release year, tempo, audio features, tags). Returning `null` means the user cleared
         * the manual genre and no other catalogue facts remain, so the row should be removed.
         */
        fun applyManualGenre(
            existing: TrackMetadataEntity?,
            trackKey: String,
            rawInput: String,
            now: Long
        ): TrackMetadataEntity? {
            val cleaned = parseManualGenres(rawInput)
            val baseSources = parseSources(existing?.sources.orEmpty()).toMutableMap()
            if (cleaned.isNotEmpty()) {
                baseSources[GENRE_SOURCE_KEY] = MANUAL_GENRE_SOURCE
                val base = existing ?: TrackMetadataEntity(trackKey = trackKey, status = TrackMetadataStatus.FOUND.name, fetchedAt = now)
                return base.copy(
                    trackKey = trackKey,
                    status = TrackMetadataStatus.FOUND.name,
                    genres = join(cleaned),
                    sources = formatSources(baseSources),
                    fetchedAt = now
                )
            }
            if (existing == null) return null
            if (baseSources[GENRE_SOURCE_KEY].equals(MANUAL_GENRE_SOURCE, ignoreCase = true)) {
                baseSources.remove(GENRE_SOURCE_KEY)
            }
            if (!existing.hasNonGenreCatalogFields()) return null
            return existing.copy(
                genres = null,
                sources = formatSources(baseSources),
                fetchedAt = now
            )
        }

        /**
         * Merges an [automatic] catalogue result onto [existing] while strictly preserving any
         * manual genre chosen by the user (AGENTS 7.1).
         */
        fun mergeWithAutomatic(existing: TrackMetadataEntity?, automatic: TrackMetadataEntity): TrackMetadataEntity {
            if (existing == null || !existing.hasManualGenre()) return automatic
            val manualGenres = existing.genres
            if (automatic.status != TrackMetadataStatus.FOUND.name) {
                val mergedSources = parseSources(existing.sources).toMutableMap().apply {
                    this[GENRE_SOURCE_KEY] = MANUAL_GENRE_SOURCE
                    this[CATALOG_RETRY_KEY] = automatic.status.lowercase()
                }
                return existing.copy(
                    status = TrackMetadataStatus.FOUND.name,
                    genres = manualGenres,
                    sources = formatSources(mergedSources),
                    fetchedAt = maxOf(existing.fetchedAt, automatic.fetchedAt)
                )
            }
            val mergedSources = parseSources(automatic.sources).toMutableMap().apply {
                remove(CATALOG_RETRY_KEY)
                this[GENRE_SOURCE_KEY] = MANUAL_GENRE_SOURCE
            }
            return automatic.copy(
                trackKey = existing.trackKey,
                status = TrackMetadataStatus.FOUND.name,
                genres = manualGenres,
                sources = formatSources(mergedSources),
                fetchedAt = maxOf(existing.fetchedAt, automatic.fetchedAt)
            )
        }

        /**
         * Strips downloaded catalogue fields while keeping any user-entered manual genre (AGENTS 7.1).
         * Returns `null` when [entity] holds only automatic catalogue data and can be deleted.
         */
        fun stripAutomaticCatalogData(entity: TrackMetadataEntity): TrackMetadataEntity? {
            if (!entity.hasManualGenre()) return null
            return TrackMetadataEntity(
                trackKey = entity.trackKey,
                status = TrackMetadataStatus.FOUND.name,
                genres = entity.genres,
                sources = "$GENRE_SOURCE_KEY=$MANUAL_GENRE_SOURCE",
                fetchedAt = entity.fetchedAt
            )
        }
    }
}

enum class TrackMetadataStatus {
    /** At least one field comes from a confirmed match or manual user genre. */
    FOUND,
    /** Sources answered, the song is not in them. */
    NOT_FOUND,
    /** Several different recordings fit and nothing tells them apart; no field was taken. */
    AMBIGUOUS
}

@Dao
interface TrackMetadataDao {
    @Query("SELECT * FROM track_metadata WHERE trackKey = :trackKey")
    suspend fun get(trackKey: String): TrackMetadataEntity?

    @Query("SELECT * FROM track_metadata WHERE trackKey = :trackKey")
    fun observe(trackKey: String): Flow<TrackMetadataEntity?>

    @Query("SELECT * FROM track_metadata")
    suspend fun getAll(): List<TrackMetadataEntity>

    @Query("SELECT * FROM track_metadata WHERE status = 'FOUND'")
    suspend fun getAllFound(): List<TrackMetadataEntity>

    @Query("SELECT * FROM track_metadata WHERE status = 'FOUND'")
    fun observeAllFound(): Flow<List<TrackMetadataEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(entity: TrackMetadataEntity)

    @Query("DELETE FROM track_metadata WHERE trackKey = :trackKey")
    suspend fun deleteByKey(trackKey: String): Int

    @Query("DELETE FROM track_metadata WHERE trackKey IN (:trackKeys)")
    suspend fun deleteByKeys(trackKeys: List<String>): Int

    @Query("DELETE FROM track_metadata")
    suspend fun clear(): Int
}

/** Room v16 changes shared by the Android and Desktop migrations. */
object Schema16 {
    const val CREATE_TRACK_METADATA = "CREATE TABLE IF NOT EXISTS `track_metadata` (" +
        "`trackKey` TEXT NOT NULL, `status` TEXT NOT NULL, `genres` TEXT, `releaseYear` INTEGER, `durationMs` INTEGER, " +
        "`isrc` TEXT, `bpm` REAL, `musicalKey` INTEGER, `musicalMode` INTEGER, `energy` REAL, `valence` REAL, " +
        "`danceability` REAL, `acousticness` REAL, `instrumentalness` REAL, `liveness` REAL, `speechiness` REAL, " +
        "`loudnessDb` REAL, `tags` TEXT, `sources` TEXT NOT NULL, `fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`trackKey`))"
}
