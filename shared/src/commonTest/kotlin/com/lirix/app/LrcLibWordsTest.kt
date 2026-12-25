package com.lirix.app

import com.lirix.app.feature.lyrics.KaraokeWord
import com.lirix.app.feature.lyrics.LrcLibWords
import com.lirix.app.feature.lyrics.LrcSyncEngine
import com.lirix.app.feature.lyrics.LrcWords
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LrcLibWordsTest {
    private val lrc = "[00:12.40] Morning light, it's here\n[00:16.00] \n[00:20.00] Paper boats\n[00:24.00] Гаснет фонарь"

    /** Shaped like the answers of LRCLIB: list items without an indent, words without an end, a trailing space in quotes. */
    private val file = """
        version: '1.0'
        metadata:
          title: Invented Song
          duration_ms: 60000
        lines:
        - text: Morning light, it's here
          start_ms: 12400
          end_ms: 14000
          words:
          - text: 'Morning '
            start_ms: 12380
          - text: 'light, '
            start_ms: 12780
          - text: 'it''s '
            start_ms: 13100
            end_ms: 13200
          - text: here
            start_ms: 13400
        - text: ''
          start_ms: 16000
        - text: Another text
          start_ms: 20000
          words:
          - text: 'Another '
            start_ms: 20000
          - text: text
            start_ms: 20400
        - text: "\u0413аснет фонарь"
          start_ms: 24000
          words:
          - text: "\u0413аснет "
            start_ms: 24000
          - text: фонарь
            start_ms: 24500
        plain: |
          Morning light, it's here
          words: 1
    """.trimIndent()

    @Test
    fun wordsOfTheSameLinesAreTaken() {
        val lines = LrcSyncEngine.parseLrcLinesStrict(LrcLibWords.merge(lrc, file)).associateBy { it.text }
        assertEquals(
            listOf(KaraokeWord(0, 7, 12_400, 12_780), KaraokeWord(8, 14, 12_780, 13_100), KaraokeWord(15, 19, 13_100, 13_200), KaraokeWord(20, 24, 13_400, 14_000)),
            lines.getValue("Morning light, it's here").words
        )
        // The end of the last word is unknown here: it is not held forever.
        assertEquals(listOf(24_000L to 24_500L, 24_500L to 27_000L), lines.getValue("Гаснет фонарь").words.map { it.startMs to it.endMs })
        assertTrue(lines.getValue("Paper boats").words.isEmpty(), "words of another text")
    }

    @Test
    fun theLinesThemselvesNeverChange() {
        assertEquals(lrc, LrcWords.strip(LrcLibWords.merge(lrc, file)))
        for (bad in listOf(null, "", "words:", "lines:\n- words:\n  - text: x", file.replace("start_ms: 1", "start_ms: -1"), file.take(400), "{\"words:\": 1}")) {
            assertEquals(lrc, LrcWords.strip(LrcLibWords.merge(lrc, bad)))
        }
        assertEquals("not an lrc", LrcLibWords.merge("not an lrc", file))
    }

    @Test
    fun aRecordOfTheApiIsRead() {
        val record = buildJsonObject { put("id", 1); put("syncedLyrics", lrc); put("lyricsfile", file) }.toString()
        assertEquals(LrcLibWords.merge(lrc, file), LrcLibWords.mergeRecord(lrc, record))
        for (other in listOf("", "{}", "{\"lyricsfile\":null}", "{\"lyricsfile\":[1]}", "{\"lyricsfile\":", "[\"lyricsfile\"]")) {
            assertEquals(lrc, LrcLibWords.mergeRecord(lrc, other), other)
        }
    }
}
