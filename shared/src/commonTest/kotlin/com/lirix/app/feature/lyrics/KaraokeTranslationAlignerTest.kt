package com.lirix.app.feature.lyrics

import com.lirix.app.translations.SongTranslation
import com.lirix.app.translations.TranslationBlock
import kotlin.test.Test
import kotlin.test.assertEquals

class KaraokeTranslationAlignerTest {
    private fun document(vararg blocks: TranslationBlock, aligned: Boolean = true) =
        SongTranslation("https://example.org", "Song", "Artist", "", "", blocks.toList(), aligned = aligned)

    @Test fun linesArePairedByTextDespiteCaseAndPunctuation() {
        val result = KaraokeTranslationAligner.align(
            listOf("The city fires buckshot of lights,", "Yet night is stronger", ""),
            document(
                TranslationBlock("The city fires buckshot of lights", "Город стреляет дробью огней"),
                TranslationBlock("Yet night is stronger!", "Но ночь сильней")
            )
        )
        assertEquals(listOf("Город стреляет дробью огней", "Но ночь сильней", null), result)
    }

    @Test fun stanzasAreSplitIntoLinesAndMismatchedOnesAreSkipped() {
        val result = KaraokeTranslationAligner.align(
            listOf("First line", "Second line", "Third line"),
            document(
                TranslationBlock("First line\nSecond line", "Первая строка\nВторая строка"),
                TranslationBlock("Third line", "Третья\nстрока")
            )
        )
        assertEquals(listOf("Первая строка", "Вторая строка", null), result)
    }

    @Test fun repeatedChorusReusesTheOnlyPrintedTranslation() {
        val verse = TranslationBlock("Walking down the road", "Иду по дороге")
        val chorus = TranslationBlock("Your eyes they turn me", "Твои глаза меня манят")
        val result = KaraokeTranslationAligner.align(
            listOf(chorus.original, verse.original, chorus.original), document(chorus, verse)
        )
        assertEquals(listOf(chorus.translated, verse.translated, chorus.translated), result)
    }

    @Test fun nothingIsShownWithoutAConfidentMatchOrAlignedSource() {
        val block = TranslationBlock("Completely different words", "Совсем другие слова")
        assertEquals(listOf(null), KaraokeTranslationAligner.align(listOf("Pink moon is on its way"), document(block)))
        assertEquals(listOf(null), KaraokeTranslationAligner.align(listOf(block.original), document(block, aligned = false)))
        assertEquals(listOf(null), KaraokeTranslationAligner.align(listOf(block.original), null))
    }

    @Test fun anUntranslatedLineIsNotRepeatedUnderItself() {
        val result = KaraokeTranslationAligner.align(listOf("La la la"), document(TranslationBlock("La la la", "La-la-la!")))
        assertEquals(listOf(null), result)
    }
}
