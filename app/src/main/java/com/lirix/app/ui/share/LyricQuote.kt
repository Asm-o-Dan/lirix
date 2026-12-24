package com.lirix.app.ui.share

import com.lirix.app.feature.lyrics.GuitarChordDictionary
import com.lirix.app.feature.lyrics.LrcSyncEngine

/** Lines of a song that can stand on a card, and the one being sung when the card is opened. */
internal data class QuotableLyrics(val lines: List<String>, val current: Int) {
    companion object {
        val NONE = QuotableLyrics(emptyList(), 0)

        /** Timed lyrics win: only they know the [positionMs] line. Section titles and pauses are not lines. */
        fun of(synced: String?, plain: String?, positionMs: Long): QuotableLyrics {
            val timed = synced?.let(LrcSyncEngine::parseLrcLinesStrict).orEmpty().filter { isSung(it.text) }
            if (timed.isNotEmpty()) {
                return QuotableLyrics(timed.map { it.text.trim() }, timed.indexOfLast { it.timestampMs <= positionMs }.coerceAtLeast(0))
            }
            val text = plain?.takeIf { it.isNotBlank() }?.let(LrcSyncEngine::sanitizePlainText) ?: return NONE
            return QuotableLyrics(text.lines().map { it.trim() }.filter(::isSung), 0)
        }

        private val section = Regex("""^(\[.*]|\|.*\|:?)$""")

        private fun isSung(line: String): Boolean {
            val text = line.trim()
            return text.any(Char::isLetter) && !section.matches(text) && !text.split(' ').all { it.isEmpty() || GuitarChordDictionary.isChordToken(it) }
        }
    }
}

/** Ties short words to the next one, so a line of type never ends with a lonely preposition. */
internal fun tidyBreaks(text: String): String = text.replace(shortWord, "$1\u00A0")

private val shortWord = Regex("""(?<=^|[\s\u00A0("«„“])(\p{L}{1,2}) (?=\S)""")

/** The lines chosen for a card: neighbours only, so the quote stays a real passage of the song. */
internal object LyricQuote {
    const val MAX_LINES = 5

    /** The line being sung and the one after it. */
    fun around(current: Int, count: Int): IntRange {
        if (count <= 0) return IntRange.EMPTY
        val first = current.coerceIn(0, count - 1)
        return first..(first + 1).coerceAtMost(count - 1)
    }

    /**
     * A neighbour of the passage joins it (a full passage moves by one line), its first or last line
     * leaves it, and any other line starts a new passage. At least one line always stays.
     */
    fun toggle(chosen: IntRange, line: Int): IntRange {
        if (chosen.isEmpty()) return line..line
        val full = chosen.last - chosen.first + 1 >= MAX_LINES
        return when {
            line == chosen.last + 1 -> (if (full) chosen.first + 1 else chosen.first)..line
            line == chosen.first - 1 -> line..(if (full) chosen.last - 1 else chosen.last)
            chosen.first == chosen.last -> line..line
            line == chosen.first -> chosen.first + 1..chosen.last
            line == chosen.last -> chosen.first..chosen.last - 1
            else -> line..line
        }
    }
}
