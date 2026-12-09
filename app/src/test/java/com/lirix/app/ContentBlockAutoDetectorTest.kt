package com.lirix.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lirix.app.feature.lyrics.AutoDetectRejection
import com.lirix.app.feature.lyrics.ContentBlockAutoDetector
import com.lirix.app.feature.lyrics.ContentBlockDetection
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleFetchResult
import com.lirix.app.feature.lyrics.RuleFetcher
import com.lirix.app.rules.RuleDraft
import com.lirix.app.rules.RuleValidator
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.AutoRuleFailure
import com.lirix.app.ui.AutoRuleRequest
import com.lirix.app.ui.AutoRuleResult
import com.lirix.app.ui.RuleProbe
import com.lirix.app.ui.TargetContentType
import com.lirix.app.ui.TeachAutoRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ROADMAP Н2 (Slice 1) / SPEC-TEACH-H2-01: pure Jsoup content block auto-detector.
 *
 * Uses the independent golden fixtures in `fixtures/rules/` (with manually authored expected.txt)
 * plus unseen layouts and adversarial "bad" pages (song lists, comment-dominated pages, ambiguous
 * two-column bilingual pages, dynamic shells, title mismatches, wrong content types).
 */
@RunWith(AndroidJUnit4::class)
class ContentBlockAutoDetectorTest {

    private fun fixture(path: String): String =
        javaClass.classLoader?.getResourceAsStream("fixtures/rules/$path")?.bufferedReader()?.use { it.readText() }
            ?: error("Fixture not found: $path")

    private fun expectedText(site: String): String =
        fixture("$site/expected.txt").replace("\r\n", "\n").trimEnd('\n')

    private fun assertValidStableSelector(selector: String, stripSelectors: List<String>, mode: String) {
        assertFalse("Selector must not rely on positional :nth-child: $selector", selector.contains(":nth-child", ignoreCase = true))
        assertFalse("Selector must not rely on positional :nth-of-type: $selector", selector.contains(":nth-of-type", ignoreCase = true))
        val violations = RuleValidator.validate(
            RuleDraft(
                domain = "example.org",
                name = "example.org",
                mode = mode,
                contentSelector = selector,
                stripSelectors = stripSelectors,
                searchUrlTemplate = "https://example.org/search?q={query}"
            )
        )
        assertTrue("Expected valid rule draft for $selector, got $violations", violations.isEmpty())
    }

    @Test
    fun amdmChordsFixtureDetectsPreBlockStripsTipAndMatchesGoldenText() {
        val detection = ContentBlockAutoDetector.detect(
            html = fixture("amdm/song.html"),
            mode = "CHORDS",
            trackTitle = "Огни над рекой",
            trackArtist = "Тихий Причал"
        )
        if (detection !is ContentBlockDetection.Detected) fail("Expected Detected, got $detection") else {
            assertEquals("pre.b-podbor__text", detection.contentSelector)
            assertTrue("Should strip inline chord tip", ".podbor-tip" in detection.stripSelectors)
            assertEquals(expectedText("amdm"), detection.extractedText)
            assertTrue("Chord line ratio should be substantial", detection.chordLineRatio >= 0.25f)
            assertValidStableSelector(detection.contentSelector, detection.stripSelectors, "CHORDS")
        }
    }

    @Test
    fun modernLyricsFixtureDetectsSemanticDataAttributeStripsSidebarAdAndMatchesGoldenText() {
        val detection = ContentBlockAutoDetector.detect(
            html = fixture("modern/song.html"),
            mode = "LYRICS",
            trackTitle = "Rain",
            trackArtist = "Echo Lane"
        )
        if (detection !is ContentBlockDetection.Detected) fail("Expected Detected, got $detection") else {
            assertEquals("""div[data-lyrics-container="true"]""", detection.contentSelector)
            assertFalse("Must ignore CSS-in-JS hashes", detection.contentSelector.contains("kUgSbL"))
            assertTrue("Should strip inline SidebarAd", ".SidebarAd" in detection.stripSelectors)
            assertEquals(expectedText("modern"), detection.extractedText)
            assertValidStableSelector(detection.contentSelector, detection.stripSelectors, "LYRICS")
        }
    }

