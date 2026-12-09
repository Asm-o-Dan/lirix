package com.lirix.app.feature.lyrics

import com.lirix.app.rules.RuleBundleJson
import com.lirix.app.rules.RuleValidator
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Shared JVM unit tests for [SiteRuleEngine], [RuleUrlPolicy], and [RuleCandidateRanker]
 * (LRX-05 Part 2 / HUB-DESKTOP Slice 1). Runs without Android runtime or org.json.
 */
class SiteRuleEngineTest {

    @BeforeTest
    fun setUp() {
        RuleRendererRegistry.factory = null
        RuleRenderBudget.reset()
    }

    @AfterTest
    fun tearDown() {
        RuleRendererRegistry.factory = null
        RuleRenderBudget.reset()
    }

    private fun track(title: String = "Rain", artist: String = "Echo Lane") =
        TrackEntity(trackKey = "k_${artist}_$title", title = title, artist = artist, sourcePackage = "desktop")

    private fun resource(path: String): String =
        javaClass.classLoader.getResourceAsStream(path)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: error("missing fixture $path")

    @Test
    fun lyrics_rule_searches_ranks_and_extracts_clean_text_on_jvm() = runBlocking {
        val rule = CustomLyricsRuleEntity(
            id = "rule_lyrics_shared",
            domain = "songs.example.org",
            name = "Example Lyrics",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "ACTIVE",
                  "site": { "domain": "songs.example.org", "name": "Example Lyrics" },
                  "search": {
                    "urlTemplate": "https://songs.example.org/search?q={query}",
                    "resultListSelector": ".results a.song"
                  },
                  "content": {
                    "mode": "LYRICS",
                    "contentSelector": "div.lyrics-body",
                    "stripSelectors": [".promo-banner", "span.note"]
                  }
                }
            """.trimIndent()
        )
        val searchHtml = """
            <html><body>
              <div class="results">
                <a class="song" href="https://evil.example.net/echo-lane/rain">Echo Lane - Rain</a>
                <a class="song" href="/songs/echo-lane/rain-remix">Echo Lane - Rain (Remix)</a>
                <a class="song" href="/songs/echo-lane/rain">Echo Lane - Rain</a>
              </div>
            </body></html>
        """.trimIndent()
        val songHtml = """
            <html><body>
              <div class="lyrics-body">
                <script>trackView();</script>
                <div class="promo-banner">Buy tickets now!</div>
                <p>Grey water folding under paper skies<br/>A lantern flickers where the river bends</p>
                <p><span class="note">[Chorus]</span>We keep the melody &amp; wait for dawn<br>No shadow lingers when the rain is gone</p>
              </div>
            </body></html>
        """.trimIndent()

        val requestedUrls = mutableListOf<String>()
        val fetcher = RuleFetcher { url, domain ->
            requestedUrls += url
            assertEquals("songs.example.org", domain)
            when (url) {
                "https://songs.example.org/search?q=Echo+Lane+Rain" -> RuleFetchResult.Body(searchHtml, url)
                "https://songs.example.org/songs/echo-lane/rain" -> RuleFetchResult.Body(songHtml, url)
                else -> RuleFetchResult.HttpError(url, 404)
            }
        }

        val outcome = SiteRuleEngine(rule, fetcher).resolve(track())
        val success = assertIs<RuleOutcome.Success>(outcome)
        assertEquals("LYRICS", success.mode)
        assertEquals("https://songs.example.org/songs/echo-lane/rain", success.songUrl)
        assertFalse(success.usedWebView)
        assertEquals(
            "Grey water folding under paper skies\nA lantern flickers where the river bends\n\nWe keep the melody & wait for dawn\nNo shadow lingers when the rain is gone",
            success.text
        )
        assertEquals(2, requestedUrls.size)
    }

    @Test
    fun synced_rule_normalizes_lrc_and_rejects_plain_or_backwards_times() = runBlocking {
        val rule = CustomLyricsRuleEntity(
            id = "rule_synced_shared",
            domain = "lrc.example.org",
            name = "Synced Example",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "ACTIVE",
                  "site": { "domain": "lrc.example.org", "name": "Synced Example" },
                  "search": { "urlTemplate": "https://lrc.example.org/search?q={query}" },
                  "content": { "mode": "SYNCED", "contentSelector": "pre.lrc", "stripSelectors": [".ad"] }
                }
            """.trimIndent()
        )
        val searchHtml = """<html><body><a href="https://lrc.example.org/lrc/echo-lane/rain">Echo Lane - Rain</a></body></html>"""
        val validLrcPage = """
            <html><body><pre class="lrc">
            [ar:Echo Lane]
            [ti:Rain]
            [00:05.00]First verse line
            [00:10.00][00:30.00]Chorus comes around
            [00:15.00]Second verse line
            [00:20.00]Third verse line
            [00:25.00]Bridge before the end
            <span class="ad">[00:99.00]Ad line</span>
            </pre></body></html>
        """.trimIndent()
        val plainOnlyPage = """<html><body><pre class="lrc">Plain lyrics line one\nPlain lyrics line two\nPlain lyrics line three</pre></body></html>"""
        val backwardsPage = """
            <html><body><pre class="lrc">
            [00:20.00]Line one
            [00:10.00]Line two
            [00:25.00]Line three
            [00:30.00]Line four
            [00:35.00]Line five
            </pre></body></html>
        """.trimIndent()

