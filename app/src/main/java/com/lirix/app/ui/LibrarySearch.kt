package com.lirix.app.ui

import com.lirix.app.feature.lyrics.ChordTransposer
import com.lirix.app.feature.lyrics.LrcSyncEngine
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity

/** Fields the person can choose in the search scope menu (`.sdd/intake/LIRIX_LIBRARY_TEACH_20261107.md` §1). */
internal enum class LibrarySearchField { TITLE, ARTIST, TEXT, CHORDS }

/**
 * Why a track was found, shown as a micro label next to the excerpt. [ALBUM] is not a selectable
 * field: the album is searched only while every field is selected («Всё»).
 */
internal enum class LibraryMatchReason { TITLE, ARTIST, ALBUM, TEXT, CHORDS }

/**
 * One result per track. [excerpt] explains a match outside the title and artist lines (album,
 * lyrics, chords); [highlight] is the part of [excerpt] equal to the query.
 */
internal data class LibrarySearchMatch(
    val field: LibrarySearchField,
    val excerpt: String,
    val rank: Int,
    val reason: LibraryMatchReason = when (field) {
        LibrarySearchField.TITLE -> LibraryMatchReason.TITLE
        LibrarySearchField.ARTIST -> LibraryMatchReason.ARTIST
        LibrarySearchField.TEXT -> LibraryMatchReason.TEXT
        LibrarySearchField.CHORDS -> LibraryMatchReason.CHORDS
    },
    val highlight: IntRange? = null
)

/** What the scope chip in the search field says: «Всё», one field, or «Название +N». */
internal sealed interface LibrarySearchScope {
    data object All : LibrarySearchScope
    data class Single(val field: LibrarySearchField) : LibrarySearchScope
    data class FirstPlus(val first: LibrarySearchField, val more: Int) : LibrarySearchScope
}

/** Chip summary of [selected]; the first field follows the menu order (Title, Artist, Lyrics, Chords). */
internal fun librarySearchScope(selected: Set<LibrarySearchField>): LibrarySearchScope {
    val ordered = LibrarySearchField.entries.filter { it in selected }
    return when (ordered.size) {
        0, LibrarySearchField.entries.size -> LibrarySearchScope.All
        1 -> LibrarySearchScope.Single(ordered.single())
        else -> LibrarySearchScope.FirstPlus(ordered.first(), ordered.size - 1)
    }
}

private val searchWhitespace = Regex("\\s+")
private val remainingLrcTags = Regex("\\[\\d+:\\d{2}(?:[.:]\\d{1,3})?]")
private fun normalizedSearch(value: String): String = value.lowercase().replace('ё', 'е')
    .replace(searchWhitespace, " ").trim()

/** Case and ё/е folding that keeps every index of the original text. */
private fun foldSearchChar(c: Char): Char = c.lowercaseChar().let { if (it == 'ё') 'е' else it }

/**
 * First range of [text] that equals [query] ignoring case, ё/е and surrounding spaces; null when
 * the query is blank or absent. Used to mark the matched words in a row.
 */
internal fun librarySearchHighlight(text: String, query: String): IntRange? {
    val needle = query.trim().split(searchWhitespace).joinToString(" ").map(::foldSearchChar).joinToString("")
    if (needle.isEmpty()) return null
    val haystack = String(CharArray(text.length) { foldSearchChar(text[it]) })
    val start = haystack.indexOf(needle)
    return if (start < 0) null else start until start + needle.length
}

/**
 * Lines of [text] around position [start] (length [length]): about 20 characters before (so the
 * match lands on the first of two lines) and 60 after, cut at word boundaries and marked with «…»
 * where text was left out.
 */
