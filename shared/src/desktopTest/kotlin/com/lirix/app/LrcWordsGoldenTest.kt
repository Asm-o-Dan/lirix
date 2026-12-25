package com.lirix.app

import com.lirix.app.feature.lyrics.KaraokeLine
import com.lirix.app.feature.lyrics.KaraokeWord
import com.lirix.app.feature.lyrics.LrcWords
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The same vectors as auto-karaoke/tests/test_word_lines.py: the generator writes what Lirix reads. */
class LrcWordsGoldenTest {
    private val path = "auto-karaoke/tests/golden/lrc_words_v1.json"
    private val root = Json.parseToJsonElement(
        (listOf("../$path", path).map(::File).firstOrNull { it.isFile } ?: error("$path not found")).readText(Charsets.UTF_8)
    ).jsonObject

    private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun writtenLinesReadBack() {
        val vectors = root.getValue("write").jsonArray.map { it.jsonObject }
        assertTrue(vectors.size >= 4)
        for (vector in vectors) {
            val words = vector.getValue("words").jsonArray.map { word ->
                val (start, end, from, to) = word.jsonArray.map { it.jsonPrimitive.long }
                KaraokeWord(start.toInt(), end.toInt(), from, to)
            }
            val line = KaraokeLine(vector.getValue("lineMs").jsonPrimitive.long, vector.string("text"), words)
            assertEquals(vector.string("tag"), LrcWords.formatTag(line))
            assertEquals(words, LrcWords.parseTag(vector.string("tag"), line.text, line.timestampMs))
        }
    }

    @Test
    fun timesThatDoNotFitAreIgnored() {
        for (vector in root.getValue("ignored").jsonArray.map { it.jsonObject }) {
            assertEquals(vector.string("why"), emptyList<KaraokeWord>(), LrcWords.parseTag(vector.string("tag"), vector.string("text"), 0L))
            assertTrue(LrcWords.isTag(vector.string("tag")))
        }
    }
}