    @Test
    fun internationalLyricsFixtureSynthesizesUnclassedChildSelectorWithoutNthChild() {
        val detection = ContentBlockAutoDetector.detect(
            html = fixture("international/song.html"),
            mode = "LYRICS",
            trackTitle = "Canción del Faro",
            trackArtist = "Mira Sol"
        )
        if (detection !is ContentBlockDetection.Detected) fail("Expected Detected, got $detection") else {
            assertTrue("Should anchor unclassed div to parent", detection.contentSelector.contains(":not([class])"))
            assertEquals(expectedText("international"), detection.extractedText)
            assertValidStableSelector(detection.contentSelector, detection.stripSelectors, "LYRICS")
        }
    }

    @Test
    fun amalgamaBilingualFixtureDetectsTranslationColumnAndRefusesPlainLyricsMode() {
        val html = fixture("amalgama/song.html")

        val trans = ContentBlockAutoDetector.detect(
            html = html,
            mode = "TRANSLATION",
            trackTitle = "Paper Boats",
            trackArtist = "Harbor Lights"
        )
        if (trans !is ContentBlockDetection.Detected) fail("Expected Detected in TRANSLATION mode, got $trans") else {
            assertEquals("#click_area", trans.contentSelector)
            assertTrue("Original column must be stripped", ".original" in trans.stripSelectors)
            assertEquals(expectedText("amalgama"), trans.extractedText)
            assertValidStableSelector(trans.contentSelector, trans.stripSelectors, "TRANSLATION")
        }

        // Plain LYRICS mode must refuse a two-column original+translation page rather than mashing columns.
        val plain = ContentBlockAutoDetector.detect(
            html = html,
            mode = "LYRICS",
            trackTitle = "Paper Boats",
            trackArtist = "Harbor Lights"
        )
        assertEquals(ContentBlockDetection.Rejected(AutoDetectRejection.BILINGUAL_AMBIGUOUS), plain)
    }

    @Test
    fun lrcSiteFixtureDetectsSyncedBlockAndRefusesPlainAndShuffledPages() {
        val ok = ContentBlockAutoDetector.detect(
            html = fixture("lrcsite/song.html"),
            mode = "SYNCED",
            trackTitle = "Rain",
            trackArtist = "Echo Lane"
        )
        if (ok !is ContentBlockDetection.Detected) fail("Expected Detected SYNCED, got $ok") else {
            assertEquals("pre.lrc", ok.contentSelector)
            assertEquals(fixture("lrcsite/expected.lrc").replace("\r\n", "\n").trim(), ok.extractedText)
            assertValidStableSelector(ok.contentSelector, ok.stripSelectors, "SYNCED")
        }

        val plainReject = ContentBlockAutoDetector.detect(fixture("lrcsite/song_plain.html"), mode = "SYNCED")
        assertTrue(plainReject is ContentBlockDetection.Rejected)
        assertEquals(AutoDetectRejection.NO_SYNCED_LRC_FOUND, (plainReject as ContentBlockDetection.Rejected).reason)

        val shuffledReject = ContentBlockAutoDetector.detect(fixture("lrcsite/song_shuffled.html"), mode = "SYNCED")
        assertTrue(shuffledReject is ContentBlockDetection.Rejected)
        assertEquals(AutoDetectRejection.NO_SYNCED_LRC_FOUND, (shuffledReject as ContentBlockDetection.Rejected).reason)
    }

