package com.lirix.app.feature.lyrics

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Snapshot of the currently active karaoke line captured when switching from Karaoke
 * to another reading view (Plain Lyrics, Translations, or Chords).
 */
data class KaraokeLineAnchor(
    val lineIndex: Int,
    val totalLines: Int,
    val lineText: String,
    val previousLineText: String? = null,
    val nextLineText: String? = null,
    val requestId: Int = 0
) {
    companion object {
        fun fromLines(lines: List<String>, activeIndex: Int, requestId: Int): KaraokeLineAnchor? {
            if (lines.isEmpty() || activeIndex !in lines.indices) return null
            val activeText = lines[activeIndex].trim()
            val prevText = (activeIndex - 1 downTo 0).firstNotNullOfOrNull { idx ->
                lines[idx].trim().takeIf { it.isNotEmpty() }
            }
            val nextText = (activeIndex + 1 until lines.size).firstNotNullOfOrNull { idx ->
                lines[idx].trim().takeIf { it.isNotEmpty() }
            }
            return KaraokeLineAnchor(
                lineIndex = activeIndex,
                totalLines = lines.size,
                lineText = activeText,
                previousLineText = prevText,
                nextLineText = nextText,
                requestId = requestId
            )
        }
    }
}

/**
 * Resolves a [KaraokeLineAnchor] to the best matching line/block index in plain lyrics,
 * translation blocks, or chord sheets.
 *
 * Combines normalized text similarity, surrounding-line context (to disambiguate repeated
 * choruses), and relative position proximity, falling back to proportional index mapping
 * when text does not match (e.g. instrumental sections or unaligned translations).
 */
object KaraokeLineAnchorResolver {

    private val INLINE_CHORD_REGEX = Regex(
        """\[([A-H][#b]?(?:m|maj|min|dim|aug|sus2|sus4|add9|5|6|7|maj7|m7|mM7)?(?:/[A-H][#b]?)?)]""",
        RegexOption.IGNORE_CASE
    )
    private val NON_WORD_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    private const val MIN_TEXT_SIMILARITY = 0.45

    /**
     * Resolves [anchor] to an index in [targetLines].
     */
    fun resolveLineIndex(
        anchor: KaraokeLineAnchor,
        targetLines: List<String>
    ): Int? {
        if (targetLines.isEmpty()) return null
        val expectedRatio = if (anchor.totalLines > 1) {
            anchor.lineIndex.toDouble() / (anchor.totalLines - 1).toDouble()
        } else {
            0.0
        }.coerceIn(0.0, 1.0)

        val normalizedQuery = normalizeForMatch(anchor.lineText)
        val normalizedPrev = anchor.previousLineText?.let(::normalizeForMatch).orEmpty()
        val normalizedNext = anchor.nextLineText?.let(::normalizeForMatch).orEmpty()

        val eligibleIndices = mutableListOf<Int>()
        val normalizedCandidates = arrayOfNulls<String>(targetLines.size)

        for (i in targetLines.indices) {
            val raw = targetLines[i]
            val norm = normalizeForMatch(raw)
            if (norm.isNotEmpty()) {
                eligibleIndices.add(i)
                normalizedCandidates[i] = norm
            }
        }

        if (normalizedQuery.isNotEmpty() && eligibleIndices.isNotEmpty()) {
            var bestIndex = -1
            var bestScore = Double.NEGATIVE_INFINITY

            for (pos in eligibleIndices.indices) {
                val targetIdx = eligibleIndices[pos]
                val candidate = normalizedCandidates[targetIdx] ?: continue
                val baseSim = textSimilarity(normalizedQuery, candidate)
                if (baseSim < MIN_TEXT_SIMILARITY) continue

                val candidateRatio = if (targetLines.size > 1) {
                    targetIdx.toDouble() / (targetLines.size - 1).toDouble()
                } else {
                    0.0
                }
                val positionBonus = (1.0 - abs(expectedRatio - candidateRatio)) * 0.25

                var contextBonus = 0.0
                if (normalizedPrev.isNotEmpty() && pos > 0) {
                    val prevCand = normalizedCandidates[eligibleIndices[pos - 1]].orEmpty()
                    contextBonus += textSimilarity(normalizedPrev, prevCand) * 0.20
                }
                if (normalizedNext.isNotEmpty() && pos + 1 < eligibleIndices.size) {
                    val nextCand = normalizedCandidates[eligibleIndices[pos + 1]].orEmpty()
                    contextBonus += textSimilarity(normalizedNext, nextCand) * 0.20
                }

                val totalScore = baseSim + positionBonus + contextBonus
                if (totalScore > bestScore) {
                    bestScore = totalScore
                    bestIndex = targetIdx
                }
            }

            if (bestIndex in targetLines.indices) {
                return bestIndex
            }
        }

        // Proportional fallback when no text match meets the threshold
        val fallbackIndex = (expectedRatio * (targetLines.size - 1)).roundToInt()
            .coerceIn(0, targetLines.lastIndex)
        return fallbackIndex
    }

    /**
     * Computes the character offset of the start of [lineIndex] inside a `\n`-delimited text.
     */
    fun lineStartCharOffset(text: String, lineIndex: Int): Int {
        if (lineIndex <= 0 || text.isEmpty()) return 0
        var currentLine = 0
        var idx = 0
        while (idx < text.length && currentLine < lineIndex) {
            if (text[idx] == '\n') {
                currentLine++
            }
            idx++
        }
        return idx.coerceIn(0, text.length)
    }

    internal fun normalizeForMatch(raw: String): String {
        val withoutInlineChords = INLINE_CHORD_REGEX.replace(raw, " ")
        return withoutInlineChords
            .lowercase()
            .replace('ё', 'е')
            .let { NON_WORD_REGEX.replace(it, " ") }
            .let { WHITESPACE_REGEX.replace(it, " ") }
            .trim()
    }

    internal fun textSimilarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0

        val minLen = min(a.length, b.length)
        val maxLen = max(a.length, b.length)
        if (minLen >= 4 && (a.contains(b) || b.contains(a))) {
            return 0.85 * (minLen.toDouble() / maxLen.toDouble())
        }

        val tokensA = a.split(' ').filter { it.isNotEmpty() }
        val tokensB = b.split(' ').filter { it.isNotEmpty() }
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0

        val freqB = HashMap<String, Int>(tokensB.size)
        for (token in tokensB) {
            freqB[token] = (freqB[token] ?: 0) + 1
        }
        var overlap = 0
        for (token in tokensA) {
            val count = freqB[token] ?: 0
            if (count > 0) {
                overlap++
                freqB[token] = count - 1
            }
        }
        return (2.0 * overlap) / (tokensA.size + tokensB.size).toDouble()
    }
}
