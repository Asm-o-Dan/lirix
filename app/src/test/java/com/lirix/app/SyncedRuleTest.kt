package com.lirix.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleFetchResult
import com.lirix.app.feature.lyrics.RuleFetcher
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC-RULES-HUB-01 §5, acceptance A5: a SYNCED rule returns real LRC as synced lyrics.
 * Synthetic site under fixtures/rules/lrcsite; the expected LRC is written by hand.
 */
@RunWith(AndroidJUnit4::class)
class SyncedRuleTest {
    private fun fixture(name: String) =
        javaClass.classLoader!!.getResourceAsStream("fixtures/rules/lrcsite/$name")!!.bufferedReader().use { it.readText() }

    private val track = TrackEntity(trackKey = "echo_rain", title = "Rain", artist = "Echo Lane", sourcePackage = "p")
    private val songUrl = "https://lrc.example.com/lrc/echo-lane/rain"

    private fun rule(mode: String = "SYNCED") = CustomLyricsRuleEntity(
        id = "rule_lrc", domain = "lrc.example.com", name = "LRC example",
        ruleJson = """{"schemaVersion":2,"status":"ACTIVE","site":{"domain":"lrc.example.com","name":"LRC example"},
            "search":{"urlTemplate":"https://lrc.example.com/search?q={query}"},
            "content":{"mode":"$mode","contentSelector":"pre.lrc","stripSelectors":[".ad"]}}"""
    )

    private fun fetcher(songPage: String) = RuleFetcher { url, _ ->
        when {
            url.startsWith("https://lrc.example.com/search") -> RuleFetchResult.Body(fixture("search.html"), url)
            url == songUrl -> RuleFetchResult.Body(fixture(songPage), url)
            else -> RuleFetchResult.HttpError(url, 404)
        }
    }

    private val expected = fixture("expected.lrc").replace("\r\n", "\n").trimEnd('\n')

    @Test
    fun synced_rule_returns_the_timed_lines_in_page_order() = runBlocking {
        val outcome = CustomRuleLyricsProvider(rule(), fetcher("song.html")).resolve(track)
        if (outcome !is RuleOutcome.Success) throw AssertionError("expected success, got $outcome")
        assertEquals("tags such as [ar:] are not lyric lines", expected, outcome.text)
    }

    @Test
    fun cascade_stores_it_as_synced_lyrics_with_a_plain_copy() = runBlocking {
        val result = CustomRuleLyricsProvider(rule(), fetcher("song.html")).getLyrics(track)
        assertTrue(result.hasLyrics)
        assertEquals(expected, result.syncedLyrics)
        val plain = result.plainLyrics.orEmpty()
        assertTrue(plain.startsWith("Grey water folding under paper skies"))
        assertFalse("no time tags in the plain copy", plain.contains("[00:"))
        assertNull(result.chords)
    }

    @Test
    fun a_page_without_times_is_not_a_synced_text() = runBlocking {
        val outcome = CustomRuleLyricsProvider(rule(), fetcher("song_plain.html")).resolve(track)
        assertTrue("got $outcome", outcome is RuleOutcome.EmptyContent)
        // The same page is a fine plain-lyrics source: only the SYNCED promise is refused.
        assertTrue(CustomRuleLyricsProvider(rule("LYRICS"), fetcher("song_plain.html")).resolve(track) is RuleOutcome.Success)
    }

    @Test
    fun times_that_go_back_are_refused() = runBlocking {
        val outcome = CustomRuleLyricsProvider(rule(), fetcher("song_shuffled.html")).resolve(track)
        assertTrue("got $outcome", outcome is RuleOutcome.EmptyContent)
    }

    @Test
    fun lrc_rules_need_enough_lines_and_real_seconds() {
        val four = (1..4).joinToString("\n") { "[00:0$it.00] line $it" }
        assertNull(CustomRuleLyricsProvider.normalizeSynced(four))
        assertEquals(4 + 1, CustomRuleLyricsProvider.normalizeSynced(four + "\n[00:05.00] line 5")!!.lines().size)
        assertNull("75 seconds is not a time", CustomRuleLyricsProvider.normalizeSynced((1..5).joinToString("\n") { "[00:75.0$it] x" }))
    }

    @Test
    fun plain_copy_drops_every_time_tag_form_the_parser_accepts() {
        // [m:ss], [mm:ss:xx] and a blank instrumental line: all valid LRC, none may leak into the words.
        val lrc = "[ti:Rain]\n[0:05] One\n[00:07:50] Two\n[00:09.123] Three\n[00:11.00]\n[01:02.5] Four"
        assertEquals("One\nTwo\nThree\nFour", CustomRuleLyricsProvider.syncedToPlain(lrc))
    }

    @Test
    fun a_line_with_several_times_is_sung_at_each_of_them() {
        // Review 2026-11-18: compact LRC lists a repeated chorus once with all its times.
        val compact = """
            [00:05.00]First verse line
            [00:10.00][00:30.00]Chorus comes around
            [00:15.00]Second verse line
            [00:20.00]Third verse line
            [00:25.00]Bridge before the end
        """.trimIndent()
        val expectedLrc = """
            [00:05.00]First verse line
            [00:10.00]Chorus comes around
            [00:15.00]Second verse line
            [00:20.00]Third verse line
            [00:25.00]Bridge before the end
            [00:30.00]Chorus comes around
        """.trimIndent()
        assertEquals(expectedLrc, CustomRuleLyricsProvider.normalizeSynced(compact))
        assertEquals(
            "no time tag leaks into the words",
            listOf("First verse line", "Chorus comes around", "Second verse line", "Third verse line", "Bridge before the end").joinToString("\n"),
            CustomRuleLyricsProvider.syncedToPlain(compact)
        )
    }

    @Test
    fun empty_timed_lines_do_not_count_as_song_text() {
        val pauses = ((0..5).map { "[00:0$it.00]" } + listOf("[00:07.00]one", "[00:08.00]two")).joinToString("\n")
        assertNull("eight timed lines but only two with words", CustomRuleLyricsProvider.normalizeSynced(pauses))
        val withPause = listOf("[00:01.00]a", "[00:02.00]", "[00:03.00]b", "[00:04.00]c", "[00:05.00]d", "[00:06.00]e").joinToString("\n")
        assertEquals("a pause is kept in place", withPause, CustomRuleLyricsProvider.normalizeSynced(withPause))
    }
}
