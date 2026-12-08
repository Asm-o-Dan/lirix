package com.lirix.app.ui

import com.lirix.app.storage.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PlayerDisplayTextTest {
    private val unknown = "Неизвестный исполнитель"
    private fun track(key: String, artist: String, title: String = key, favorite: Boolean = false) =
        TrackEntity(trackKey = key, title = title, artist = artist, sourcePackage = "test", isFavorite = favorite)

    @Test fun storedPlaceholderAndBlankArtistAreLocalizedOnlyForDisplay() {
        assertEquals(unknown, displayArtist("Unknown Artist", unknown))
        assertEquals(unknown, displayArtist(" unknown artist ", unknown))
        assertEquals(unknown, displayArtist("", unknown))
        assertEquals(unknown, displayArtist("   ", unknown))
        assertEquals("Кино", displayArtist("Кино", unknown))
        // A real artist that merely contains the words keeps its name.
        assertEquals("Unknown Artist Band", displayArtist("Unknown Artist Band", unknown))
    }

    @Test fun artistRowsDescribeExactlyTheGivenSelection() {
        val favorites = listOf(
            track("a1", "Кино", favorite = true),
            track("a2", "Кино", favorite = true),
            track("b1", "Unknown Artist", favorite = true),
            track("b2", "", favorite = true),
            track("c1", "Ария", favorite = true)
        )
        val rows = libraryArtistRows(favorites, unknown)
        assertEquals(
            listOf(LibraryArtistRow("Кино", 2), LibraryArtistRow(unknown, 2), LibraryArtistRow("Ария", 1)),
            rows
        )
        // Same list: never more artists than tracks, and per-artist counts add up to the track count.
        assertTrue(rows.size <= favorites.size)
        assertEquals(favorites.size, rows.sumOf { it.trackCount })
        assertEquals(emptyList<LibraryArtistRow>(), libraryArtistRows(emptyList(), unknown))
    }

    @Test fun searchFindsPlaceholderTracksByLocalizedLabelAndKeepsOtherFields() {
        val placeholder = track("p", "Unknown Artist", title = "09")
        val named = track("n", "Кино", title = "Группа крови").copy(album = "Альбом", plainLyrics = "тёплое место")
        assertTrue(libraryTrackMatches(placeholder, "неизвестный", unknown))
        assertTrue(libraryTrackMatches(placeholder, "unknown", unknown))
        assertFalse(libraryTrackMatches(named, "неизвестный", unknown))
        assertTrue(libraryTrackMatches(named, " КРОВИ ", unknown))
        assertTrue(libraryTrackMatches(named, "альбом", unknown))
        assertTrue(libraryTrackMatches(named, "тёплое", unknown))
        assertTrue(libraryTrackMatches(named, "  ", unknown))
        assertFalse(libraryTrackMatches(named, "metallica", unknown))
    }

    @Test fun minutesUseTheLocaleGroupingSeparator() {
        assertTrue(formatGroupedNumber(9363, Locale.forLanguageTag("ru")).matches(Regex("9[\\u00A0\\u202F ]363")))
        assertEquals("9,363", formatGroupedNumber(9363, Locale.ENGLISH))
        assertEquals("999", formatGroupedNumber(999, Locale.forLanguageTag("ru")))
        assertEquals("0", formatGroupedNumber(0, Locale.ENGLISH))
        assertEquals("1,000,000", formatGroupedNumber(1_000_000, Locale.ENGLISH))
    }

    @Test fun inlineActionsFollowWhatTheKaraokeTextAreaShows() {
        val lrc = "[00:01.00]Строка"
        val plain = "Строка"
        val karaoke = NowPlayingMode.KARAOKE
        // Plain text only: one inline "Sync" CTA with the unsynced badge; Edit lives in the "⋮" menu.
        val plainOnly = karaokeInlineLyricsActions(karaoke, false, null, plain, false)
        assertEquals(InlineLyricsActions(edit = false, studio = true), plainOnly)
        assertTrue(plainOnly.unsyncedBadge)
        // Timed lyrics: karaoke view, no inline buttons, menu keeps both items.
        assertEquals(InlineLyricsActions.NONE, karaokeInlineLyricsActions(karaoke, false, lrc, plain, true))
        // LRC text without timed lines falls back to plain reading with the inline Sync CTA.
        assertEquals(InlineLyricsActions(edit = false, studio = true), karaokeInlineLyricsActions(karaoke, false, "garbage", plain, false))
        assertEquals(InlineLyricsActions.NONE, karaokeInlineLyricsActions(karaoke, false, "garbage", null, false))
        // Loading, no lyrics and other tabs show no inline buttons.
        assertEquals(InlineLyricsActions.NONE, karaokeInlineLyricsActions(karaoke, true, null, plain, false))
        assertEquals(InlineLyricsActions.NONE, karaokeInlineLyricsActions(karaoke, false, null, "  ", false))
        assertEquals(InlineLyricsActions.NONE, karaokeInlineLyricsActions(NowPlayingMode.LYRICS, false, null, plain, false))
        assertEquals(InlineLyricsActions.NONE, karaokeInlineLyricsActions(NowPlayingMode.CHORDS, false, null, plain, false))
        // Edit is never inline any more, whatever the karaoke text area shows.
        for (synced in listOf(null, "garbage", lrc)) for (timed in listOf(false, true)) {
            assertFalse(karaokeInlineLyricsActions(karaoke, false, synced, plain, timed).edit)
        }
    }

    @Test fun metadataIsOneSecondaryLineWithOptionalAlbumAndStatus() {
        assertEquals("Кино, «Группа крови» · Текст: синхронно",
            formatPlayerMetadataLine("Кино", "Группа крови", "Текст: синхронно"))
        assertEquals("Кино, «Группа крови»", formatPlayerMetadataLine("Кино", "Группа крови", null))
        assertEquals("Кино, «Группа крови»", formatPlayerMetadataLine("Кино", "Группа крови", "  "))
        assertEquals("Кино · Lyrics: static", formatPlayerMetadataLine("Кино", "", "Lyrics: static"))
        assertEquals("Кино", formatPlayerMetadataLine("Кино", " ", null))
        assertFalse(formatPlayerMetadataLine("A", "B", "C").contains('\n'))
    }

    @Test fun copyTakesTheTextOfTheActiveTab() {
        val lrc = "[00:01.00]Первая\n[00:02.00]Вторая"
        // Karaoke and Lyrics copy the presented words: plain text first, LRC lines without timestamps otherwise.
        assertEquals("Слова песни", playerCopyableText(NowPlayingMode.KARAOKE, "Слова песни", lrc, null))
        assertEquals("Первая\nВторая", playerCopyableText(NowPlayingMode.LYRICS, null, lrc, null))
        assertEquals("Первая\nВторая", playerCopyableText(NowPlayingMode.KARAOKE, "   ", lrc, null))
        // Chords copy the chord sheet, falling back to the words.
        assertEquals("Am Dm\nСлова", playerCopyableText(NowPlayingMode.CHORDS, "Слова", null, "Am Dm\nСлова"))
        assertEquals("Слова", playerCopyableText(NowPlayingMode.CHORDS, "Слова", null, "  "))
        // Notes and empty content expose no Copy command.
        assertEquals(null, playerCopyableText(NowPlayingMode.NOTES, "Слова", lrc, "Am"))
        assertEquals(null, playerCopyableText(NowPlayingMode.KARAOKE, null, null, null))
        assertEquals(null, playerCopyableText(NowPlayingMode.LYRICS, " ", "  ", null))
        assertEquals(null, playerCopyableText(NowPlayingMode.CHORDS, null, null, null))
    }

    @Test fun libraryFiltersShareOneRuleAndIgnorePersonalNotes() {
        fun cache(key: String, plain: String? = null, synced: String? = null, chords: String? = null, provider: String = "LRCLIB") =
            com.lirix.app.storage.LyricsCacheEntity(key, plain, synced, chords, null, provider)
        val bare = track("bare", "Кино")
        val favorite = track("fav", "Кино", favorite = true)
        val cachedPlain = track("plain", "Кино")
        val cachedSynced = track("synced", "Кино")
        val chordsOnly = track("chords", "Кино")
        val trackFieldPlain = track("field", "Кино").copy(plainLyrics = "Слова из трека")
        val trackFieldSynced = track("field-lrc", "Кино").copy(syncedLyrics = "[00:01.00]Строка")
        val notesOnly = track("notes", "Кино").copy(userNotes = "Каподастр 2", plainLyrics = "Каподастр 2")
        val caches = mapOf(
            cachedPlain.trackKey to cache("plain", plain = "Слова"),
            cachedSynced.trackKey to cache("synced", synced = "[00:01.00]Строка"),
            chordsOnly.trackKey to cache("chords", chords = "Am Dm"),
            notesOnly.trackKey to cache("notes", plain = "Каподастр 2", synced = "[00:01.00]Каподастр 2", provider = "note:user")
        )
        val all = listOf(bare, favorite, cachedPlain, cachedSynced, chordsOnly, trackFieldPlain, trackFieldSynced, notesOnly)
        fun keys(filter: LibraryFilterChip) = all.filter { trackMatchesLibraryFilter(it, caches[it.trackKey], filter) }.map { it.trackKey }

        assertEquals(all.map { it.trackKey }, keys(LibraryFilterChip.ALL))
        assertEquals(listOf("fav"), keys(LibraryFilterChip.FAVORITES))
        assertEquals(listOf("synced", "field-lrc"), keys(LibraryFilterChip.KARAOKE))
        assertEquals(listOf("chords"), keys(LibraryFilterChip.CHORDS))
        // Offline: anything saved to read without network; personal notes alone do not count.
        assertEquals(listOf("plain", "synced", "chords", "field", "field-lrc"), keys(LibraryFilterChip.OFFLINE))
        // A cache entry of another track is never used.
        assertFalse(trackMatchesLibraryFilter(bare, cache("other", plain = "Слова"), LibraryFilterChip.OFFLINE))
        // Badges follow the same rule as the filters (cache edits included, notes excluded).
        assertEquals(LibraryLyricsAvailability(synced = false, plain = true), libraryLyricsAvailability(cachedPlain, caches[cachedPlain.trackKey]))
        assertEquals(LibraryLyricsAvailability(synced = true, plain = false), libraryLyricsAvailability(cachedSynced, caches[cachedSynced.trackKey]))
        assertEquals(LibraryLyricsAvailability(synced = false, plain = false), libraryLyricsAvailability(notesOnly, caches[notesOnly.trackKey]))
        assertEquals(LibraryLyricsAvailability(synced = false, plain = true), libraryLyricsAvailability(trackFieldPlain, null))
    }
}
