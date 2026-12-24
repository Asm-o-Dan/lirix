package com.lirix.app.translations

/**
 * Takes apart an original and its translation that were saved as one text. Many pages print them
 * together: on one line ("Taken away to the dark side Окажемся на темной стороне!"), line under
 * line, or verse under verse. The two languages are told apart by their alphabets, so a pair in one
 * alphabet (English and Spanish) is left as it is: nothing is ever guessed.
 */
object BilingualText {
    /** Share of the translated lines that must follow the pattern before the text is taken apart. */
    private const val EVIDENCE = 0.6
    private const val PAIRED = 0.8
    /** Foreign letters tolerated on the wrong side of a line: names, brands, a stray refrain. */
    private const val STRAY = 0.2
    private const val STRAY_NAMES = 0.35
    private const val WHOLE_TEXT_LINES = 4

    private enum class Side { ORIGINAL, TRANSLATION, NEUTRAL }

    private class Line(val text: String, val side: Side, val halves: Pair<String, String>?)

    /** The same document with originals separated, or [document] itself when it already is or no pattern is found. */
    fun repair(document: SongTranslation): SongTranslation {
        if (document.aligned || document.blocks.any { it.original.isNotBlank() }) return document
        val lines = document.blocks.flatMap { it.translated.lines() }.map(String::trim).filter(String::isNotEmpty)
        val split = split(lines, document.language) ?: return document
        return document.copy(blocks = split.first, aligned = split.second)
    }

    /** Blocks and whether they are aligned; null when [lines] do not mix two alphabets in a known pattern. */
    internal fun split(lines: List<String>, language: String): Pair<List<TranslationBlock>, Boolean>? {
        val parsed = lines.map { parse(it, language) }
        val content = parsed.filterNot { isSection(it.text) }
        val translated = content.count { it.side == Side.TRANSLATION || it.halves != null }
        val inline = content.count { it.halves != null }
        if (inline >= 2 && inline >= translated * EVIDENCE) return parsed.map(::inlineBlock) to true
        return byRuns(parsed)
    }

    private fun inlineBlock(line: Line): TranslationBlock = when {
        isSection(line.text) -> TranslationBlock(line.text, line.text, section = true)
        line.halves != null -> TranslationBlock(line.halves.first, line.halves.second)
        line.side == Side.ORIGINAL -> TranslationBlock(line.text, "")
        else -> TranslationBlock("", line.text)
    }

    /** Line under line and verse under verse: an original run followed by a translated run of the same length. */
    private fun byRuns(lines: List<Line>): Pair<List<TranslationBlock>, Boolean>? {
        class Run(val side: Side, val lines: MutableList<String>)
        val runs = mutableListOf<Run>()
        for (line in lines) {
            if (isSection(line.text)) { runs += Run(Side.NEUTRAL, mutableListOf(line.text)); continue }
            // A line without letters ("...") belongs to whatever it stands in.
            val side = if (line.side == Side.NEUTRAL) runs.lastOrNull()?.side ?: continue else line.side
            val last = runs.lastOrNull()
            if (last != null && last.side == side && side != Side.NEUTRAL) last.lines += line.text
            else runs += Run(side, mutableListOf(line.text))
        }
        val content = runs.filter { it.side != Side.NEUTRAL }
        if (content.none { it.side == Side.ORIGINAL } || content.none { it.side == Side.TRANSLATION }) return null
        val blocks = mutableListOf<TranslationBlock>()
        var paired = 0
        var index = 0
        while (index < runs.size) {
            val run = runs[index]
            val next = runs.getOrNull(index + 1)
            when {
                run.side == Side.NEUTRAL -> run.lines.forEach { blocks += TranslationBlock(it, it, section = true) }
                run.side == Side.ORIGINAL && next?.side == Side.TRANSLATION && next.lines.size == run.lines.size -> {
                    run.lines.zip(next.lines).forEach { (original, translation) -> blocks += TranslationBlock(original, translation) }
                    paired += next.lines.size
                    index++
                }
                run.side == Side.ORIGINAL -> run.lines.forEach { blocks += TranslationBlock(it, "") }
                else -> run.lines.forEach { blocks += TranslationBlock("", it) }
            }
            index++
        }
        val translated = content.filter { it.side == Side.TRANSLATION }.sumOf { it.lines.size }
        if (paired >= 2 && paired >= translated * PAIRED) return blocks to true
        // The whole original, then the whole translation, with different line counts: two separate texts.
        if (content.size == 2 && content[0].side == Side.ORIGINAL && content.all { it.lines.size >= WHOLE_TEXT_LINES })
            return listOf(TranslationBlock(content[0].lines.joinToString("\n"), "")) +
                content[1].lines.map { TranslationBlock("", it) } to false
        return null
    }