private fun excerptAround(text: String, start: Int, length: Int): String {
    var from = (start - 20).coerceAtLeast(0)
    if (from > 0) text.indexOf(' ', from).takeIf { it in from until start }?.let { from = it + 1 }
    var to = (start + length + 60).coerceAtMost(text.length)
    if (to < text.length) text.lastIndexOf(' ', to).takeIf { it >= start + length }?.let { to = it }
    return buildString {
        if (from > 0) append('…')
        append(text, from, to)
        if (to < text.length) append('…')
    }
}

/**
 * Matches [track] against [query] in the selected [fields]. Lyrics follow the player's rule
 * ([librarySongLyrics]): a personal note (`note:user`) is never treated as the song's text.
 */
internal fun librarySearchMatch(
    track: TrackEntity,
    cache: LyricsCacheEntity?,
    query: String,
    fields: Set<LibrarySearchField>,
    unknownArtistLabel: String
): LibrarySearchMatch? {
    val needle = normalizedSearch(query)
    if (needle.isEmpty()) return LibrarySearchMatch(LibrarySearchField.TITLE, "", 0)
    fun textMatch(field: LibrarySearchField, text: String, rank: Int): LibrarySearchMatch? {
        if (field !in fields) return null
        val clean = text.replace(searchWhitespace, " ").trim()
        val value = normalizedSearch(clean)
        val start = value.indexOf(needle)
        if (start < 0) return null
        val excerpt = excerptAround(clean, start.coerceAtMost(clean.length), needle.length)
        return LibrarySearchMatch(field, excerpt, rank, highlight = librarySearchHighlight(excerpt, query))
    }
    val titleRank = when {
        normalizedSearch(track.title) == needle -> 0
        normalizedSearch(track.title).startsWith(needle) -> 1
        else -> 2
    }
    textMatch(LibrarySearchField.TITLE, track.title, titleRank)?.let { return it }
    textMatch(LibrarySearchField.ARTIST, track.artist, 3)?.let { return it }
    textMatch(LibrarySearchField.ARTIST, displayArtist(track.artist, unknownArtistLabel), 3)?.let { return it }
    if (fields.size == LibrarySearchField.entries.size) {
        val album = normalizedSearch(track.album)
        if (album.contains(needle)) {
            return LibrarySearchMatch(LibrarySearchField.TITLE, track.album, 4, LibraryMatchReason.ALBUM,
                librarySearchHighlight(track.album, query))
        }
    }
    val lyrics = librarySongLyrics(track, cache)
    val plain = lyrics.plain.orEmpty()
    val synced = lyrics.synced.orEmpty()
    val words = plain.ifBlank { LrcSyncEngine.parseLrcLinesStrict(synced).joinToString(" ") { it.text.replace(remainingLrcTags, "") } }
    textMatch(LibrarySearchField.TEXT, words, 5)?.let { return it }
    if (LibrarySearchField.CHORDS in fields) {
        val queryTokens = query.trim().split(searchWhitespace).map { ChordTransposer.searchToken(it) ?: return null }
        val chords = ChordTransposer.searchTokens(cache?.takeIf { it.trackKey == track.trackKey }?.chordsAmDm.orEmpty())
        val at = if (queryTokens.isEmpty()) -1 else chords.windowed(queryTokens.size).indexOfFirst { it == queryTokens }
        if (at >= 0) {
            // The matched sequence with one chord of context before and up to three after.
            val end = at + queryTokens.size
            val before = chords.subList((at - 1).coerceAtLeast(0), at)
            val after = chords.subList(end, (end + 3).coerceAtMost(chords.size))
            val prefix = buildString {
                if (at > before.size) append("… ")
                before.forEach { append(it).append(' ') }
            }
            val matched = queryTokens.joinToString(" ")
            val excerpt = buildString {
                append(prefix).append(matched)
                after.forEach { append(' ').append(it) }
                if (end + after.size < chords.size) append(" …")
            }
            return LibrarySearchMatch(LibrarySearchField.CHORDS, excerpt, 6,
                highlight = prefix.length until prefix.length + matched.length)
        }
    }
    return null
}