    @Test
    fun rejectsSongListCatalogPageInsteadOfCreatingGarbageRule() {
        val songListHtml = """
            <!doctype html><html><head><title>Echo Lane — All Songs</title></head><body>
            <main class="catalog">
              <h1>Echo Lane — Rain and other songs</h1>
              <div class="song-list">
                <a href="/song/1">Echo Lane - Rain</a><br>
                <a href="/song/2">Echo Lane - Harbor Lights</a><br>
                <a href="/song/3">Echo Lane - Station Stair</a><br>
                <a href="/song/4">Echo Lane - Paper Skies</a><br>
                <a href="/song/5">Echo Lane - Morning Lies</a><br>
                <a href="/song/6">Echo Lane - Lanterns</a><br>
                <a href="/song/7">Echo Lane - Quiet Promise</a><br>
                <a href="/song/8">Echo Lane - Road Below</a><br>
              </div>
            </main>
            </body></html>
        """.trimIndent()

        val result = ContentBlockAutoDetector.detect(songListHtml, mode = "LYRICS", trackTitle = "Rain", trackArtist = "Echo Lane")
        assertTrue("Expected Rejected, got $result", result is ContentBlockDetection.Rejected)
        assertEquals(AutoDetectRejection.SONG_LIST_PAGE, (result as ContentBlockDetection.Rejected).reason)
    }

    @Test
    fun rejectsCommentsDominatedPageWithoutSongLyrics() {
        val commentsHtml = """
            <!doctype html><html><head><title>Echo Lane - Rain | Discussion</title></head><body>
            <main>
              <h1>Echo Lane - Rain</h1>
              <div class="song-stub"><p>Текст песни пока не добавлен.</p></div>
              <section class="comments">
                <div class="comment-item">
                  Очень красивая песня, слушаю каждое утро.<br>
                  Особенно нравится гитарное вступление.<br>
                  Надеюсь скоро добавят полный текст.<br>
                  Кто знает, в какой тональности играют?<br>
                  Похоже на ля минор с каподастром.<br>
                  Спасибо автору за атмосферу!<br>
                  Слушал на концерте прошлой осенью.<br>
                  До сих пор мурашки от припева.<br>
                </div>
              </section>
            </main>
            </body></html>
        """.trimIndent()

        val result = ContentBlockAutoDetector.detect(commentsHtml, mode = "LYRICS", trackTitle = "Rain", trackArtist = "Echo Lane")
        assertTrue("Expected Rejected, got $result", result is ContentBlockDetection.Rejected)
        assertEquals(AutoDetectRejection.COMMENTS_DOMINANT, (result as ContentBlockDetection.Rejected).reason)
    }

    @Test
    fun rejectsUnlabelledTwoColumnOriginalAndTranslationPage() {
        val twoColHtml = """
            <!doctype html><html><head><title>Echo Lane - Rain (Original + Russian)</title></head><body>
            <main>
              <h1>Echo Lane - Rain</h1>
              <table class="parallel-text">
                <tbody>
                  <tr><td>Grey water folding under paper skies</td><td>Серая вода под бумажным небом</td></tr>
                  <tr><td>I count the windows where the morning lies</td><td>Считаю окна, где лежит рассвет</td></tr>
                  <tr><td>Rain, rain, carry me home tonight</td><td>Дождь, дождь, отнеси меня домой</td></tr>
                  <tr><td>Down every street that we have known</td><td>По каждой улице, что мы знали</td></tr>
                  <tr><td>Lanterns flicker on the harbor wall</td><td>Фонари мерцают на стене причала</td></tr>
                </tbody>
              </table>
            </main>
            </body></html>
        """.trimIndent()

        val lyricsRes = ContentBlockAutoDetector.detect(twoColHtml, mode = "LYRICS", trackTitle = "Rain", trackArtist = "Echo Lane")
        assertEquals(ContentBlockDetection.Rejected(AutoDetectRejection.BILINGUAL_AMBIGUOUS), lyricsRes)

        val transRes = ContentBlockAutoDetector.detect(twoColHtml, mode = "TRANSLATION", trackTitle = "Rain", trackArtist = "Echo Lane")
        assertEquals(ContentBlockDetection.Rejected(AutoDetectRejection.BILINGUAL_AMBIGUOUS), transRes)
    }

