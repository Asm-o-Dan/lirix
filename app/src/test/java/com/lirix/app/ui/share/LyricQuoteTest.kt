package com.lirix.app.ui.share

import com.lirix.app.feature.share.ShareManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricQuoteTest {
    @Test fun timedLyricsOpenOnTheLineBeingSung() {
        val lrc = "[00:01.00]Morning is slow\n[00:05.00]♪\n[00:09.00][Chorus]\n[00:10.00]Rain on the roof\n[00:20.00]Stay a while"
        val lyrics = QuotableLyrics.of(lrc, "ignored", positionMs = 12_000)
        assertEquals(listOf("Morning is slow", "Rain on the roof", "Stay a while"), lyrics.lines)
        assertEquals(1, lyrics.current)
        assertEquals("before the first line", 0, QuotableLyrics.of(lrc, null, 0).current)
    }

    @Test fun plainLyricsDropSectionsAndChordRows() {
        val lyrics = QuotableLyrics.of(null, "[Verse 1]\nAm G F\nMorning is slow\n\nA\n(Oh, stay a while)", 60_000)
        assertEquals(listOf("Morning is slow", "(Oh, stay a while)"), lyrics.lines)
        assertEquals(0, lyrics.current)
        assertEquals(QuotableLyrics.NONE, QuotableLyrics.of(null, " ", 0))
    }

    @Test fun theQuoteStartsWithTheCurrentLineAndTheNextOne() {
        assertEquals(3..4, LyricQuote.around(3, 10))
        assertEquals(9..9, LyricQuote.around(9, 10))
        assertEquals(0..0, LyricQuote.around(5, 1))
        assertTrue(LyricQuote.around(0, 0).isEmpty())
    }

    @Test fun tappingKeepsOnePassageOfAtMostFiveLines() {
        assertEquals("next line joins", 3..5, LyricQuote.toggle(3..4, 5))
        assertEquals("previous line joins", 2..4, LyricQuote.toggle(3..4, 2))
        assertEquals("a full passage moves down", 1..5, LyricQuote.toggle(0..4, 5))
        assertEquals("a full passage moves up", 2..6, LyricQuote.toggle(3..7, 2))
        assertEquals("first line leaves", 4..5, LyricQuote.toggle(3..5, 3))
        assertEquals("last line leaves", 3..4, LyricQuote.toggle(3..5, 5))
        assertEquals("a line inside starts again", 4..4, LyricQuote.toggle(3..5, 4))
        assertEquals("a distant line starts again", 9..9, LyricQuote.toggle(3..5, 9))
        assertEquals("the only line stays", 3..3, LyricQuote.toggle(3..3, 3))
    }

    @Test fun shortWordsStayWithTheNextWord() {
        assertEquals("Письма, в\u00A0небо уходя", tidyBreaks("Письма, в небо уходя"))
        assertEquals("И\u00A0я\u00A0на\u00A0крыше «в\u00A0тени» был", tidyBreaks("И я на крыше «в тени» был"))
        assertEquals("nothing to join", "Stay a", tidyBreaks("Stay a"))
    }

    @Test fun fileNamesAreAcceptedByAnyFileSystem() {
        assertEquals("Lirix — AC DC What", ShareManager.fileName("Lirix — AC/DC: \"What?\""))
        assertEquals("Lirix", ShareManager.fileName("///"))
        assertTrue(ShareManager.fileName("Очень длинное название ".repeat(20)).length <= 80)
    }
}