    private fun parse(text: String, language: String): Line {
        val sides = text.map { sideOf(it, language) }
        val total = sides.count { it != Side.NEUTRAL }
        val translatedTotal = sides.count { it == Side.TRANSLATION }
        val originalTotal = total - translatedTotal
        val whole = when {
            total == 0 -> Side.NEUTRAL
            translatedTotal * 2 >= total -> Side.TRANSLATION
            else -> Side.ORIGINAL
        }
        if (originalTotal == 0 || translatedTotal == 0) return Line(text, whole, null)
        // The boundary with the fewest letters on the wrong side.
        var best = -1
        var fewest = Int.MAX_VALUE
        var pure = false
        var originalBefore = 0
        var translatedBefore = 0
        var previous = -1
        sides.forEachIndexed { index, side ->
            if (side == Side.NEUTRAL) return@forEachIndexed
            if (side == Side.TRANSLATION && previous >= 0 && sides[previous] == Side.ORIGINAL) {
                val wrong = translatedBefore + (originalTotal - originalBefore)
                if (wrong < fewest) { fewest = wrong; best = index; pure = translatedBefore == 0 }
            }
            if (side == Side.TRANSLATION) translatedBefore++ else originalBefore++
            previous = index
        }
        // Names keep their letters in a translation ("Вниз, в New York"), so more of them may stand after a clean original.
        if (best < 0 || fewest > total * (if (pure) STRAY_NAMES else STRAY)) return Line(text, whole, null)
        val cut = boundary(text, best, sides)
        val original = text.substring(0, cut).trimEnd { it.isWhitespace() || it in SEPARATORS }
        val translation = text.substring(cut).trimStart { it.isWhitespace() || it in SEPARATORS }
        return if (original.isEmpty() || translation.isEmpty()) Line(text, whole, null) else Line(text, whole, original to translation)
    }

    /** Where the translation starts: its first letter, or the opening quote, bracket or number right before it. */
    private fun boundary(text: String, firstLetter: Int, sides: List<Side>): Int {
        var lastOriginal = firstLetter - 1
        while (sides[lastOriginal] == Side.NEUTRAL) lastOriginal--
        val space = (firstLetter - 1 downTo lastOriginal + 1).firstOrNull { text[it].isWhitespace() }
        if (space != null) return space + 1
        return (lastOriginal + 1 until firstLetter).firstOrNull { text[it] in OPENING } ?: firstLetter
    }

    private fun sideOf(char: Char, language: String): Side = when {
        !char.isLetter() -> Side.NEUTRAL
        when (language) {
            "ru" -> char in 'Ѐ'..'ԯ'
            "zh" -> char in '㐀'..'鿿'
            else -> char in 'A'..'Z' || char in 'a'..'z' || char in 'À'..'ɏ'
        } -> Side.TRANSLATION
        else -> Side.ORIGINAL
    }

    private fun isSection(text: String) = text.length in 3..62 && text.startsWith('[') && text.endsWith(']')

    private const val SEPARATORS = "—–-/|=•·"
    private const val OPENING = "«„“\"'([{"
}
