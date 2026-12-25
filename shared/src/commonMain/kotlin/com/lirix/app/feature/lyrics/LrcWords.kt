package com.lirix.app.feature.lyrics

/** One sung word: characters [start, end) of the line's text and when they are sung, in song time. */
data class KaraokeWord(val start: Int, val end: Int, val startMs: Long, val endMs: Long)

/**
 * Word times inside an LRC (contract `.sdd/contracts/lrc_words_v1.md`).
 *
 * Lirix keeps them in a line of their own, right under the sung line:
 * ```
 * [00:12.40]Morning light
 * [re:words/1 13 0@0-350 8@380-700]
 * ```
 * 13 is the length of the text, `8@380-700` a word that begins at character 8 and is sung from 380 to
 * 700 ms after the line's own time. `re` is a standard LRC header, so players, released versions of
 * Lirix (with their Studio) and LRC Hub v1 skip the line and see an ordinary LRC.
 *
 * The common inline form `[00:12.40]<00:12.40>Morning <00:12.78>light` is read as well, never written.
 * Times that do not fit the text are ignored: the line stays, highlighted as a whole.
 */
object LrcWords {
    private const val PREFIX = "[re:words/"
    private val TAG = Regex("""^\[re:words/1 (\d{1,5})((?: \d{1,5}@\d{1,7}-\d{1,7})+)]$""")
    private val ENTRY = Regex("""(\d+)@(\d+)-(\d+)""")
    private val INLINE = Regex("""<(\d{1,4}):(\d{2})(?:[.:](\d{1,3}))?>""")

    /** Any version: a newer one cannot be read, but it is still not a line of the song. */
    fun isTag(line: String): Boolean = line.trimStart().startsWith(PREFIX)

    /** The LRC without word lines, for places that need the plain line format. */
    fun strip(lrc: String): String =
        if (PREFIX !in lrc) lrc else lrc.lines().filterNot(::isTag).joinToString("\n")

    fun parseTag(tag: String, text: String, lineMs: Long): List<KaraokeWord> {
        val match = TAG.matchEntire(tag.trim()) ?: return emptyList()
        if (match.groupValues[1].toInt() != text.length) return emptyList()
        val entries = ENTRY.findAll(match.groupValues[2]).map { entry -> entry.groupValues.drop(1).map { it.toInt() } }.toList()
        return build(text, entries.map { it[0] }, entries.map { lineMs + it[1] }, entries.map { lineMs + it[2] })
    }

    fun formatTag(line: KaraokeLine): String? {
        if (line.words.isEmpty()) return null
        return line.words.joinToString(" ", "${PREFIX}1 ${line.text.length} ", "]") {
            "${it.start}@${it.startMs - line.timestampMs}-${it.endMs - line.timestampMs}"
        }
    }

    /** Splits `<mm:ss.xx>` marks off the text; the text comes back clean even when the times are unusable. */
    internal fun parseInline(raw: String): Pair<String, List<KaraokeWord>> {
        val marks = INLINE.findAll(raw).toList()
        if (marks.isEmpty()) return raw to emptyList()
        val text = StringBuilder()
        fun append(part: String) {
            for (char in part) {
                if (!char.isWhitespace()) text.append(char)
                else if (text.isNotEmpty() && text.last() != ' ') text.append(' ')
            }
        }
        append(raw.substring(0, marks.first().range.first))
        val starts = mutableListOf<Int>()
        val from = mutableListOf<Long>()
        val to = mutableListOf<Long>()
        marks.forEachIndexed { index, mark ->
            val (minutes, seconds, fraction) = mark.destructured
            val at = minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fraction.padEnd(3, '0').toLong()
            if (to.size < from.size) to += at
            val sung = raw.substring(mark.range.last + 1, marks.getOrNull(index + 1)?.range?.first ?: raw.length)
            if (sung.isNotBlank()) {
                if (sung.first().isWhitespace()) append(" ")
                starts += text.length
                from += at
            }
            append(sung)
        }
        // The last word has no closing mark: a rough length by its letters.
        if (to.size < from.size) to += from.last() + ((text.length - starts.last()) * 70L).coerceIn(200L, 1_000L)
        val clean = text.toString().trimEnd()
        return clean to build(clean, starts, from, to)
    }

    /** Words in reading order that lie inside [text]; an empty list when anything about them is off. */
    private fun build(text: String, starts: List<Int>, from: List<Long>, to: List<Long>): List<KaraokeWord> {
        val words = starts.indices.map { index ->
            val next = starts.getOrElse(index + 1) { text.length }
            if (starts[index] >= next || next > text.length) return emptyList()
            var end = next
            while (end > starts[index] && text[end - 1].isWhitespace()) end--
            if (end == starts[index] || to[index] < from[index]) return emptyList()
            if (index > 0 && from[index] < from[index - 1]) return emptyList()
            // Words sung into each other: the earlier one gives way.
            KaraokeWord(starts[index], end, from[index], minOf(to[index], from.getOrElse(index + 1) { Long.MAX_VALUE }))
        }
        return words
    }
}

/**
 * How much of the line is sung at [positionMs], in characters; a fraction is a part of a letter.
 * Between words it rests at the end of the last one. [wholeWords] lights a word at once (reduced motion).
 * A line without word times is sung as a whole.
 */
fun KaraokeLine.sungChars(positionMs: Long, wholeWords: Boolean = false): Float {
    if (words.isEmpty()) return text.length.toFloat()
    val word = words.lastOrNull { it.startMs <= positionMs } ?: return 0f
    if (wholeWords || positionMs >= word.endMs) return word.end.toFloat()
    return word.start + (word.end - word.start) * ((positionMs - word.startMs).toFloat() / (word.endMs - word.startMs))
}

/** When [sungChars] moves again: now while a word is being sung, null after the last one. */
fun KaraokeLine.nextWordChangeMs(positionMs: Long, wholeWords: Boolean = false): Long? = when {
    !wholeWords && words.any { positionMs >= it.startMs && positionMs < it.endMs } -> positionMs
    else -> words.firstOrNull { it.startMs > positionMs }?.startMs
}
