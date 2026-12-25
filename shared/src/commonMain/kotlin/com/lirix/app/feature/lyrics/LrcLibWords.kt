package com.lirix.app.feature.lyrics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Word times that LRCLIB sends next to `syncedLyrics` in the field `lyricsfile` (draft YAML format 1.0,
 * https://github.com/tranxuanthang/lyricsfile). Only what is needed is read, line by line; the format is
 * a draft and the data come from strangers, so anything unexpected just leaves the ordinary lines.
 */
object LrcLibWords {
    private const val MAX_LENGTH = 512 * 1024
    private const val SAME_LINE_MS = 15L
    /** A word without its own end is not held through a long pause. */
    private const val MAX_OPEN_WORD_MS = 2_500L
    private val FIELD = Regex("""^( *)(- +)?([a-z_]+):(?: +(.*))?$""")
    private val SPACES = Regex("""\s+""")

    private class Timed(var text: String = "", var startMs: Long? = null, var endMs: Long? = null, val words: MutableList<Timed> = mutableListOf())

    /** [merge] with the `lyricsfile` of a JSON record of the LRCLIB API. */
    fun mergeRecord(syncedLrc: String, record: String): String {
        if ("\"lyricsfile\"" !in record) return syncedLrc
        val file = runCatching { (Json.parseToJsonElement(record) as? JsonObject)?.get("lyricsfile") as? JsonPrimitive }.getOrNull()
        return merge(syncedLrc, file?.contentOrNull)
    }

    /** [syncedLrc] with a word line (see [LrcWords]) under every line whose words are known and fit. */
    fun merge(syncedLrc: String, lyricsfile: String?): String {
        if (lyricsfile.isNullOrBlank() || lyricsfile.length > MAX_LENGTH || "words:" !in lyricsfile) return syncedLrc
        val timed = parse(lyricsfile).filter { it.startMs != null && it.words.isNotEmpty() }
        if (timed.isEmpty()) return syncedLrc
        return syncedLrc.lineSequence().joinToString("\n") { raw ->
            val line = LrcSyncEngine.parseLrcLinesStrict(raw).singleOrNull() ?: return@joinToString raw
            val tag = timed.filter { kotlin.math.abs(it.startMs!! - line.timestampMs) <= SAME_LINE_MS }
                .firstNotNullOfOrNull { tagFor(line, it) }
            if (tag == null) raw else "$raw\n$tag"
        }
    }

    private fun tagFor(line: KaraokeLine, source: Timed): String? {
        if (source.words.joinToString("") { it.text }.replace(SPACES, "") != line.text.replace(SPACES, "")) return null
        var at = 0
        val words = source.words.mapIndexedNotNull { index, word ->
            val text = word.text.trim()
            if (text.isEmpty()) return@mapIndexedNotNull null
            val start = line.text.indexOf(text, at).takeIf { it >= 0 } ?: return null
            at = start + text.length
            val from = word.startMs ?: return null
            val next = source.words.getOrNull(index + 1)?.startMs ?: source.endMs ?: (from + MAX_OPEN_WORD_MS)
            KaraokeWord(start, at, from, word.endMs ?: next.coerceIn(from, from + MAX_OPEN_WORD_MS))
        }
        // A word may start a moment before its line; the tag counts from the line.
        val tag = LrcWords.formatTag(line.copy(words = words.map {
            it.copy(startMs = it.startMs.coerceAtLeast(line.timestampMs), endMs = it.endMs.coerceAtLeast(line.timestampMs))
        })) ?: return null
        return tag.takeIf { LrcWords.parseTag(it, line.text, line.timestampMs).size == words.size }
    }

    private fun parse(yaml: String): List<Timed> {
        val lines = mutableListOf<Timed>()
        var inLines = false
        var inWords = false
        var itemIndent = -1
        var current: Timed? = null
        for (raw in yaml.lineSequence()) {
            val match = FIELD.matchEntire(raw.trimEnd()) ?: continue
            val indent = match.groupValues[1].length
            val opensItem = match.groupValues[2].isNotEmpty()
            val key = match.groupValues[3]
            val value = match.groupValues[4]
            if (indent == 0 && !opensItem) {
                inLines = key == "lines"
                continue
            }
            if (!inLines) continue
            if (opensItem) {
                if (itemIndent < 0) itemIndent = indent
                if (indent <= itemIndent) {
                    inWords = false
                    current = Timed().also { lines += it }
                } else if (inWords) {
                    current = Timed().also { lines.last().words += it }
                } else continue
            }
            val target = current ?: continue
            when (key) {
                "words" -> inWords = true
                "text" -> target.text = scalar(value)
                "start_ms" -> target.startMs = value.toLongOrNull()?.takeIf { it >= 0 }
                "end_ms" -> target.endMs = value.toLongOrNull()?.takeIf { it >= 0 }
            }
        }
        return lines
    }

    /** A one-line YAML scalar. A folded one comes out cut short, does not fit its line and is ignored. */
    private fun scalar(value: String): String = when {
        value.length >= 2 && value.startsWith('\'') && value.endsWith('\'') -> value.substring(1, value.length - 1).replace("''", "'")
        value.length >= 2 && value.startsWith('"') && value.endsWith('"') -> unescape(value.substring(1, value.length - 1))
        else -> value
    }

    private fun unescape(value: String): String = buildString {
        var index = 0
        while (index < value.length) {
            val char = value[index++]
            if (char != '\\' || index >= value.length) { append(char); continue }
            when (val code = value[index++]) {
                'x', 'u' -> {
                    val digits = if (code == 'x') 2 else 4
                    val hex = value.drop(index).take(digits)
                    val point = hex.takeIf { it.length == digits }?.toIntOrNull(16)
                    if (point != null) { append(point.toChar()); index += digits }
                }
                'n', 't' -> append(' ')
                else -> append(code)
            }
        }
    }
}
