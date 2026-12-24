package com.lirix.app.feature.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KaraokeLineAnchorResolverTest {

    @Test
    fun `matches exact line in plain lyrics with blank stanza lines and headers`() {
        val lrcLines = listOf(
            "Первый куплет строка один",
            "Первый куплет строка два",
            "Припев светится огнём",
            "Второй куплет финал"
        )
        val anchor = KaraokeLineAnchor.fromLines(lrcLines, activeIndex = 2, requestId = 1)!!
        val plainLines = listOf(
            "[Куплет 1]",
            "Первый куплет строка один",
            "Первый куплет строка два",
            "",
            "[Припев]",
            "Припев светится огнем!",
            "",
            "[Куплет 2]",
            "Второй куплет финал"
        )

        val resolved = KaraokeLineAnchorResolver.resolveLineIndex(anchor, plainLines)
        assertEquals(5, resolved)
    }

    @Test
    fun `disambiguates repeated chorus using relative position`() {
        val lrcLines = listOf(
            "Verse one line A",
            "Verse one line B",
            "We are the champions",
            "My friends",
            "Verse two line A",
            "Verse two line B",
            "We are the champions",
            "My friends"
        )
        val plainLines = listOf(
            "Verse one line A",
            "Verse one line B",
            "",
            "We are the champions",
            "My friends",
            "",
            "Verse two line A",
            "Verse two line B",
            "",
            "We are the champions",
            "My friends"
        )

        val firstChorus = KaraokeLineAnchor.fromLines(lrcLines, activeIndex = 2, requestId = 1)!!
        val secondChorus = KaraokeLineAnchor.fromLines(lrcLines, activeIndex = 6, requestId = 2)!!

        assertEquals(3, KaraokeLineAnchorResolver.resolveLineIndex(firstChorus, plainLines))
        assertEquals(9, KaraokeLineAnchorResolver.resolveLineIndex(secondChorus, plainLines))
    }

    @Test
    fun `disambiguates repeated line using surrounding context lines`() {
        val lrcLines = listOf(
            "Intro unique",
            "Hold on tight",
            "Morning light",
            "Bridge unique",
            "Hold on tight",
            "Midnight sky"
        )
        val plainLines = listOf(
            "Intro unique",
            "Hold on tight",
            "Morning light",
            "Bridge unique",
            "Hold on tight",
            "Midnight sky"
        )

        val secondOccurrence = KaraokeLineAnchor.fromLines(lrcLines, activeIndex = 4, requestId = 1)!!
        assertEquals(4, KaraokeLineAnchorResolver.resolveLineIndex(secondOccurrence, plainLines))
    }

    @Test
    fun `matches lines containing inline bracketed chords`() {
        val anchor = KaraokeLineAnchor(
            lineIndex = 1,
            totalLines = 3,
            lineText = "Вчера я видел свет",
            requestId = 1
        )
        val targetLines = listOf(
            "[C]Первая строка",
            "[Am]Вчера я [C]видел [Dm]свет",
            "[G]Последняя строка"
        )

        assertEquals(1, KaraokeLineAnchorResolver.resolveLineIndex(anchor, targetLines))
    }

    @Test
    fun `falls back to proportional position when no text matches`() {
        val anchor = KaraokeLineAnchor(
            lineIndex = 3,
            totalLines = 5, // 75%
            lineText = "Completely unmatched English lyric",
            requestId = 1
        )
        val targetLines = listOf(
            "Строка ноль",
            "Строка один",
            "Строка два",
            "Строка три",
            "Строка четыре"
        )

        // 0.75 * 4 = 3
        assertEquals(3, KaraokeLineAnchorResolver.resolveLineIndex(anchor, targetLines))
    }

    @Test
    fun `handles empty inputs and out-of-bounds active index safely`() {
        assertNull(KaraokeLineAnchor.fromLines(emptyList(), 0, 1))
        assertNull(KaraokeLineAnchor.fromLines(listOf("A"), -1, 1))
        assertNull(KaraokeLineAnchor.fromLines(listOf("A"), 5, 1))

        val anchor = KaraokeLineAnchor(0, 1, "Hello", requestId = 1)
        assertNull(KaraokeLineAnchorResolver.resolveLineIndex(anchor, emptyList()))
    }

    @Test
    fun `computes line start character offsets accurately`() {
        val text = "abc\ndefg\nhi"
        assertEquals(0, KaraokeLineAnchorResolver.lineStartCharOffset(text, 0))
        assertEquals(4, KaraokeLineAnchorResolver.lineStartCharOffset(text, 1))
        assertEquals(9, KaraokeLineAnchorResolver.lineStartCharOffset(text, 2))
    }
}
