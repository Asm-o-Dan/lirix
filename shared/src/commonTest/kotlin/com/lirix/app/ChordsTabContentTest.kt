package com.lirix.app

import com.lirix.app.ui.player.ChordAnchor
import com.lirix.app.ui.player.ChordLineKind
import com.lirix.app.ui.player.ChordSheetLine
import com.lirix.app.ui.player.parseChordSheet
import com.lirix.app.ui.player.playedChords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A chord belongs to a letter, whatever the font, the size and the line wrap. */
class ChordsTabContentTest {
    /** The text from the letter each chord stands on to the end of its word. */
    private fun ChordSheetLine.pinned() = anchors.map { it.chord to text.substring(it.offset).takeWhile { c -> !c.isWhitespace() && c != '\u00A0' } }

    @Test
    fun chordsAboveTheWordsArePinnedToTheirColumns() {
        val sheet = parseChordSheet("Am      C\nHello world of songs")
        assertEquals(1, sheet.size)
        assertEquals("Hello world of songs", sheet[0].text)
        assertEquals(listOf("Am" to "Hello", "C" to "rld"), sheet[0].pinned())
    }

    @Test
    fun aLongLineStaysWholeWithAllItsChords() {
        val lyric = "Я помню белые обои, черная посуда, нас в хрущевке двое"
        val line = parseChordSheet("C#m".padEnd(22) + "B".padEnd(19) + "F#m\n$lyric").single()
        assertEquals(lyric, line.text)
        assertEquals(listOf("C#m", "B", "F#m"), line.anchors.map { it.chord })
        assertEquals("рная", line.pinned()[1].second)
        assertEquals("хрущевке", line.pinned()[2].second)
    }

    @Test
    fun bracketedChordsLeaveTheWordsClean() {
        val line = parseChordSheet("[Am]Вчера я [C]видел [Dm]свет").single()
        assertEquals("Вчера я видел свет", line.text)
        assertEquals(listOf("Am" to "Вчера", "C" to "видел", "Dm" to "свет"), line.pinned())
    }

    @Test
    fun aChordAfterTheLastWordGetsItsOwnBlank() {
        val line = parseChordSheet("[Am]Конец [E7]").single()
        assertTrue(line.text.startsWith("Конец "))
        val last = line.anchors.last()
        assertEquals("E7", last.chord)
        assertTrue(last.offset >= "Конец ".length && last.offset < line.text.length)
    }

    @Test
    fun transposingMovesNoChordFromItsSyllable() {
        val source = "Am      C\nHello world of songs"
        val up = parseChordSheet(source, semitones = 1).single()
        assertEquals(listOf("A#m", "C#"), up.anchors.map { it.chord })
        assertEquals(parseChordSheet(source).single().anchors.map { it.offset }, up.anchors.map { it.offset })
    }

    @Test
    fun partsWithoutWordsAreRecognised() {
        val sheet = parseChordSheet("""
            Вступление: Am C Dm

            [Припев]
            Am C G
            e|--0--2--3--|
            Просто слова
        """.trimIndent())
        assertEquals(
            listOf(ChordLineKind.CHORDS, ChordLineKind.BLANK, ChordLineKind.LABEL, ChordLineKind.CHORDS, ChordLineKind.TAB, ChordLineKind.LYRIC),
            sheet.map { it.kind }
        )
        assertEquals(listOf("Am", "C", "Dm", "G"), sheet.playedChords())
        assertEquals(listOf(ChordAnchor(0, "Am"), ChordAnchor(5, "C"), ChordAnchor(9, "G")), sheet[3].anchors)
    }

    @Test
    fun aRunOnSheetIsSplitIntoLines() {
        val runOn = "[C#m]Белые обои, [B]черная посуда. [F#m]Нас в хрущевке двое, [C#m]кто мы и откуда? [B]Задвигаем шторы..."
        val sheet = parseChordSheet(runOn)
        assertTrue("Should be several lines: ${sheet.size}", sheet.size >= 2)
        assertEquals(5, sheet.sumOf { it.anchors.size })
        assertTrue(sheet.none { '[' in it.text })
    }
}
