package com.lirix.app.ui.player

import com.lirix.app.feature.lyrics.ChordTransposer
import com.lirix.app.feature.lyrics.GuitarChordDictionary
import com.lirix.app.feature.lyrics.LrcSyncEngine

/** A chord pinned to one character of its line: the letter it is played on. */
internal data class ChordAnchor(val offset: Int, val chord: String)

internal enum class ChordLineKind {
    /** Words, with the chords standing over their syllables. */
    LYRIC,
    /** Chords without words: an intro, a solo. The anchors mark the chords inside the text. */
    CHORDS,
    /** «Припев:», «[Verse 1]». */
    LABEL,
    /** Guitar tablature: only makes sense in a fixed-width font. */
    TAB,
    BLANK
}

internal data class ChordSheetLine(
    val text: String,
    val kind: ChordLineKind,
    val anchors: List<ChordAnchor> = emptyList()
)

private const val NBSP = '\u00A0'
private val TOKEN = Regex("""\S+""")
private val WRAPPING = charArrayOf('[', ']', '(', ')', '{', '}', '|', ',', ';', ':')
private val TAB_LINE = Regex("""^\s*(?:[A-Ha-h][#b]?\s*)?[|:]?[-\dhpbrsx~/\\|()\s^*]{8,}$""")
private val LABEL_LINE = Regex("""^\s*(?:\[[^\[\]]{1,40}]\s*:?|\{[^{}]{1,40}\}|[^\[\]]{1,28}:)\s*$""")

/**
 * Reads a chord sheet in either of its spellings — chords on their own line above the words, or in
 * brackets inside them — into lines whose chords are pinned to characters. Pinned chords keep their
 * syllable in any font, at any text size and after a line wrap.
 */
internal fun parseChordSheet(source: String, semitones: Int = 0): List<ChordSheetLine> {
    // A sheet that arrived as one run-on line is split into verses first.
    val runOn = source.length > 80 && source.lines().count { it.isNotBlank() } <= 2 && source.lines().none(::isChordLine)
    val text = if (runOn) LrcSyncEngine.sanitizePlainText(source) else source
    val raw = text.replace("\t", "    ").lines().map { it.trimEnd() }
    val sheet = ArrayList<ChordSheetLine>(raw.size)
    var index = 0
    while (index < raw.size) {
        val line = raw[index++]
        if (line.isBlank()) {
            if (sheet.isNotEmpty() && sheet.last().kind != ChordLineKind.BLANK) sheet += ChordSheetLine("", ChordLineKind.BLANK)
            continue
        }
        if (isTabLine(line)) {
            sheet += ChordSheetLine(line, ChordLineKind.TAB)
            continue
        }
        val (words, inline) = splitInlineChords(line)
        if (inline.isNotEmpty()) {
            sheet += if (words.isBlank()) chordsOnly(inline.joinToString("   ") { it.chord }, semitones) else lyric(words, inline, semitones)
            continue
        }
        if (isChordLine(line)) {
            val below = raw.getOrNull(index)
            if (below != null && isSung(below) && !line.contains(':')) {
                sheet += lyric(below, TOKEN.findAll(line).map { ChordAnchor(it.range.first, it.value) }.toList(), semitones)
                index++
            } else sheet += chordsOnly(line, semitones)
            continue
        }
        sheet += ChordSheetLine(line.trim(), if (LABEL_LINE.matches(line)) ChordLineKind.LABEL else ChordLineKind.LYRIC)
    }
    while (sheet.isNotEmpty() && sheet.last().kind == ChordLineKind.BLANK) sheet.removeAt(sheet.lastIndex)
    return sheet
}

/** Every chord of the sheet once, in playing order, as it is written there. */
internal fun List<ChordSheetLine>.playedChords(): List<String> = asSequence()
    .flatMap { it.anchors.asSequence() }
    .map { it.chord.trim(*WRAPPING) }
    .mapNotNull { chord -> chord.takeIf { GuitarChordDictionary.getChord(it) != null } ?: chord.substringBefore('/').takeIf { GuitarChordDictionary.getChord(it) != null } }
    .distinct()
    .toList()

private fun isSung(line: String): Boolean =
    line.isNotBlank() && !isTabLine(line) && !LABEL_LINE.matches(line) && splitInlineChords(line).second.isEmpty() && !isChordLine(line)

private fun isTabLine(line: String): Boolean = line.count { it == '-' } >= 6 && TAB_LINE.matches(line)

/** Strictly chords, or mostly chords with a remark: "Am C Dm (перебор)". */
private fun isChordLine(line: String): Boolean {
    if (ChordTransposer.isChordLine(line)) return true
    val tokens = TOKEN.findAll(line).map { it.value }.toList()
    return tokens.size > 2 && tokens.count(::isChord) * 2 > tokens.size
}

private fun isChord(token: String): Boolean {
    val name = token.trim(*WRAPPING)
    return name.firstOrNull()?.let { it in 'A'..'H' } == true && GuitarChordDictionary.isChordToken(name)
}

/** "[Am]Вчера я [C]видел" → the words alone and the places their chords stood at. */
private fun splitInlineChords(line: String): Pair<String, List<ChordAnchor>> {
    if ('[' !in line) return line to emptyList()
    val words = StringBuilder(line.length)
    val anchors = ArrayList<ChordAnchor>()
    var index = 0
    while (index < line.length) {
        val close = if (line[index] == '[') line.indexOf(']', index) else -1
        val chord = if (close > 0) line.substring(index + 1, close).trim() else ""
        if (chord.isNotEmpty() && isChord(chord)) {
            anchors += ChordAnchor(words.length, chord)
            index = close + 1
        } else words.append(line[index++])
    }
    return words.toString().trimEnd() to anchors
}

private fun lyric(words: String, anchors: List<ChordAnchor>, semitones: Int): ChordSheetLine {
    val indent = minOf(words.length - words.trimStart().length, anchors.minOf { it.offset })
    val line = StringBuilder(words.substring(indent))
    val sungLength = line.length
    val pinned = anchors.map { anchor ->
        val chord = ChordTransposer.transposeChord(anchor.chord, semitones)
        val offset = anchor.offset - indent
        if (offset < sungLength) ChordAnchor(offset, chord) else {
            // Played after the last word: the chord gets a blank of its own width, which may wrap as one piece.
            line.append(' ')
            ChordAnchor(line.length, chord).also { repeat(chord.length * 2 + 1) { line.append(NBSP) } }
        }
    }
    return ChordSheetLine(line.toString(), ChordLineKind.LYRIC, pinned)
}

private fun chordsOnly(line: String, semitones: Int): ChordSheetLine {
    val text = StringBuilder(line.length)
    val anchors = ArrayList<ChordAnchor>()
    TOKEN.findAll(line.trim()).forEach { token ->
        if (text.isNotEmpty()) text.append("   ")
        val chord = isChord(token.value)
        val shown = if (chord) ChordTransposer.transposeChord(token.value, semitones) else token.value
        if (chord) anchors += ChordAnchor(text.length, shown)
        text.append(shown)
    }
    return ChordSheetLine(text.toString(), ChordLineKind.CHORDS, anchors)
}