        fun fetcherFor(songPage: String) = RuleFetcher { url, _ ->
            when {
                url.contains("/search?") -> RuleFetchResult.Body(searchHtml, url)
                url.endsWith("/rain") -> RuleFetchResult.Body(songPage, url)
                else -> RuleFetchResult.HttpError(url, 404)
            }
        }

        val ok = assertIs<RuleOutcome.Success>(SiteRuleEngine(rule, fetcherFor(validLrcPage)).resolve(track()))
        assertEquals("SYNCED", ok.mode)
        assertEquals(
            listOf(
                "[00:05.00]First verse line",
                "[00:10.00]Chorus comes around",
                "[00:15.00]Second verse line",
                "[00:20.00]Third verse line",
                "[00:25.00]Bridge before the end",
                "[00:30.00]Chorus comes around"
            ).joinToString("\n"),
            ok.text
        )
        assertEquals(
            "First verse line\nChorus comes around\nSecond verse line\nThird verse line\nBridge before the end\nChorus comes around",
            SiteRuleEngine.syncedToPlain(ok.text)
        )

        assertIs<RuleOutcome.EmptyContent>(SiteRuleEngine(rule, fetcherFor(plainOnlyPage)).resolve(track()))
        assertIs<RuleOutcome.EmptyContent>(SiteRuleEngine(rule, fetcherFor(backwardsPage)).resolve(track()))
        Unit
    }

    @Test
    fun chords_rule_preserves_alignment_and_uses_chords_selector() = runBlocking {
        val rule = CustomLyricsRuleEntity(
            id = "rule_chords_shared",
            domain = "chords.example.org",
            name = "Chords Example",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "ACTIVE",
                  "search": { "urlTemplate": "https://chords.example.org/search?q={query}" },
                  "content": {
                    "mode": "CHORDS",
                    "contentSelector": "div.plain",
                    "chordsSelector": "pre.chords"
                  }
                }
            """.trimIndent()
        )
        val searchHtml = """<html><body><a href="https://chords.example.org/echo-lane-rain">Echo Lane - Rain Chords</a></body></html>"""
        val songHtml = """<html><body><pre class="chords">Am    F
First line here
C  G
Second line here</pre></body></html>"""

        val fetcher = RuleFetcher { url, _ ->
            if (url.contains("/search")) RuleFetchResult.Body(searchHtml, url)
            else RuleFetchResult.Body(songHtml, url)
        }

        val ok = assertIs<RuleOutcome.Success>(SiteRuleEngine(rule, fetcher).resolve(track()))
        assertEquals("CHORDS", ok.mode)
        assertEquals("Am    F\nFirst line here\nC  G\nSecond line here", ok.text)
    }

    @Test
    fun draft_rule_never_performs_network_requests_unless_allowDraft_is_true() = runBlocking {
        val draftRule = CustomLyricsRuleEntity(
            id = "rule_draft_shared",
            domain = "songs.example.org",
            name = "Draft Source",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "DRAFT",
                  "search": { "urlTemplate": "https://songs.example.org/search?q={query}" },
                  "content": { "mode": "LYRICS", "contentSelector": "div.lyrics" }
                }
            """.trimIndent(),
            isEnabled = false
        )
        var fetchCount = 0
        val fetcher = RuleFetcher { url, _ ->
            fetchCount++
            if (url.contains("/search")) {
                RuleFetchResult.Body("""<html><body><a href="https://songs.example.org/rain">Echo Lane - Rain</a></body></html>""", url)
            } else {
                RuleFetchResult.Body("""<html><body><div class="lyrics">Line one here<br>Line two here</div></body></html>""", url)
            }
        }

        assertEquals(RuleOutcome.Draft, SiteRuleEngine(draftRule, fetcher).resolve(track(), allowDraft = false))
        assertEquals(0, fetchCount, "DRAFT rule must never touch the network in automatic execution")

        val preview = assertIs<RuleOutcome.Success>(SiteRuleEngine(draftRule, fetcher).resolve(track(), allowDraft = true))
        assertEquals("Line one here\nLine two here", preview.text)
        assertEquals(2, fetchCount)
    }

    @Test
    fun script_rendered_page_without_renderer_reports_unsupported_dynamic_content() = runBlocking {
        val rule = CustomLyricsRuleEntity(
            id = "rule_spa_shared",
            domain = "spa.example.org",
            name = "SPA Site",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "ACTIVE",
                  "render": { "engine": "WEBVIEW", "timeoutMs": 6000 },
                  "search": { "urlTemplate": "https://spa.example.org/search?q={query}" },
                  "content": { "mode": "LYRICS", "contentSelector": "#lyrics-root" }
                }
            """.trimIndent()
        )
        val fetcher = RuleFetcher { url, _ ->
            if (url.contains("/search")) {
                RuleFetchResult.Body("""<html><body><a href="https://spa.example.org/rain">Echo Lane - Rain</a></body></html>""", url)
            } else {
                RuleFetchResult.Body("""<html><body><div id="app"></div><script src="/bundle.js"></script></body></html>""", url)
            }
        }

        // Desktop / headless JVM has no WebView renderer installed: must cleanly report UnsupportedDynamicContent.
        assertIs<RuleOutcome.UnsupportedDynamicContent>(SiteRuleEngine(rule, fetcher).resolve(track()))
        Unit
    }

    @Test
    fun malicious_hub_bundles_are_rejected_without_network_requests() = runBlocking {
        // All 25 malicious fixtures must fail RuleValidator(forHub = true)
        val expectedCases = resource("hub/malicious/expected.txt")
            .lines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(25, expectedCases.size)

        val urlAndModeFixtures = listOf(
            "credentials_trick",
            "custom_port",
            "foreign_template",
            "http_template",
            "ip_domain",
            "ip_template",
            "ipv6_template",
            "javascript_template",
            "local_suffix_domain",
            "localhost_domain",
            "lookalike_suffix",
            "no_placeholder",
            "unknown_mode",
            "unknown_placeholder"
        )

        var fetchCount = 0
        val forbiddenFetcher = RuleFetcher { url, _ ->
            fetchCount++
            RuleFetchResult.Failure(url)
        }

        for (name in urlAndModeFixtures) {
            val raw = resource("hub/malicious/$name.json")
            val parsed = assertIs<RuleBundleJson.Parsed.Ok>(RuleBundleJson.parse(raw), name)
            assertTrue(RuleValidator.validate(parsed.rule, forHub = true).isNotEmpty(), "$name must fail RuleValidator")

            // Defense in depth: even if a malicious rule JSON reached SiteRuleEngine directly, it must fail before any fetch.
            val entity = CustomLyricsRuleEntity(
                id = "mal_$name",
                domain = parsed.rule.domain,
                name = parsed.rule.name,
                ruleJson = raw,
                isEnabled = true
            )
            val outcome = SiteRuleEngine(entity, forbiddenFetcher).resolve(track())
            assertIs<RuleOutcome.InvalidRule>(outcome, "$name must be rejected as InvalidRule, got $outcome")
        }
        assertEquals(0, fetchCount, "Malicious rules must never trigger any network call")

        // Verify RuleUrlPolicy private IP / SSRF checks on JVM
        listOf("127.0.0.1", "10.0.0.1", "172.16.0.1", "192.168.1.1", "169.254.169.254", "100.64.0.1", "::1", "fc00::1", "fe80::1")
            .forEach { ip -> assertTrue(RuleUrlPolicy.isPrivateAddress(InetAddress.getByName(ip)), ip) }
        listOf("93.184.216.34", "1.1.1.1", "2606:4700::1111")
            .forEach { ip -> assertFalse(RuleUrlPolicy.isPrivateAddress(InetAddress.getByName(ip)), ip) }
    }

    @Test
    fun parse_config_supports_nested_v2_flat_hub_and_handles_malformed_json() {
        val flat = """
            {
              "schemaVersion": 2,
              "mode": "SYNCED",
              "name": "Flat Hub Rule",
              "domain": "lrc.example.com",
              "contentSelector": "pre.lrc",
              "stripSelectors": [".ad", "span.note"],
              "searchUrlTemplate": "https://lrc.example.com/?q={query}",
              "searchResultSelector": "a.res"
            }
        """.trimIndent()
        val parsed = SiteRuleEngine.parseConfig(flat, "fallback.org", "Fallback")
        assertEquals(2, parsed.schemaVersion)
        assertEquals("SYNCED", parsed.mode)
        assertEquals("lrc.example.com", parsed.domain)
        assertEquals("Flat Hub Rule", parsed.name)
        assertEquals("pre.lrc", parsed.contentSelector)
        assertEquals(listOf(".ad", "span.note"), parsed.stripSelectors)
        assertEquals("https://lrc.example.com/?q={query}", parsed.searchUrlTemplate)
        assertEquals("a.res", parsed.searchResultSelector)

        val broken = SiteRuleEngine.parseConfig("not-json", "fallback.org", "Fallback")
        assertEquals("fallback.org", broken.domain)
        assertEquals("Fallback", broken.name)
        assertEquals("", broken.contentSelector)
        assertNull(broken.searchUrlTemplate)
    }
}
