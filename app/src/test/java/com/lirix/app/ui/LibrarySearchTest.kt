package com.lirix.app.ui

import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.LyricsCacheEntity
import org.junit.Assert.*
import org.junit.Test

class LibrarySearchTest {
    private val track = TrackEntity("id", "Тёплый ветер", "Исполнитель", album = "Альбом", sourcePackage = "test", plainLyrics = "Устаревшие слова")
    private val cache = LyricsCacheEntity("id", "Мы увидим\nновый берег", "[00:01.00] Мы увидим", "Am G F C\nТекст куплета\n[Dm]Другие слова [G/B]", null, "USER")
    private fun match(query: String, vararg fields: LibrarySearchField) = librarySearchMatch(track, cache, query, fields.toSet(), "Неизвестный")

    @Test fun selectedFieldsUseUnionAndNormalizeText() {
        assertNotNull(match("теплый", LibrarySearchField.TITLE))
        assertNull(match("теплый", LibrarySearchField.ARTIST))
        assertNotNull(match("ИСПОЛНИТЕЛЬ", LibrarySearchField.TITLE, LibrarySearchField.ARTIST))
        assertNotNull(match("увидим новый", LibrarySearchField.TEXT))
        assertNull(match("Устаревшие", LibrarySearchField.TEXT))
        assertNull(match("00:01", LibrarySearchField.TEXT))
    }
    @Test fun chordSearchPreservesSuffixBassAndSequence() {
        assertNotNull(match("Am G", LibrarySearchField.CHORDS))
        assertNotNull(match("Dm G/B", LibrarySearchField.CHORDS))
        assertNull(match("Am7 G", LibrarySearchField.CHORDS))
        assertNull(match("G Dm", LibrarySearchField.CHORDS))
        assertNull(match("Другие", LibrarySearchField.CHORDS))
        assertNull(match("G/Bb", LibrarySearchField.CHORDS))
    }
    @Test fun timedLyricsSearchUsesWordsWithoutTimestampTags() {
        val timed = cache.copy(plainLyrics = null, syncedLyricsLrc = "[00:01.00] Мы увидим\n[00:02.00] новый берег")
        val withoutPlain = track.copy(plainLyrics = null)
        assertNotNull(librarySearchMatch(withoutPlain, timed, "увидим новый", setOf(LibrarySearchField.TEXT), "Unknown"))
        assertNull(librarySearchMatch(withoutPlain, timed, "00:01", setOf(LibrarySearchField.TEXT), "Unknown"))
    }
    @Test fun exactTitleRanksAheadAndAlbumRemainsInAllFields() {
        assertEquals(0, match("Теплый ветер", LibrarySearchField.TITLE)!!.rank)
        assertNull(match("альбом", LibrarySearchField.TITLE))
        assertNotNull(librarySearchMatch(track, cache, "альбом", LibrarySearchField.entries.toSet(), "Неизвестный"))
    }

    // ---- Personal notes are not song lyrics (same rule as libraryLyricsAvailability) ----------

    @Test fun personalNotesAreNeverSearchedAsLyrics() {
        val noted = TrackEntity("n", "Пачка сигарет", "Кино", sourcePackage = "test",
            userNotes = "Каподастр на втором ладу", plainLyrics = "Каподастр на втором ладу")
        val noteCache = LyricsCacheEntity("n", "Каподастр на втором ладу", null, null, "Каподастр на втором ладу", "note:user")
        assertNull(librarySearchMatch(noted, noteCache, "каподастр", setOf(LibrarySearchField.TEXT), "?"))
        assertNull(librarySearchMatch(noted, noteCache, "каподастр", LibrarySearchField.entries.toSet(), "?"))
        // The same words saved as the song's lyrics are found.
        val lyricsCache = noteCache.copy(provider = "USER:EDIT", userNotes = null)
        assertEquals(LibraryMatchReason.TEXT,
            librarySearchMatch(noted.copy(userNotes = ""), lyricsCache, "каподастр", setOf(LibrarySearchField.TEXT), "?")!!.reason)
        // A note cache does not hide real lyrics stored on the track row.
        val sung = noted.copy(userNotes = "Каподастр 2", plainLyrics = "Я сижу и смотрю в чужое небо")
        val notesOnly = noteCache.copy(plainLyrics = "Каподастр 2", userNotes = "Каподастр 2")
        assertNotNull(librarySearchMatch(sung, notesOnly, "чужое небо", setOf(LibrarySearchField.TEXT), "?"))
        assertNull(librarySearchMatch(sung, notesOnly, "каподастр", setOf(LibrarySearchField.TEXT), "?"))
    }

