package com.lirix.app.translations

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class BilingualTextTest {
    private fun document(vararg lines: String, language: String = "ru") = SongTranslation(
        "manual:teach:test:$language", "Song", "Artist", "", "", lines.map { TranslationBlock("", it) }, language,
        sourceName = "test", aligned = false
    )

    private fun pairs(document: SongTranslation) = document.blocks.map { it.original to it.translated }

    @Test fun linesThatCarryBothLanguagesAreTakenApart() {
        // Invented lines in the shape a two-column page gives when its rows are copied as text.
        val repaired = BilingualText.repair(document(
            "She keeps a lamp on the highest shelf А она держит лампу на верхней полке.",
            "Oh, and the paint comes off Ох, и краска облезла!",
            "I want to be your left hand man Я хочу быть твоим «запасным вариантом».",
            "Ah-ooh-ooh"
        ))
        assertTrue(repaired.aligned)
        assertEquals(listOf(
            "She keeps a lamp on the highest shelf" to "А она держит лампу на верхней полке.",
            "Oh, and the paint comes off" to "Ох, и краска облезла!",
            "I want to be your left hand man" to "Я хочу быть твоим «запасным вариантом».",
            "Ah-ooh-ooh" to ""
        ), pairs(repaired))
    }

    @Test fun boundaryKeepsQuotesAndDropsSeparators() {
        val repaired = BilingualText.repair(document(
            "Call me later — «Позвони потом», — сказала она", "No spaces here.Тут нет пробела", "Down to New York / Вниз, в New York", "[Chorus]"
        ))
        assertEquals(listOf(
            "Call me later" to "«Позвони потом», — сказала она",
            "No spaces here." to "Тут нет пробела",
            "Down to New York" to "Вниз, в New York",
            "[Chorus]" to "[Chorus]"
        ), pairs(repaired))
        assertTrue(repaired.blocks.last().section)
    }

    @Test fun lineUnderLineAndVerseUnderVerseArePaired() {
        val expected = listOf("Morning is slow" to "Утро неспешно", "Rain on the roof" to "Дождь на крыше")
        assertEquals(expected, pairs(BilingualText.repair(document("Morning is slow", "Утро неспешно", "Rain on the roof", "Дождь на крыше"))))
        assertEquals(expected, pairs(BilingualText.repair(document("Morning is slow", "Rain on the roof", "Утро неспешно", "Дождь на крыше"))))
    }

    @Test fun twoWholeTextsOfDifferentLengthStaySeparateButTheOriginalIsNoLongerShownAsTranslation() {
        val repaired = BilingualText.repair(document("One", "Two", "Three", "Four", "Раз", "Два", "Три", "Четыре", "Пять"))
        assertFalse(repaired.aligned)
        assertEquals("One\nTwo\nThree\nFour", repaired.blocks.first().original)
        assertEquals(listOf("Раз", "Два", "Три", "Четыре", "Пять"), repaired.blocks.map { it.translated }.filter { it.isNotEmpty() })
    }

    @Test fun plainTranslationsAreLeftAlone() {
        listOf(
            document("Утро неспешно", "Дождь на крыше"),
            // A name or an untranslated refrain is not an original line.
            document("Baby, baby", "Я иду домой", "В Нью-Йорке снова дождь", "Shine on", "И я один", "И ты одна", "New York не спит никогда"),
            // One alphabet: which half is which cannot be told.
            document("Good morning Buenos días", "Good night Buenas noches", language = "es")
        ).forEach { assertSame(it, BilingualText.repair(it)) }
        val aligned = document("Hello Привет", "Bye Пока").copy(aligned = true)
        assertSame(aligned, BilingualText.repair(aligned))
    }

    @Test fun otherDirectionAndSavedRowsWork() {
        val saved = Json.encodeToString(document("Белый снег White snow", "Серый лёд Grey ice", language = "en"))
        val decoded = TranslationDocuments.decode(saved)
        assertTrue(decoded.aligned)
        assertEquals(listOf("Белый снег" to "White snow", "Серый лёд" to "Grey ice"), pairs(decoded))
        assertEquals(decoded, TranslationDocuments.decode(TranslationDocuments.encode(decoded)))
    }
}
