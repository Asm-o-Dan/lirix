package com.lirix.app

import com.lirix.app.feature.lyrics.KaraokeLine
import com.lirix.app.feature.lyrics.KaraokeStudioEdit
import com.lirix.app.feature.lyrics.KaraokeStudioEngine
import com.lirix.app.feature.lyrics.KaraokeStudioResult
import com.lirix.app.feature.lyrics.KaraokeWord
import com.lirix.app.feature.lyrics.LrcSyncEngine
import com.lirix.app.feature.lyrics.LrcWords
import com.lirix.app.feature.lyrics.nextWordChangeMs
import com.lirix.app.feature.lyrics.sungChars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcWordsTest {
    private val lrc = """
        [00:12.40]Morning light
        [re:words/1 13 0@0-350 8@380-700]
        [00:16.00]Paper boats
    """.trimIndent()

    private fun parse(text: String) = LrcSyncEngine.parseLrcLinesStrict(text)

    @Test
    fun wordLinesJoinTheLineAbove() {
        assertEquals(
            listOf(
                KaraokeLine(12_400, "Morning light", listOf(KaraokeWord(0, 7, 12_400, 12_750), KaraokeWord(8, 13, 12_780, 13_100))),
                KaraokeLine(16_000, "Paper boats")
            ),
            parse(lrc)
        )
    }

    @Test
    fun anOrdinaryLrcIsReadAsBefore() {
        val plain = LrcWords.strip(lrc)
        assertEquals("[00:12.40]Morning light\n[00:16.00]Paper boats", plain)
        assertEquals(parse(lrc).map { it.copy(words = emptyList()) }, parse(plain))
    }

    @Test
    fun aWordLineWithoutItsLineBelongsToNobody() {
        val tag = "[re:words/1 13 0@0-350 8@380-700]"
        assertEquals(emptyList<KaraokeLine>(), parse(tag))
        // The line above is a pause, a header or a broken line, not the song line before it.
        for (between in listOf("[00:13.00]", "[ar:Someone]", "words without a time")) {
            assertEquals(between, listOf(KaraokeLine(12_400, "Morning light")), parse("[00:12.40]Morning light\n$between\n$tag"))
        }
    }

    @Test
    fun repeatedLinesKeepTheirOwnWords() {
        val chorus = parse("[00:20.00]la la\n[re:words/1 5 0@0-100 3@200-300]\n[00:10.00]la la\n[re:words/1 5 0@0-400 3@500-900]")
        assertEquals(listOf(10_000L, 20_000L), chorus.map { it.timestampMs })
        assertEquals(listOf(10_500L, 20_200L), chorus.map { it.words[1].startMs })
    }

    @Test
    fun inlineMarksOfOtherPlayersAreRead() {
        val expected = listOf(KaraokeWord(0, 7, 12_400, 12_780), KaraokeWord(8, 13, 12_780, 13_100))
        for (line in listOf("[00:12.40]<00:12.40>Morning <00:12.78>light<00:13.10>", "[00:12.40] <00:12.40> Morning <00:12.78> light <00:13.10>")) {
            assertEquals(line, listOf(KaraokeLine(12_400, "Morning light", expected)), parse(line))
        }
        // Syllables stay glued together.
        assertEquals("Morning", parse("[00:12.40]<00:12.40>Mor<00:12.60>ning").single().text)
        // Unusable marks still never show up in the text.
        assertEquals(KaraokeLine(12_400, "Morning light"), parse("[00:12.40]<00:12.78>Morning <00:12.40>light").single())
    }

    @Test
    fun theFillMovesWithinWordsAndRestsBetweenThem() {
        val line = parse(lrc).first()
        assertEquals(0f, line.sungChars(12_000), 0f)
        assertEquals(3.5f, line.sungChars(12_575), 0.001f)
        assertEquals(7f, line.sungChars(12_760), 0f)
        assertEquals(10.5f, line.sungChars(12_940), 0.001f)
        assertEquals(13f, line.sungChars(20_000), 0f)
        assertEquals(7f, line.sungChars(12_401, wholeWords = true), 0f)
        assertEquals(11f, KaraokeLine(0, "Paper boats").sungChars(0), 0f)
        assertEquals(12_400L, line.nextWordChangeMs(12_000))
        assertEquals(12_575L, line.nextWordChangeMs(12_575))
        assertEquals(12_780L, line.nextWordChangeMs(12_760))
        assertNull(line.nextWordChangeMs(13_100))
    }

    @Test
    fun aFileReplacesTheLinesAndCanBeUndone() {
        val empty = KaraokeStudioEngine.createSession("song", "Old line", null, 60_000)
        fun load(text: String) = KaraokeStudioEngine.reduce(empty, KaraokeStudioEdit.LoadLrc(text))
        val loaded = (load("[ar:Someone]\n$lrc") as KaraokeStudioResult.Accepted).state
        assertEquals(listOf("Morning light", "Paper boats"), loaded.lines.map { it.text })
        assertEquals(parse(lrc).first().words, parse(KaraokeStudioEngine.exportLrc(loaded)!!).first().words)
        assertEquals(empty.lines, (KaraokeStudioEngine.reduce(loaded, KaraokeStudioEdit.Undo) as KaraokeStudioResult.Accepted).state.lines)
        for (bad in listOf("", "just words", "[01:30.00]A longer song")) {
            assertTrue(bad, load(bad) is KaraokeStudioResult.Rejected)
        }
    }

    @Test
    fun theStudioKeepsWordsOfUntouchedLines() {
        var state = KaraokeStudioEngine.createSession("song", "", lrc, 60_000)
        assertEquals(listOf("Morning light", "Paper boats"), state.lines.map { it.text })
        state = (KaraokeStudioEngine.reduce(state, KaraokeStudioEdit.Nudge(0, 500)) as KaraokeStudioResult.Accepted).state
        val saved = parse(KaraokeStudioEngine.exportLrc(state)!!)
        // The line moved by half a second and its words moved with it.
        assertEquals(listOf(12_900L, 13_280L), saved[0].words.map { it.startMs })
        assertTrue(saved[1].words.isEmpty())
        val retyped = KaraokeStudioEngine.reduce(state, KaraokeStudioEdit.ReplaceText("Morning lights\nPaper boats"))
        assertTrue((retyped as KaraokeStudioResult.Accepted).state.lines.all { it.wordTag == null })
    }
}
