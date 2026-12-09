package com.lirix.app.desktop

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.lirix.app.desktop.library.DesktopLibraryRepository
import com.lirix.app.desktop.lyrics.DesktopCustomSources
import com.lirix.app.desktop.lyrics.DesktopLyricsService
import com.lirix.app.desktop.lyrics.DesktopRuleBundles
import com.lirix.app.feature.lyrics.BlockReason
import com.lirix.app.feature.lyrics.RuleFetchResult
import com.lirix.app.feature.lyrics.RuleFetcher
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * LRX-05 Part 2 / HUB-DESKTOP Slice 1:
 * Verifies Desktop site-rule execution runs through the shared SiteRuleEngine + RuleUrlPolicy
 * pipeline for LYRICS, SYNCED, CHORDS, skips DRAFT/TRANSLATION rules, and blocks unsafe URLs.
 */
class DesktopSiteRuleExecutionTest {
    private lateinit var tempDir: File
    private lateinit var db: AppDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var repository: DesktopLibraryRepository

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("lirix-desktop-rules-test").toFile()
        db = Room.databaseBuilder<AppDatabase>(File(tempDir, "lirix.db").absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        repository = DesktopLibraryRepository(db, scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun desktop_lyrics_service_executes_active_synced_rule_via_shared_engine() = runBlocking {
        val syncedRule = CustomLyricsRuleEntity(
            id = "hub_lrc_desktop",
            domain = "lrc.example.org",
            name = "Desktop Synced Site",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "ACTIVE",
                  "site": { "domain": "lrc.example.org", "name": "Desktop Synced Site" },
                  "search": { "urlTemplate": "https://lrc.example.org/search?q={query}", "resultListSelector": "a.hit" },
                  "content": { "mode": "SYNCED", "contentSelector": "pre.lrc", "stripSelectors": [".ad"] }
                }
            """.trimIndent(),
            isEnabled = true,
            priority = 10
        )
        db.lyricsDao().saveRule(syncedRule)

        val searchHtml = """<html><body><a class="hit" href="https://lrc.example.org/song/echo-lane-rain">Echo Lane - Rain</a></body></html>"""
        val songHtml = """
            <html><body><pre class="lrc">
            [00:04.00]First synced line
            [00:08.50]Second synced line
            [00:12.00]Third synced line
            [00:16.25]Fourth synced line
            [00:20.00]Fifth synced line
            <span class="ad">[00:24.00]Promo</span>
            </pre></body></html>
        """.trimIndent()

        var fallbackCalled = false
        val service = DesktopLyricsService(
            scope = scope,
            repository = repository,
            cacheDirectory = File(tempDir, "cache"),
            automaticLookup = { _, _, _, _, _ ->
                fallbackCalled = true
                error("Built-in fallback must not be called when active site rule succeeds")
            },
            ruleFetcher = RuleFetcher { url, _ ->
                when {
                    url.startsWith("https://lrc.example.org/search?q=") -> RuleFetchResult.Body(searchHtml, url)
                    url == "https://lrc.example.org/song/echo-lane-rain" -> RuleFetchResult.Body(songHtml, url)
                    else -> RuleFetchResult.HttpError(url, 404)
                }
            }
        )

        service.onTrackChanged(rawTitle = "Rain", rawArtist = "Echo Lane")
        val state = withTimeout(5_000) { service.lyricsState.first { !it.isLoading && it.hasLyrics } }

        assertFalse(fallbackCalled)
        assertEquals("rule:hub_lrc_desktop", state.source)
        assertEquals(5, state.lrcLines.size)
        assertEquals("First synced line", state.lrcLines.first().text)
        assertNotNull(state.syncedLyricsLrc)
        assertFalse(state.plainLyrics.orEmpty().contains("[00:"))
        assertTrue(state.plainLyrics.orEmpty().contains("Fifth synced line"))
        assertNull(state.chords)
    }

    @Test
    fun desktop_lyrics_service_populates_chords_for_chords_rule_and_skips_draft_and_translation_rules() = runBlocking {
        val draftRule = CustomLyricsRuleEntity(
            id = "draft_rule",
            domain = "draft.example.org",
            name = "Draft Rule",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "DRAFT",
                  "search": { "urlTemplate": "https://draft.example.org/search?q={query}" },
                  "content": { "mode": "LYRICS", "contentSelector": "div.lyrics" }
                }
            """.trimIndent(),
            isEnabled = true, // Even if isEnabled is true, DRAFT must never execute.
            priority = 1
        )
        val translationRule = CustomLyricsRuleEntity(
            id = "translation_rule",
            domain = "trans.example.org",
            name = "Translation Rule",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "ACTIVE",
                  "search": { "urlTemplate": "https://trans.example.org/search?q={query}" },
                  "content": { "mode": "TRANSLATION", "targetLanguage": "ru", "contentSelector": "div.ru" }
                }
            """.trimIndent(),
            isEnabled = true,
            priority = 2
        )
        val chordsRule = CustomLyricsRuleEntity(
            id = "chords_rule",
            domain = "chords.example.org",
            name = "Chords Rule",
            ruleJson = """
                {
                  "schemaVersion": 2,
                  "status": "ACTIVE",
                  "search": { "urlTemplate": "https://chords.example.org/search?q={query}" },
                  "content": { "mode": "CHORDS", "contentSelector": "div.plain", "chordsSelector": "pre.chords" }
                }
            """.trimIndent(),
            isEnabled = true,
            priority = 3
        )
        db.lyricsDao().saveRule(draftRule)
        db.lyricsDao().saveRule(translationRule)
        db.lyricsDao().saveRule(chordsRule)

        val fetchedDomains = mutableListOf<String>()
        val service = DesktopLyricsService(
            scope = scope,
            repository = repository,
            cacheDirectory = File(tempDir, "cache"),
            ruleFetcher = RuleFetcher { url, domain ->
                fetchedDomains += domain
                when {
                    url.startsWith("https://chords.example.org/search") ->
                        RuleFetchResult.Body("""<html><body><a href="https://chords.example.org/rain">Echo Lane - Rain</a></body></html>""", url)
                    url == "https://chords.example.org/rain" ->
                        RuleFetchResult.Body("""<html><body><pre class="chords">Am    F
Rain on the window
C    G
Waiting for morning</pre></body></html>""", url)
                    else -> RuleFetchResult.HttpError(url, 404)
                }
            }
        )

        service.onTrackChanged(rawTitle = "Rain", rawArtist = "Echo Lane")
        val state = withTimeout(5_000) { service.lyricsState.first { !it.isLoading && it.hasLyrics } }

        assertEquals("rule:chords_rule", state.source)
        assertEquals("Am    F\nRain on the window\nC    G\nWaiting for morning", state.chords)
        assertTrue("Only chords.example.org should have been fetched, got $fetchedDomains", fetchedDomains.all { it == "chords.example.org" })
    }

    @Test
    fun desktop_one_song_binding_enforces_url_policy_and_never_reuses_for_other_tracks() = runBlocking {
        val base = DesktopCustomSources.rule("Local Binding", "http://example.org/song", "div.lyrics")
        val json = Json.parseToJsonElement(base.ruleJson).jsonObject
        val boundHttp = base.copy(
            ruleJson = JsonObject(json + mapOf("trackTitle" to JsonPrimitive("Rain"), "trackArtist" to JsonPrimitive("Echo Lane"))).toString(),
            isEnabled = true
        )

        var networkCalls = 0
        val fetcher = RuleFetcher { url, _ ->
            networkCalls++
            RuleFetchResult.Body("""<html><body><div class="lyrics">Line one<br>Line two</div></body></html>""", url)
        }

        // Plain http:// must be blocked by RuleUrlPolicy without touching the network.
        val blocked = DesktopCustomSources.resolveOutcome(boundHttp, "Echo Lane", "Rain", fetcher = fetcher)
        assertTrue("Expected Blocked(UNSAFE_URL), got $blocked", blocked is RuleOutcome.Blocked && blocked.reason == BlockReason.UNSAFE_URL)
        assertEquals(0, networkCalls)

        // Valid https:// one-song binding succeeds ONLY for the bound song.
        val httpsRule = DesktopCustomSources.rule("Valid Binding", "https://example.org/song", "div.lyrics")
        val httpsJson = Json.parseToJsonElement(httpsRule.ruleJson).jsonObject
        val boundHttps = httpsRule.copy(
            ruleJson = JsonObject(httpsJson + mapOf("trackTitle" to JsonPrimitive("Rain"), "trackArtist" to JsonPrimitive("Echo Lane"))).toString(),
            isEnabled = true
        )
        val wrongSong = DesktopCustomSources.resolveOutcome(boundHttps, "Echo Lane", "Other Song", fetcher = fetcher)
        assertTrue("Expected NotFound for unrelated song, got $wrongSong", wrongSong is RuleOutcome.NotFound)
        assertEquals(0, networkCalls)

        val matched = DesktopCustomSources.resolveOutcome(boundHttps, "Echo Lane", "Rain", fetcher = fetcher)
        assertTrue("Expected Success, got $matched", matched is RuleOutcome.Success && matched.text == "Line one\nLine two")
        assertEquals(1, networkCalls)
    }

    @Test
    fun desktop_imported_rule_stays_draft_until_verified_on_a_song() = runBlocking {
        val sourceRule = DesktopCustomSources.rule("Hub Site", "https://songs.example.org/rain", "div.lyrics", "https://songs.example.org/search?q={query}")
        val imported = DesktopRuleBundles.import(DesktopRuleBundles.export(sourceRule))

        assertTrue(DesktopCustomSources.isDraft(imported))
        assertFalse(imported.isEnabled)

        var calls = 0
        val fetcher = RuleFetcher { url, _ ->
            calls++
            if (url.contains("/search")) {
                RuleFetchResult.Body("""<html><body><a href="https://songs.example.org/rain">Echo Lane - Rain</a></body></html>""", url)
            } else {
                RuleFetchResult.Body("""<html><body><div class="lyrics">Verified line one<br>Verified line two</div></body></html>""", url)
            }
        }

        // Automatic resolution skips DRAFT with zero network requests.
        assertNull(DesktopCustomSources.resolve(imported, "Echo Lane", "Rain", allowDraft = false, fetcher = fetcher))
        assertEquals(0, calls)

        // Explicit verification (allowDraft = true) succeeds, allowing activation.
        val verified = DesktopCustomSources.resolve(imported, "Echo Lane", "Rain", allowDraft = true, fetcher = fetcher)
        assertEquals("Verified line one\nVerified line two", verified)
        assertEquals(2, calls)

        val active = DesktopCustomSources.activated(imported)
        assertFalse(DesktopCustomSources.isDraft(active))
        assertTrue(active.isEnabled)
    }
}
