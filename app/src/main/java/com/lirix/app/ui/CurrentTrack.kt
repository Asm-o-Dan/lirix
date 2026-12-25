package com.lirix.app.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import com.lirix.app.feature.MusicFeatureEngine
import com.lirix.app.feature.music.ParsedTrackInfo
import com.lirix.app.ingestion.LivePlaybackSnapshot
import com.lirix.app.storage.TrackEntity

/** The song every screen agrees on: the player, the mini-player and the turntable of «Итоги». */
@Immutable
internal data class CurrentTrack(
    val track: TrackEntity,
    val isPlaying: Boolean,
    /** The player reports exactly this song, so its position and Play / Pause belong to it. */
    val isLive: Boolean
)

/**
 * The player reports this very song, so its position, duration and seek bar belong to [track].
 * A paused player keeps reporting its own song while another one is opened from the library.
 */
internal fun LivePlaybackSnapshot.isAbout(track: TrackEntity?): Boolean {
    if (track == null) return false
    val singer = artist.ifBlank { STORED_UNKNOWN_ARTIST }
    return title.equals(track.title, ignoreCase = true) && singer.equals(track.artist, ignoreCase = true) ||
        MusicFeatureEngine.computeTrackKey(title, singer, album) == track.trackKey
}

/**
 * Keeps the song opened from the library through a screen rotation. Only what names it is saved:
 * its words and notes come back from the database, where they may have changed meanwhile.
 */
internal val OpenedTrackSaver: Saver<TrackEntity?, Any> = listSaver<TrackEntity?, String?>(
    save = { track -> track?.run { listOf(trackKey, title, artist, album, sourcePackage, albumArtUri) }.orEmpty() },
    restore = { saved ->
        saved.takeIf { it.size == 6 }?.let { (key, title, artist, album, source) ->
            TrackEntity(
                trackKey = key.orEmpty(), title = title.orEmpty(), artist = artist.orEmpty(), album = album.orEmpty(),
                sourcePackage = source.orEmpty(), albumArtUri = saved[5]
            )
        }
    }
)

/**
 * The song on screen, the same for the player and the mini-player: what plays right now, then the
 * track opened from the library, then the paused one, then the one a notification asked for, then
 * the last heard one. A row from the database keeps its lyrics, notes and favourite mark.
 */
internal fun resolveCurrentTrack(
    live: LivePlaybackSnapshot?,
    selected: TrackEntity?,
    initial: ParsedTrackInfo?,
    recent: List<TrackEntity>
): TrackEntity? {
    fun saved(key: String) = recent.find { it.trackKey == key }
    if (live != null && live.isPlaying) {
        val artist = live.artist.ifBlank { STORED_UNKNOWN_ARTIST }
        val key = MusicFeatureEngine.computeTrackKey(live.title, artist, live.album)
        val row = saved(key)
        return (row ?: TrackEntity(trackKey = key, title = live.title, artist = artist, sourcePackage = live.packageName)).copy(
            trackKey = key,
            title = live.title,
            artist = artist,
            album = live.album,
            sourcePackage = live.packageName,
            // A player often reports the cover a moment after the title; the saved one bridges the gap.
            albumArtUri = live.albumArtUri ?: row?.albumArtUri,
            syncedLyrics = row?.syncedLyrics,
            plainLyrics = row?.plainLyrics,
            userNotes = row?.userNotes.orEmpty()
        )
    }
    if (selected != null) return saved(selected.trackKey) ?: selected
    if (live != null && live.title.isNotBlank()) {
        val artist = live.artist.ifBlank { STORED_UNKNOWN_ARTIST }
        val key = MusicFeatureEngine.computeTrackKey(live.title, artist, live.album)
        return saved(key) ?: TrackEntity(
            trackKey = key, title = live.title, artist = artist, album = live.album,
            sourcePackage = live.packageName, albumArtUri = live.albumArtUri
        )
    }
    if (initial != null && initial.title.isNotBlank()) {
        val artist = initial.artist.ifBlank { STORED_UNKNOWN_ARTIST }
        val album = initial.album ?: ""
        val key = MusicFeatureEngine.computeTrackKey(initial.title, artist, album)
        return saved(key) ?: TrackEntity(
            trackKey = key, title = initial.title, artist = artist, album = album, sourcePackage = "com.spotify.music"
        )
    }
    return recent.firstOrNull()
}