    // ---- Why a track matched and which words ---------------------------------------------------

    private fun LibrarySearchMatch.marked(): String = excerpt.substring(highlight!!.first, highlight.last + 1)

    @Test fun lyricsMatchExplainsItselfWithTheMatchedWordsInContext() {
        val long = cache.copy(plainLyrics = "Где-то далеко за горами и лесами\nМы увидим новый берег на рассвете\nИ споём о нём")
        val found = librarySearchMatch(track.copy(plainLyrics = null), long, "НОВЫЙ  берег", setOf(LibrarySearchField.TEXT), "?")!!
        assertEquals(LibraryMatchReason.TEXT, found.reason)
        assertEquals("новый берег", found.marked())
        assertTrue(found.excerpt, found.excerpt.startsWith("…"))
        assertFalse("Excerpt starts at a word boundary: ${found.excerpt}", found.excerpt.removePrefix("…").first().isWhitespace())
        assertTrue(found.excerpt.contains("Мы увидим новый берег на рассвете"))
    }

    @Test fun albumMatchIsReportedAsAlbum() {
        val found = librarySearchMatch(track, cache, "альб", LibrarySearchField.entries.toSet(), "?")!!
        assertEquals(LibraryMatchReason.ALBUM, found.reason)
        assertEquals("Альбом", found.excerpt)
        assertEquals("Альб", found.marked())
        assertEquals(LibraryMatchReason.TITLE, match("ветер", LibrarySearchField.TITLE)!!.reason)
        assertEquals(LibraryMatchReason.ARTIST, match("исполн", LibrarySearchField.ARTIST)!!.reason)
    }

    @Test fun chordMatchShowsTheSequenceWithItsNeighbours() {
        val progression = cache.copy(chordsAmDm = "Em Am G F C Dm E7")
        val found = librarySearchMatch(track, progression, "am g", setOf(LibrarySearchField.CHORDS), "?")!!
        assertEquals(LibraryMatchReason.CHORDS, found.reason)
        assertEquals("Em Am G F C Dm …", found.excerpt)
        assertEquals("Am G", found.marked())
        val atStart = librarySearchMatch(track, progression, "Em Am", setOf(LibrarySearchField.CHORDS), "?")!!
        assertEquals("Em Am G F C …", atStart.excerpt)
        assertEquals("Em Am", atStart.marked())
        val deep = librarySearchMatch(track, progression, "C Dm E7", setOf(LibrarySearchField.CHORDS), "?")!!
        assertEquals("… F C Dm E7", deep.excerpt)
        assertEquals("C Dm E7", deep.marked())
    }

    @Test fun highlightIgnoresCaseYoAndSpacing() {
        assertEquals(6..9, librarySearchHighlight("Мы на ЁЛКЕ зимой", "  ёлке "))
        assertEquals(0..5, librarySearchHighlight("Тёплое место", "теплое"))
        assertNull(librarySearchHighlight("Тёплое место", "улицы"))
        assertNull(librarySearchHighlight("Тёплое место", "   "))
    }

    // ---- Scope chip: «Всё», one field, «Название +N» ------------------------------------------

    @Test fun scopeChipSummarisesTheSelectedFields() {
        assertEquals(LibrarySearchScope.All, librarySearchScope(LibrarySearchField.entries.toSet()))
        assertEquals(LibrarySearchScope.Single(LibrarySearchField.CHORDS), librarySearchScope(setOf(LibrarySearchField.CHORDS)))
        assertEquals(LibrarySearchScope.FirstPlus(LibrarySearchField.TITLE, 1),
            librarySearchScope(setOf(LibrarySearchField.TEXT, LibrarySearchField.TITLE)))
        assertEquals(LibrarySearchScope.FirstPlus(LibrarySearchField.ARTIST, 2),
            librarySearchScope(setOf(LibrarySearchField.CHORDS, LibrarySearchField.TEXT, LibrarySearchField.ARTIST)))
    }
}
