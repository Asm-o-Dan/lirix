package com.lirix.app.feature.lyrics

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.lirix.app.rules.HubEntry
import com.lirix.app.rules.HubError
import com.lirix.app.rules.HubResponse
import com.lirix.app.rules.HubResult
import com.lirix.app.rules.HubRule
import com.lirix.app.rules.HubTransport
import com.lirix.app.rules.RuleDraft
import com.lirix.app.rules.RulesHubClient
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.blacklist.BlacklistMatchMode
import com.lirix.app.storage.blacklist.BlacklistRuleEntity
import com.lirix.app.storage.blacklist.BlacklistRuleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Shared JVM tests for [SharedRulesHubInstaller] and [SiteRuleProbes] against a real Room KMP
 * database (LRX-05 / HUB-DESKTOP Slice 2). Exercises draft-first install, 3-song verification,
 * user-edit protection (AGENTS 7.1), version downgrade refusal, and all 25 malicious hub fixtures.
 */
class SharedRulesHubInstallerTest {
    private lateinit var tempDir: File
    private lateinit var db: AppDatabase

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("lirix-shared-hub-installer").toFile()
        db = Room.databaseBuilder<AppDatabase>(File(tempDir, "lirix.db").absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }

    @AfterTest
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
    }

    private fun entry(version: Int = 1, mode: String = "LYRICS", domain: String = "lyrics.example.com") = HubEntry(
        hubId = "$domain/$mode",
        domain = domain,
        mode = mode,
        name = "Lyrics Example",
        version = version,
        minAppVersionCode = 22,
        path = "rules/$domain/$mode.json",
        sha256 = "a".repeat(64)
    )

    private fun hubRule(version: Int = 1, selector: String = "div.song-text", mode: String = "LYRICS") = HubRule(
        entry(version, mode),
        RuleDraft(
            domain = "lyrics.example.com",
            name = "Lyrics Example",
            mode = mode,
            contentSelector = selector,
            stripSelectors = listOf(".ad"),
            searchUrlTemplate = "https://lyrics.example.com/search?q={query}",
            searchResultSelector = "a.result"
        ),
        text = "{}"
    )

    private fun track(title: String, artist: String, lyrics: String? = null) = TrackEntity(
        trackKey = "$artist|$title",
        title = title,
        artist = artist,
        sourcePackage = "desktop",
        plainLyrics = lyrics
    )

    private val songA = (1..10).joinToString("\n") { "Grey water folding line $it under paper skies tonight" }
    private val songB = (1..10).joinToString("\n") { "Lanterns swinging on the harbour wall verse $it" }
    private val songC = (1..10).joinToString("\n") { "Morning trains are running north refrain $it" }
    private val probes = listOf(
        SiteRuleProbe(track("Rain", "Echo Lane", songA), songA),
        SiteRuleProbe(track("Harbour", "Bell", null), null),
        SiteRuleProbe(track("Morning", "Coast", null), null)
    )

    private fun success(text: String, mode: String = "LYRICS") =
        RuleOutcome.Success(text, "https://lyrics.example.com/s", null, null, 1f, mode, usedWebView = false)

    private fun answers(vararg byTitle: Pair<String, RuleOutcome>): suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome {
        val map = byTitle.toMap()
        return { _, t -> map[t.title] ?: RuleOutcome.NotFound("u", t.title) }
    }

    private val allFound = answers("Rain" to success(songA), "Harbour" to success(songB), "Morning" to success(songC))
    private fun loads(rule: HubRule): suspend (HubEntry) -> HubResult<HubRule> = { HubResult.Ok(rule) }
    private fun stored(hubId: String = "lyrics.example.com/LYRICS"): CustomLyricsRuleEntity? =
        runBlocking { db.lyricsDao().getRuleById(SharedRulesHubInstaller.ruleId(hubId)) }

    private fun resource(path: String): String =
        javaClass.classLoader.getResourceAsStream(path)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: error("missing fixture $path")

    @Test
    fun install_verifies_on_probes_and_activates_only_after_passing(): Unit = runBlocking {
        val seenDraftDuringCheck = mutableListOf<Boolean>()
        val result = SharedRulesHubInstaller.install(
            db = db,
            entry = entry(),
            probes = probes,
            load = loads(hubRule()),
            run = { rule, t ->
                // Rule must be persisted as DRAFT while probe verification is in progress.
                seenDraftDuringCheck += (SharedRulesHubInstaller.isDraft(rule) && !rule.isEnabled)
                allFound(rule, t)
            },
            now = 10L
        )
        assertIs<HubRuleInstallResult.Activated>(result)
        assertTrue(seenDraftDuringCheck.isNotEmpty() && seenDraftDuringCheck.all { it })
        val rule = stored()!!
        assertTrue(rule.isEnabled)
        assertFalse(SharedRulesHubInstaller.isDraft(rule))
        assertEquals("hub", rule.author)
        assertEquals(1, SharedRulesHubInstaller.stamp(rule)!!.version)
        assertEquals(HubRuleInstallState.INSTALLED, SharedRulesHubInstaller.state(entry(), rule))
    }

    @Test
    fun failing_or_duplicate_block_rule_stays_draft_and_makes_zero_automatic_requests(): Unit = runBlocking {
        // Mismatched lyrics for known track A
        val wrong = SharedRulesHubInstaller.install(db, entry(), probes, loads(hubRule()), answers("Rain" to success(songB)))
        assertEquals(HubRuleInstallResult.NotActivated(HubRuleCheck.Failed, draftSaved = true), wrong)
        val draft = stored()!!
        assertFalse(draft.isEnabled)
        assertTrue(SharedRulesHubInstaller.isDraft(draft))

        var requests = 0
        val outcome = SiteRuleEngine(draft, RuleFetcher { url, _ -> requests++; RuleFetchResult.HttpError(url, 500) })
            .resolve(track("Any", "One"), allowDraft = false)
        assertEquals(RuleOutcome.Draft, outcome)
        assertEquals(0, requests)

        // Identical page frame for two distinct songs must fail
        val frame = (1..10).joinToString("\n") { "Top 100 charts banner item $it listen online" }
        val dup = SharedRulesHubInstaller.install(
            db, entry(), probes.drop(1), loads(hubRule()),
            answers("Harbour" to success(frame), "Morning" to success(frame))
        )
        assertEquals(HubRuleInstallResult.NotActivated(HubRuleCheck.Failed, draftSaved = true), dup)
        assertFalse(stored()!!.isEnabled)
    }

    @Test
    fun nothing_found_keeps_draft_and_activateDraft_only_activates_hub_rules(): Unit = runBlocking {
        val res = SharedRulesHubInstaller.install(db, entry(), probes, loads(hubRule()), answers())
        assertEquals(HubRuleInstallResult.NotActivated(HubRuleCheck.NothingFound, draftSaved = true), res)
        assertFalse(stored()!!.isEnabled)

        assertTrue(SharedRulesHubInstaller.activateDraft(db, stored()!!.id, now = 20L))
        assertTrue(stored()!!.isEnabled)
        assertFalse(SharedRulesHubInstaller.isDraft(stored()!!))

        // Non-hub draft cannot be activated via activateDraft
        db.lyricsDao().saveRule(
            CustomLyricsRuleEntity(id = "user_local", domain = "x.example.com", name = "Mine", ruleJson = """{"status":"DRAFT"}""", isEnabled = false)
        )
        assertFalse(SharedRulesHubInstaller.activateDraft(db, "user_local"))
    }

    @Test
    fun user_edited_rule_is_never_overwritten_by_hub_updates(): Unit = runBlocking {
        SharedRulesHubInstaller.install(db, entry(1), probes, loads(hubRule(1)), allFound, now = 10L)
        val installed = stored()!!
        val root = Json.parseToJsonElement(installed.ruleJson).jsonObject
        val editedContent = JsonObject(root["content"]!!.jsonObject + ("contentSelector" to JsonPrimitive("div.song-text > p")))
        val edited = installed.copy(ruleJson = JsonObject(root + ("content" to editedContent)).toString())
        db.lyricsDao().saveRule(edited)

        var loadsCalled = 0
        assertEquals(HubRuleInstallState.CHANGED_BY_USER, SharedRulesHubInstaller.state(entry(2), edited))
        val update = SharedRulesHubInstaller.install(db, entry(2), probes, { loadsCalled++; HubResult.Ok(hubRule(2)) }, allFound)
        assertEquals(HubRuleInstallResult.ChangedByUser, update)
        assertEquals(0, loadsCalled)
        assertEquals(edited, stored())
    }

    @Test
    fun update_preserves_working_version_on_failure_and_keeps_switched_off_rule_off(): Unit = runBlocking {
        SharedRulesHubInstaller.install(db, entry(1), probes, loads(hubRule(1)), allFound, now = 10L)
        val v1 = stored()!!

        // Failed check on v2 leaves v1 working
        val unchecked = SharedRulesHubInstaller.install(db, entry(2), probes, loads(hubRule(2, "div.v2")), answers(), now = 20L)
        assertEquals(HubRuleInstallResult.NotActivated(HubRuleCheck.NothingFound, draftSaved = false), unchecked)
        assertEquals(v1, stored())

        // User switches v1 off explicitly -> v2 update succeeds but stays off (AGENTS 7.1)
        db.lyricsDao().setRuleEnabled(v1.id, false)
        val updatedOff = SharedRulesHubInstaller.install(db, entry(2), probes, loads(hubRule(2, "div.v2")), allFound, now = 30L)
        assertIs<HubRuleInstallResult.UpdatedStaysOff>(updatedOff)
        val v2 = stored()!!
        assertFalse(v2.isEnabled)
        assertTrue(SharedRulesHubInstaller.isSwitchedOff(v2))
        assertEquals(2, SharedRulesHubInstaller.installedVersion(v2))
        assertEquals(10L, v2.createdAt)
    }

    @Test
    fun version_downgrade_is_refused_before_network_fetch(): Unit = runBlocking {
        SharedRulesHubInstaller.install(db, entry(3), probes, loads(hubRule(3, "div.v3")), allFound, now = 10L)
        val v3 = stored()!!

        var loadCalls = 0
        val refused = SharedRulesHubInstaller.install(
            db, entry(2), probes,
            load = { loadCalls++; HubResult.Ok(hubRule(2, "div.v2")) },
            run = allFound
        )
        assertEquals(HubRuleInstallResult.Refused(HubError.VersionDowngrade(2, 3)), refused)
        assertEquals(0, loadCalls)
        assertEquals(v3, stored())
    }

    @Test
    fun pickProbes_filters_blacklisted_and_unknown_artist_and_prioritizes_known_lyrics(): Unit = runBlocking {
        val library = listOf(
            track("Blocked Song", "Noise Band", songA),
            track("01", "Unknown Artist", songA),
            track("No Words Yet", "Latin Band", null),
            track("Слова есть", "Русская Группа", songB),
            track("Known English", "Echo Lane", songA)
        )
        val blacklist = listOf(BlacklistRuleEntity("b1", BlacklistRuleType.ARTIST, "Noise Band", BlacklistMatchMode.CONTAINS_IGNORE_CASE))
        val picked = SiteRuleProbes.pickProbes(null, "", library, cyrillic = true, blacklist = blacklist)

        assertEquals(3, picked.size)
        assertFalse(picked.any { it.track.artist == "Noise Band" })
        assertFalse(picked.any { it.track.artist == "Unknown Artist" })
        // Known-lyrics Cyrillic track comes first when cyrillic=true
        assertEquals("Русская Группа", picked.first().track.artist)
        assertNotEquals(SharedRulesHubInstaller.ruleId("a-b.com/LYRICS"), SharedRulesHubInstaller.ruleId("a.b.com/LYRICS"))
    }

    @Test
    fun all_25_malicious_hub_fixtures_are_refused_by_client_and_never_stored(): Unit = runBlocking {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val cases = resource("hub/malicious/expected.txt").lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(25, cases.size)

        for (line in cases) {
            val file = line.substringBefore(' ')
            val bytes = resource("hub/malicious/$file.json").toByteArray(Charsets.UTF_8)
            val sha = RulesHubClient.sha256Hex(bytes)
            val entry = HubEntry(
                hubId = "lyrics.example.com/LYRICS",
                domain = "lyrics.example.com",
                mode = "LYRICS",
                name = "Malicious $file",
                version = 1,
                minAppVersionCode = 22,
                path = "rules/lyrics.example.com/LYRICS.json",
                sha256 = sha
            )
            val client = RulesHubClient(
                transport = HubTransport { url, _ -> HubResponse.Body(bytes, url) },
                trustedKeys = listOf(pair.public),
                appVersionCode = 22
            )
            val result = SharedRulesHubInstaller.install(
                db = db,
                entry = entry,
                probes = probes,
                load = { client.loadRule(it) },
                run = allFound
            )
            val refused = assertIs<HubRuleInstallResult.Refused>(result, "$file must be refused, got $result")
            assertTrue(
                refused.error is HubError.RuleRejected || refused.error is HubError.BadFormat,
                "$file: unexpected refusal error ${refused.error}"
            )
            assertNull(stored(), "$file must never be stored in Room")
        }
    }
}