    @Test
    fun rejectsEmptyDynamicShellWrongTitleAndPlainLyricsInChordsMode() {
        // Dynamic SPA shell before JS execution
        val dynamicRes = ContentBlockAutoDetector.detect(fixture("modern/song_dynamic.html"), mode = "LYRICS", trackTitle = "Rain")
        assertTrue(dynamicRes is ContentBlockDetection.Rejected)

        // Wrong track title on page
        val mismatch = ContentBlockAutoDetector.detect(
            html = fixture("modern/song.html"),
            mode = "LYRICS",
            trackTitle = "Completely Unrelated Song",
            trackArtist = "Different Band"
        )
        assertTrue(mismatch is ContentBlockDetection.Rejected)
        assertEquals(AutoDetectRejection.TITLE_MISMATCH, (mismatch as ContentBlockDetection.Rejected).reason)

        // Plain lyrics page requested in CHORDS mode -> NO_CHORDS_FOUND
        val noChords = ContentBlockAutoDetector.detect(
            html = fixture("modern/song.html"),
            mode = "CHORDS",
            trackTitle = "Rain",
            trackArtist = "Echo Lane"
        )
        assertTrue(noChords is ContentBlockDetection.Rejected)
        assertEquals(AutoDetectRejection.NO_CHORDS_FOUND, (noChords as ContentBlockDetection.Rejected).reason)
    }

    @Test
    fun unseenLayoutDetectsCleanVerseContainerAndStripsEmbeddedPromo() {
        val unseenHtml = """
            <!doctype html><html><head><title>North Star — Quiet Harbor</title></head><body>
            <header><nav><a href="/">Home</a><a href="/artists">Artists</a></nav></header>
            <main>
              <h1>North Star — Quiet Harbor</h1>
              <article class="verse-sheet">
                Wind across the wooden pier<br>
                Autumn lanterns glowing near<br>
                Every wave repeats your name<br>
                Softly through the silver rain<br>
                <div class="promo-banner">Buy our merch!</div>
                Hold the compass to the east<br>
                Till the winter storms have ceased<br>
                Every harbor keeps a light<br>
                Burning steady through the night<br>
              </article>
            </main>
            </body></html>
        """.trimIndent()

        val detection = ContentBlockAutoDetector.detect(unseenHtml, mode = "LYRICS", trackTitle = "Quiet Harbor", trackArtist = "North Star")
        if (detection !is ContentBlockDetection.Detected) fail("Expected Detected, got $detection") else {
            assertEquals("article.verse-sheet", detection.contentSelector)
            assertTrue(".promo-banner" in detection.stripSelectors)
            assertFalse(detection.extractedText.contains("Buy our merch"))
            assertTrue(detection.extractedText.contains("Wind across the wooden pier"))
            assertTrue(detection.extractedText.contains("Burning steady through the night"))
            assertEquals(8, detection.lineCount)
        }
    }

