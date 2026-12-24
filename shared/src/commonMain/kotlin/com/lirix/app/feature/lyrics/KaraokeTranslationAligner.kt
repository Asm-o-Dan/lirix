package com.lirix.app.feature.lyrics

import com.lirix.app.translations.SongTranslation
import com.lirix.app.translations.TranslationBlock

/**
 * Pairs karaoke lines with the lines of a saved translation by their original text. Timestamps are
 * never invented: a karaoke line without a confident match simply has no translation.
 */
object KaraokeTranslationAligner {
    /** How far ahead of the last match a line is looked for (skipped intros, extra ad-libs). */
    private const val LOOK_AHEAD = 12
    private const val MIN_SIMILARITY = 0.6

    /** One entry per element of [lines]; null where nothing matches or the source is not line-aligned. */
    fun align(lines: List<String>, translation: SongTranslation?): List<String?> {
        if (translation == null || !translation.aligned) return List(lines.size) { null }
        val pairs = flatten(translation.blocks)
        if (pairs.isEmpty()) return List(lines.size) { null }
        // A chorus the source prints once is still found for its later repeats.
        val byText = HashMap<String, String>(pairs.size)
        pairs.forEach { (original, translated) -> if (original !in byText) byText[original] = translated }
        var next = 0
        return lines.map { line ->
            val query = KaraokeLineAnchorResolver.normalizeForMatch(line)
            if (query.isEmpty()) return@map null
            var best = -1
            var bestScore = MIN_SIMILARITY
            for (index in next until minOf(next + LOOK_AHEAD, pairs.size)) {
                val score = KaraokeLineAnchorResolver.textSimilarity(query, pairs[index].first)
                if (score > bestScore) { best = index; bestScore = score }
                if (score == 1.0) break
            }
            val translated = if (best >= 0) { next = best + 1; pairs[best].second } else byText[query]
            translated?.takeIf { KaraokeLineAnchorResolver.normalizeForMatch(it) != query }
        }
    }

    /** Normalised original to its translation, line by line; a stanza whose line counts differ is skipped. */
    private fun flatten(blocks: List<TranslationBlock>): List<Pair<String, String>> = blocks.flatMap { block ->
        val original = block.original.lines().map(String::trim).filter(String::isNotEmpty)
        val translated = block.translated.lines().map(String::trim).filter(String::isNotEmpty)
        if (block.section || original.size != translated.size) emptyList()
        else original.zip(translated).mapNotNull { (source, target) ->
            KaraokeLineAnchorResolver.normalizeForMatch(source).takeIf(String::isNotEmpty)?.let { it to target }
        }
    }
}
