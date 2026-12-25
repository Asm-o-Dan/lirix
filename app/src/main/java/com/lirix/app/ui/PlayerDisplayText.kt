package com.lirix.app.ui

import com.lirix.app.feature.lyrics.AmDmChordParser
import com.lirix.app.feature.lyrics.LrcSyncEngine
import com.lirix.app.feature.lyrics.LrcWords
import com.lirix.app.storage.TrackEntity
import java.text.NumberFormat
import java.util.Locale

/**
 * Placeholder that ingestion stores when a player reports no artist. Track keys are computed
 * from it, so it stays in the database; only the displayed text is localized.
 */
internal const val STORED_UNKNOWN_ARTIST = "Unknown Artist"

/** Shows [unknownLabel] for a blank artist or the stored English placeholder. */
internal fun displayArtist(stored: String, unknownLabel: String): String =
    if (stored.isBlank() || stored.trim().equals(STORED_UNKNOWN_ARTIST, ignoreCase = true)) unknownLabel else stored

internal data class LibraryArtistRow(val name: String, val trackCount: Int)

/**
 * Artists of exactly the tracks the library currently lists, grouped by displayed name and kept
 * in the order of first appearance. Both segment counters come from the same [tracks].
 */
internal fun libraryArtistRows(tracks: List<TrackEntity>, unknownLabel: String): List<LibraryArtistRow> =
    tracks.groupingBy { displayArtist(it.artist, unknownLabel) }.eachCount()
        .map { (name, count) -> LibraryArtistRow(name, count) }

/** Search match for the library: the localized unknown-artist label also finds placeholder tracks. */
internal fun libraryTrackMatches(track: TrackEntity, query: String, unknownLabel: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    return track.title.lowercase().contains(q) ||
        track.artist.lowercase().contains(q) ||
        displayArtist(track.artist, unknownLabel).lowercase().contains(q) ||
        track.album.lowercase().contains(q) ||
        track.plainLyrics?.lowercase()?.contains(q) == true ||
        track.syncedLyrics?.let(LrcWords::strip)?.lowercase()?.contains(q) == true
}

/** Whole number with the locale's grouping separator, e.g. 9363 → "9 363" (ru) or "9,363" (en). */
internal fun formatGroupedNumber(value: Long, locale: Locale): String =
    NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = true }.format(value)

/** Actions that the karaoke text area itself shows for the presented lyrics. */
internal data class InlineLyricsActions(val edit: Boolean, val studio: Boolean) {
    /** The "lyrics without timing" badge is drawn together with the inline sync button. */
    val unsyncedBadge: Boolean get() = studio
    companion object { val NONE = InlineLyricsActions(edit = false, studio = false) }
}

/**
 * Mirrors the karaoke branch of the teleprompter (ROADMAP A3). Untimed lyrics — plain text only,
 * or LRC text without a single timed line — show one prominent "Sync" button next to the
 * "without timing" badge; the menu then does not repeat "Sync — studio". Edit and Copy are never
 * inline any more: they live in the "⋮" menu, so [InlineLyricsActions.edit] is always false.
 */
internal fun karaokeInlineLyricsActions(
    mode: NowPlayingMode,
    isLoading: Boolean,
    synced: String?,
    plain: String?,
    hasTimedLines: Boolean
): InlineLyricsActions {
    if (mode != NowPlayingMode.KARAOKE || isLoading) return InlineLyricsActions.NONE
    val timed = hasTimedLines && !synced.isNullOrBlank()
    return InlineLyricsActions(edit = false, studio = !timed && !plain.isNullOrBlank())
}

/** The secondary line under the track title: `Artist · Album`; an album that only repeats the title is left out. */
internal fun playerArtistLine(artist: String, title: String, album: String): String =
    if (album.isBlank() || album.trim().equals(title.trim(), ignoreCase = true)) artist else "$artist · ${album.trim()}"

/** Playback time as players write it: `2:14`, `12:05`, `1:03:20`. */
internal fun formatPlayerTime(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val hours = total / 3600
    val minutes = total / 60 % 60
    val seconds = (total % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}

/**
 * Text the "⋮ → Copy" command puts on the clipboard for the active tab: the presented words for
 * Karaoke / Lyrics (plain text, or the lines of the LRC without timestamps), the chord sheet for
 * Chords. Notes have their own editor, so nothing is copied there; blank text means no command.
 */
internal fun playerCopyableText(mode: NowPlayingMode, plain: String?, synced: String?, cachedChords: String?): String? {
    val presentedPlain = plain?.takeIf { it.isNotBlank() }
    val text = when (mode) {
        NowPlayingMode.KARAOKE, NowPlayingMode.LYRICS ->
            presentedPlain?.let { LrcSyncEngine.sanitizePlainText(it) }
                ?: synced?.takeIf { it.isNotBlank() }?.let { lrc ->
                    LrcSyncEngine.parseLrcLinesStrict(lrc).joinToString("\n") { line -> line.text }.ifBlank { lrc }
                }
        NowPlayingMode.CHORDS -> cachedChords?.takeIf { it.isNotBlank() }
            ?: AmDmChordParser.detectAndFormatInlineChords(presentedPlain.orEmpty())?.takeIf { it.isNotBlank() }
            ?: presentedPlain
        NowPlayingMode.NOTES -> null
    }
    return text?.takeIf { it.isNotBlank() }
}