    @Test
    fun autoDetectedSelectorIntegratesWithTeachAutoRuleTwoSongGeneralization() = runBlocking {
        val amdmSongHtml = fixture("amdm/song.html")
        val amdmSearchHtml = fixture("amdm/search.html")
        val amdmSongUrl = fixture("amdm/expected_url.txt").trim()
        val taughtTrack = TrackEntity("t1", "Огни над рекой", "Тихий Причал", sourcePackage = "test")
        val probeTrack = TrackEntity("t2", "Зимний мост", "Тихий Причал", sourcePackage = "test")

        // Step 1: Detect selector with ZERO manual selection.
        val detected = ContentBlockAutoDetector.detect(amdmSongHtml, mode = "CHORDS", trackTitle = taughtTrack.title, trackArtist = taughtTrack.artist)
            as ContentBlockDetection.Detected

        val probeSearchHtml = """<html><body><table class="artist_list"><tr><td><a class="artist" href="https://amdm.ru/akkordi/tihiy_prichal/999/zimniy_most/">Тихий Причал - Зимний мост</a></td></tr></table></body></html>"""
        val probeSongHtml = """
            <html><body><pre class="b-podbor__text">
            Dm           A7
            Снег ложится на перила,
            Gm           Dm
            Речка тихо замерзает.
            Dm           A7
            Эта ночь нас примирила,
            Gm           Dm
            Фонари в тумане тают.
            </pre></body></html>
        """.trimIndent()

        val fetcher = RuleFetcher { url, _ ->
            when {
                url.contains("zimniy") || url.contains("%D0%97%D0%B8%D0%BC%D0%BD%D0%B8%D0%B9") ->
                    if (url.contains("/search")) RuleFetchResult.Body(probeSearchHtml, url)
                    else RuleFetchResult.Body(probeSongHtml, url)
                url.contains("/search") -> RuleFetchResult.Body(amdmSearchHtml, url)
                url == amdmSongUrl -> RuleFetchResult.Body(amdmSongHtml, url)
                else -> RuleFetchResult.HttpError(url, 404)
            }
        }

        val request = AutoRuleRequest(
            domain = "amdm.ru",
            contentSelector = detected.contentSelector,
            stripSelectors = detected.stripSelectors,
            contentType = TargetContentType.CHORDS,
            track = taughtTrack,
            boundText = detected.extractedText,
            visitedUrls = listOf("https://amdm.ru/search/?q=%D0%9E%D0%B3%D0%BD%D0%B8"),
            linkSelectorByPage = emptyMap(),
            pageHtml = amdmSongHtml,
            pageUrl = amdmSongUrl
        )

        // Passes on both taught song AND second song -> activates rule!
        val ok = TeachAutoRule.synthesize(
            request = request,
            existing = emptyList(),
            probes = listOf(RuleProbe(probeTrack, null)),
            checkProbe = { draft, probe -> CustomRuleLyricsProvider(draft, fetcher).resolve(probe, allowDraft = true) },
            check = { draft -> CustomRuleLyricsProvider(draft, fetcher).resolve(taughtTrack, allowDraft = true) }
        )
        assertTrue("Expected Activated, got $ok", ok is AutoRuleResult.Activated)
        assertTrue((ok as AutoRuleResult.Activated).checkedOnAnotherSong)

        // If second song returns the exact same taught text -> refused as ONLY_THIS_SONG (AGENTS 7.4).
        val stuckFetcher = RuleFetcher { url, _ ->
            when {
                url.contains("/search") && url.contains("%D0%97%D0%B8%D0%BC%D0%BD%D0%B8%D0%B9") -> RuleFetchResult.Body(probeSearchHtml, url)
                url.contains("zimniy_most") -> RuleFetchResult.Body(amdmSongHtml, url)
                url.contains("/search") -> RuleFetchResult.Body(amdmSearchHtml, url)
                url == amdmSongUrl -> RuleFetchResult.Body(amdmSongHtml, url)
                else -> RuleFetchResult.HttpError(url, 404)
            }
        }
        val stuck = TeachAutoRule.synthesize(
            request = request,
            existing = emptyList(),
            probes = listOf(RuleProbe(probeTrack, null)),
            checkProbe = { draft, probe -> CustomRuleLyricsProvider(draft, stuckFetcher).resolve(probe, allowDraft = true) },
            check = { draft -> CustomRuleLyricsProvider(draft, stuckFetcher).resolve(taughtTrack, allowDraft = true) }
        )
        assertTrue("Expected NotActivated(ONLY_THIS_SONG), got $stuck", stuck is AutoRuleResult.NotActivated)
        assertEquals(AutoRuleFailure.ONLY_THIS_SONG, (stuck as AutoRuleResult.NotActivated).reason)
    }
}
