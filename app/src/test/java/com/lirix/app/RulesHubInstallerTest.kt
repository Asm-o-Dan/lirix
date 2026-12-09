package com.lirix.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleFetchResult
import com.lirix.app.feature.lyrics.RuleFetcher
import com.lirix.app.feature.lyrics.RuleOutcome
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
import com.lirix.app.ui.RuleProbe
import com.lirix.app.ui.hub.HubCheck
import com.lirix.app.ui.hub.HubInstallResult
import com.lirix.app.ui.hub.HubInstallState
import com.lirix.app.ui.hub.RulesHubInstaller
import com.lirix.app.ui.hub.RulesHubWatermarkStore
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SPEC-RULES-HUB-01 §6–§7, acceptance A3 and A6, against a real in-memory Room database.
 * Song texts are synthetic; the expected states follow the spec, not the installer's output.
 */
@RunWith(AndroidJUnit4::class)
class RulesHubInstallerTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun entry(version: Int = 1) = HubEntry(
        hubId = "lyrics.example.com/LYRICS", domain = "lyrics.example.com", mode = "LYRICS", name = "Lyrics Example",
        version = version, minAppVersionCode = 23, path = "rules/lyrics.example.com/LYRICS.json", sha256 = "a".repeat(64)
    )

    private fun hubRule(version: Int = 1, selector: String = "div.song-text") = HubRule(
        entry(version),
        RuleDraft(
            domain = "lyrics.example.com", name = "Lyrics Example", mode = "LYRICS", contentSelector = selector,
            stripSelectors = listOf(".ad"), searchUrlTemplate = "https://lyrics.example.com/search?q={query}", searchResultSelector = "a.result"
        ),
        text = "{}"
    )

    private fun track(title: String, artist: String) = TrackEntity(trackKey = "$artist|$title", title = title, artist = artist, sourcePackage = "p")

    private val songA = (1..10).joinToString("\n") { "Grey water folding line $it under paper skies tonight" }
    private val songB = (1..10).joinToString("\n") { "Lanterns swinging on the harbour wall verse $it" }
    private val songC = (1..10).joinToString("\n") { "Morning trains are running north refrain $it" }
    private val probes = listOf(RuleProbe(track("A", "Echo"), songA), RuleProbe(track("B", "Bell"), null), RuleProbe(track("C", "Coast"), null))

    private fun success(text: String) = RuleOutcome.Success(text, "https://lyrics.example.com/s", null, null, 1f, "LYRICS", usedWebView = false)
    private fun answers(vararg byTitle: Pair<String, RuleOutcome>): suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome {
        val map = byTitle.toMap()
        return { _, t -> map[t.title] ?: RuleOutcome.NotFound("u", t.title) }
    }
    private val allFound = answers("A" to success(songA), "B" to success(songB), "C" to success(songC))
    private fun loads(rule: HubRule): suspend (HubEntry) -> HubResult<HubRule> = { HubResult.Ok(rule) }

    private fun stored(): CustomLyricsRuleEntity? = runBlocking { db.lyricsDao().getRuleById(RulesHubInstaller.ruleId("lyrics.example.com/LYRICS")) }
    private fun status(rule: CustomLyricsRuleEntity) = JSONObject(rule.ruleJson).getString("status")

    @Test
    fun a_rule_that_finds_other_songs_is_switched_on() = runBlocking {
        val result = RulesHubInstaller.install(db, entry(), probes, loads(hubRule()), allFound, now = 10)
        assertTrue("got $result", result is HubInstallResult.Activated)
        val rule = stored()!!
        assertTrue(rule.isEnabled)
        assertEquals("ACTIVE", status(rule))
        assertEquals("hub", rule.author)
        assertEquals(1, RulesHubInstaller.stamp(rule)!!.version)
        assertEquals(HubInstallState.INSTALLED, RulesHubInstaller.state(entry(), rule))
        assertEquals("div.song-text", CustomRuleLyricsProvider.parseConfig(rule.ruleJson, rule.domain, rule.name).contentSelector)
    }

    @Test
    fun a_failing_rule_stays_a_draft_that_never_runs_on_its_own() = runBlocking {
        val wrong = answers("A" to success(songB)) // known text of song A differs from the answer
        val result = RulesHubInstaller.install(db, entry(), probes, loads(hubRule()), wrong)
        assertEquals(HubInstallResult.NotActivated(HubCheck.Failed, draftSaved = true), result)
        val rule = stored()!!
        assertFalse(rule.isEnabled)
        assertEquals("DRAFT", status(rule))

        // A3: the cascade's call (no allowDraft) makes no request at all.
        var requests = 0
        val outcome = CustomRuleLyricsProvider(rule, RuleFetcher { url, _ -> requests++; RuleFetchResult.HttpError(url, 500) })
            .resolve(track("Any", "One"))
        assertEquals(RuleOutcome.Draft, outcome)
        assertEquals(0, requests)
        assertFalse(CustomRuleLyricsProvider(rule, RuleFetcher { url, _ -> requests++; RuleFetchResult.HttpError(url, 500) }).getLyrics(track("Any", "One")).hasLyrics)
        assertEquals(0, requests)
    }

    @Test
    fun the_same_block_for_two_songs_fails_the_rule() = runBlocking {
        val frame = (1..10).joinToString("\n") { "Top 100 songs of the week, position $it, listen now" }
        val result = RulesHubInstaller.install(db, entry(), probes.drop(1), loads(hubRule()), answers("B" to success(frame), "C" to success(frame)))
        assertEquals(HubInstallResult.NotActivated(HubCheck.Failed, draftSaved = true), result)
    }

    @Test
    fun nothing_found_leaves_the_choice_to_the_user() = runBlocking {
        val result = RulesHubInstaller.install(db, entry(), probes, loads(hubRule()), answers())
        assertEquals(HubInstallResult.NotActivated(HubCheck.NothingFound, draftSaved = true), result)
        assertFalse(stored()!!.isEnabled)

        // Checking the draft again keeps offering the choice (it is still a draft, not an update).
        assertEquals(HubInstallResult.NotActivated(HubCheck.NothingFound, draftSaved = true),
            RulesHubInstaller.install(db, entry(), probes, loads(hubRule()), answers()))

        assertTrue(RulesHubInstaller.activateDraft(db, stored()!!.id, now = 20))
        assertTrue(stored()!!.isEnabled)
        assertEquals("ACTIVE", status(stored()!!))
        // Only hub drafts can be switched on this way.
        db.lyricsDao().saveRule(CustomLyricsRuleEntity(id = "mine", domain = "x.example.com", name = "x", ruleJson = "{\"status\":\"DRAFT\"}", isEnabled = false))
        assertFalse(RulesHubInstaller.activateDraft(db, "mine"))
    }

    @Test
    fun an_update_replaces_the_rule_only_after_its_check() = runBlocking {
        RulesHubInstaller.install(db, entry(1), probes, loads(hubRule(1)), allFound, now = 10)
        val v1 = stored()!!
        assertEquals(HubInstallState.UPDATE_AVAILABLE, RulesHubInstaller.state(entry(2), v1))

        val failed = RulesHubInstaller.install(db, entry(2), probes, loads(hubRule(2, "div.lyrics-v2")), answers(), now = 20)
        assertEquals(HubInstallResult.NotActivated(HubCheck.NothingFound, draftSaved = false), failed)
        assertEquals("the old version keeps working", v1, stored())

        val passed = RulesHubInstaller.install(db, entry(2), probes, loads(hubRule(2, "div.lyrics-v2")), allFound, now = 30)
        assertTrue(passed is HubInstallResult.Activated)
        val v2 = stored()!!
        assertEquals(2, RulesHubInstaller.stamp(v2)!!.version)
        assertEquals("div.lyrics-v2", CustomRuleLyricsProvider.parseConfig(v2.ruleJson, v2.domain, v2.name).contentSelector)
        assertEquals("first install time kept", 10L, v2.createdAt)
        assertTrue(v2.isEnabled)
    }

    @Test
    fun a_rule_the_user_changed_is_never_overwritten() = runBlocking {
        RulesHubInstaller.install(db, entry(1), probes, loads(hubRule(1)), allFound, now = 10)
        val installed = stored()!!
        // The user narrowed the selector (the hub stamp stays in the JSON).
        val json = JSONObject(installed.ruleJson)
        json.getJSONObject("content").put("contentSelector", "div.song-text > p")
        val edited = installed.copy(ruleJson = json.toString())
        db.lyricsDao().saveRule(edited)

        assertEquals(HubInstallState.CHANGED_BY_USER, RulesHubInstaller.state(entry(2), edited))
        assertEquals(HubInstallResult.ChangedByUser, RulesHubInstaller.install(db, entry(2), probes, loads(hubRule(2)), allFound))
        assertEquals(edited, stored())

        // Teach Mode re-taught the site under the same id: no hub stamp, the rule is the user's.
        val retaught = installed.copy(ruleJson = """{"schemaVersion":2,"status":"ACTIVE","content":{"mode":"LYRICS","contentSelector":"article"}}""")
        db.lyricsDao().saveRule(retaught)
        assertEquals(HubInstallState.CHANGED_BY_USER, RulesHubInstaller.state(entry(1), retaught))
        assertEquals(HubInstallResult.ChangedByUser, RulesHubInstaller.install(db, entry(2), probes, loads(hubRule(2)), allFound))
        assertEquals(retaught, stored())
    }

    @Test
    fun a_refused_download_stores_nothing() = runBlocking {
        val result = RulesHubInstaller.install(db, entry(), probes, { HubResult.Failed(HubError.ChecksumMismatch) }, allFound)
        assertEquals(HubInstallResult.Refused(HubError.ChecksumMismatch), result)
        assertEquals(null, stored())
    }

    @Test
    fun hub_ids_that_read_alike_get_different_rules() {
        // Readable prefix plus the first 8 hex digits of SHA-256 of the exact id (computed outside the app).
        assertEquals("hub_xn_e1afmkfd_xn_p1ai_lyrics_03e73879", RulesHubInstaller.ruleId("xn--e1afmkfd.xn--p1ai/LYRICS"))
        assertNotEquals(RulesHubInstaller.ruleId("a-b.com/LYRICS"), RulesHubInstaller.ruleId("a.b.com/LYRICS"))
    }

    @Test
    fun a_downgrade_to_an_older_rule_version_is_refused_without_fetching_or_overwriting() = runBlocking {
        RulesHubInstaller.install(db, entry(3), probes, loads(hubRule(3, "div.lyrics-v3")), allFound, now = 10)
        val v3 = stored()!!
        assertEquals(3, RulesHubInstaller.installedVersion(v3))
        assertEquals(HubInstallState.INSTALLED, RulesHubInstaller.state(entry(2), v3))

        var loadCalls = 0
        val downgrade = RulesHubInstaller.install(
            db, entry(2), probes,
            load = { loadCalls++; HubResult.Ok(hubRule(2, "div.lyrics-v2")) },
            run = allFound, now = 20
        )
        assertEquals(HubInstallResult.Refused(HubError.VersionDowngrade(offeredVersion = 2, installedVersion = 3)), downgrade)
        assertEquals("Downgrade must be refused before any network fetch", 0, loadCalls)
        assertEquals("Installed v3 rule must remain untouched", v3, stored())

        // Downgrade protection also applies when the stored rule is still a DRAFT.
        db.lyricsDao().deleteRule(v3.id)
        RulesHubInstaller.install(db, entry(2), probes, loads(hubRule(2, "div.lyrics-v2")), answers(), now = 30)
        val draftV2 = stored()!!
        assertFalse(draftV2.isEnabled)
        val draftDowngrade = RulesHubInstaller.install(
            db, entry(1), probes,
            load = { loadCalls++; HubResult.Ok(hubRule(1, "div.lyrics-v1")) },
            run = allFound, now = 40
        )
        assertEquals(HubInstallResult.Refused(HubError.VersionDowngrade(offeredVersion = 1, installedVersion = 2)), draftDowngrade)
        assertEquals(0, loadCalls)
        assertEquals(draftV2, stored())
    }

    @Test
    fun watermark_store_persists_generatedAt_monotonically_and_rejects_rollback() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences(RulesHubWatermarkStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()

        val store = RulesHubWatermarkStore(ctx)
        assertEquals(0L, store.lastAcceptedGeneratedAt())

        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        fun clientFor(generatedAt: Long): RulesHubClient {
            val body = """{"schemaVersion":1,"generatedAt":$generatedAt,"rules":[]}""".toByteArray()
            val sig = Base64.getEncoder().encode(
                Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(body); sign() }
            )
            val transport = HubTransport { url, _ ->
                when {
                    url.endsWith("index.json") -> HubResponse.Body(body, url)
                    url.endsWith("index.json.sig") -> HubResponse.Body(sig, url)
                    else -> HubResponse.HttpError(404)
                }
            }
            return RulesHubClient(transport, listOf(pair.public), appVersionCode = 23, watermarkStore = RulesHubWatermarkStore(ctx))
        }

        val first = clientFor(1_763_400_000_000L).loadIndex()
        assertTrue("Expected Ok, got $first", first is HubResult.Ok)
        // Persisted across fresh store instances.
        assertEquals(1_763_400_000_000L, RulesHubWatermarkStore(ctx).lastAcceptedGeneratedAt())

        // Direct attempts to lower or zero the watermark are ignored.
        store.recordAcceptedGeneratedAt(1_763_300_000_000L)
        store.recordAcceptedGeneratedAt(0L)
        store.recordAcceptedGeneratedAt(-5L)
        assertEquals(1_763_400_000_000L, RulesHubWatermarkStore(ctx).lastAcceptedGeneratedAt())

        // Replayed older signed index is rejected by the client using the persisted watermark.
        val rolledBack = clientFor(1_763_300_000_000L).loadIndex()
        assertEquals(
            HubResult.Failed(HubError.StaleIndex(1_763_300_000_000L, 1_763_400_000_000L)),
            rolledBack
        )
    }
}
