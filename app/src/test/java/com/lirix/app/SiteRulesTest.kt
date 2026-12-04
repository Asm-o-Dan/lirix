package com.lirix.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.rules.HubEntry
import com.lirix.app.rules.HubResult
import com.lirix.app.rules.HubRule
import com.lirix.app.rules.RuleDraft
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.RuleProbe
import com.lirix.app.ui.hub.HubInstallResult
import com.lirix.app.ui.hub.RulesHubInstaller
import com.lirix.app.ui.rules.SiteRuleCheck
import com.lirix.app.ui.rules.SiteRuleOrigin
import com.lirix.app.ui.rules.SiteRuleState
import com.lirix.app.ui.rules.SiteRules
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings → Lyrics sources (intake SITE_RULES_SOURCES_20261118, criteria S1–S6), against a real
 * in-memory Room database. Expected states come from the intake, not from the code under test.
 */
@RunWith(AndroidJUnit4::class)
class SiteRulesTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private fun json(status: String, mode: String = "LYRICS") =
        """{"schemaVersion":2,"status":"$status","site":{"domain":"lyrics.example.com","name":"Example"},
            "search":{"urlTemplate":"https://lyrics.example.com/search?q={query}"},
            "content":{"mode":"$mode","contentSelector":"div.song"}}"""

    private fun rule(id: String, status: String, enabled: Boolean, builtIn: Boolean = false, mode: String = "LYRICS") =
        CustomLyricsRuleEntity(id = id, domain = "lyrics.example.com", name = "Example", ruleJson = json(status, mode),
            isEnabled = enabled, isBuiltIn = builtIn, createdAt = 1, updatedAt = 1)

    private fun save(vararg rules: CustomLyricsRuleEntity) = runBlocking { rules.forEach { db.lyricsDao().saveRule(it) } }
    private fun stored(id: String) = runBlocking { db.lyricsDao().getRuleById(id) }
    private fun activeIds() = runBlocking { db.lyricsDao().getActiveRules().map { it.id }.toSet() }
    private fun status(id: String) = JSONObject(stored(id)!!.ruleJson).getString("status")

    private fun track(title: String) = TrackEntity(trackKey = "k_$title", title = title, artist = "Artist $title", sourcePackage = "ru.yandex.music")
    private val songA = (1..10).joinToString("\n") { "Grey water folding line $it under paper skies tonight" }
    private val songB = (1..10).joinToString("\n") { "Lanterns swinging on the harbour wall verse $it" }
    private val probes = listOf(RuleProbe(track("A"), songA), RuleProbe(track("B"), null))
    private fun success(text: String) = RuleOutcome.Success(text, "https://lyrics.example.com/s", null, null, 1f, "LYRICS", usedWebView = false)
    private val bothFound: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome =
        { _, t -> if (t.title == "A") success(songA) else success(songB) }

    @Test
    fun state_and_origin_are_read_from_the_stored_rule() {
        assertEquals(SiteRuleState.ON, SiteRules.rowOf(rule("a", "ACTIVE", true)).state)
        assertEquals(SiteRuleState.OFF, SiteRules.rowOf(rule("a", "ACTIVE", false)).state)
        assertEquals(SiteRuleState.DRAFT, SiteRules.rowOf(rule("a", "DRAFT", false)).state)
        assertEquals("a draft is never 'on', even if flagged", SiteRuleState.DRAFT, SiteRules.rowOf(rule("a", "DRAFT", true)).state)
        assertEquals(SiteRuleOrigin.OWN, SiteRules.rowOf(rule("a", "ACTIVE", true)).origin)
        assertEquals(SiteRuleOrigin.BUILT_IN, SiteRules.rowOf(rule("a", "ACTIVE", true, builtIn = true)).origin)
        assertEquals("SYNCED", SiteRules.rowOf(rule("a", "ACTIVE", true, mode = "SYNCED")).mode)
        // Claiming to be from the hub without the hub's stamp does not make a rule a hub rule.
        assertEquals(SiteRuleOrigin.OWN, SiteRules.rowOf(rule("a", "ACTIVE", true).copy(author = "hub")).origin)
    }

    @Test
    fun switching_off_and_on_changes_what_the_search_uses() = runBlocking {
        save(rule("a", "ACTIVE", true))
        assertTrue(SiteRules.setEnabled(db, "a", false, now = 5))
        assertEquals(emptySet<String>(), activeIds())
        assertEquals(5L, stored("a")!!.updatedAt)
        assertTrue(SiteRules.setEnabled(db, "a", true, now = 6))
        assertEquals(setOf("a"), activeIds())
        assertFalse("nothing to change", SiteRules.setEnabled(db, "a", true))
        assertFalse("unknown rule", SiteRules.setEnabled(db, "missing", false))
    }

    @Test
    fun a_draft_cannot_be_switched_on_without_a_check() = runBlocking {
        save(rule("d", "DRAFT", false))
        assertFalse(SiteRules.setEnabled(db, "d", true))
        assertEquals(emptySet<String>(), activeIds())
        assertEquals("DRAFT", status("d"))
    }

    @Test
    fun a_passed_check_switches_a_draft_on_and_leaves_a_switched_off_rule_off() = runBlocking {
        save(rule("d", "DRAFT", false), rule("off", "ACTIVE", false))
        assertEquals(SiteRuleCheck.Passed(activated = true), SiteRules.check(db, "d", probes, bothFound, now = 9))
        assertEquals("ACTIVE", status("d"))
        assertEquals(setOf("d"), activeIds())
        assertEquals(SiteRuleCheck.Passed(activated = false), SiteRules.check(db, "off", probes, bothFound))
        assertFalse("the user's switch-off wins", stored("off")!!.isEnabled)
    }

    @Test
    fun a_wrong_text_for_another_song_keeps_the_draft_off() = runBlocking {
        save(rule("d", "DRAFT", false))
        // The site returns song A's block for song B too: the rule grabs the page frame.
        val sameBlock: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome = { _, _ -> success(songA) }
        assertEquals(SiteRuleCheck.Failed, SiteRules.check(db, "d", probes, sameBlock))
        assertEquals("DRAFT", status("d"))
        assertEquals(emptySet<String>(), activeIds())
    }

    @Test
    fun nothing_found_needs_the_users_explicit_choice() = runBlocking {
        save(rule("d", "DRAFT", false))
        val missing: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome = { _, t -> RuleOutcome.NotFound("u", t.title) }
        assertEquals(SiteRuleCheck.NothingFound, SiteRules.check(db, "d", probes, missing))
        assertEquals(emptySet<String>(), activeIds())
        assertTrue(SiteRules.enableUnchecked(db, "d", now = 7))
        assertEquals("ACTIVE", status("d"))
        assertEquals(setOf("d"), activeIds())
    }

    @Test
    fun a_rule_changed_during_the_check_is_not_overwritten() = runBlocking {
        save(rule("d", "DRAFT", false))
        val editsMeanwhile: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome = { r, t ->
            if (t.title == "A") db.lyricsDao().saveRule(r.copy(name = "Edited by the user", updatedAt = 99))
            bothFound(r, t)
        }
        assertEquals(SiteRuleCheck.Changed, SiteRules.check(db, "d", probes, editsMeanwhile))
        assertEquals("Edited by the user", stored("d")!!.name)
        assertEquals("DRAFT", status("d"))

        save(rule("gone", "DRAFT", false))
        val deletesMeanwhile: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome = { r, t ->
            db.lyricsDao().deleteRule(r.id); bothFound(r, t)
        }
        assertEquals(SiteRuleCheck.Changed, SiteRules.check(db, "gone", probes, deletesMeanwhile))
        assertNull("a deleted rule is not brought back", stored("gone"))
    }

    @Test
    fun own_rules_can_be_deleted_built_in_ones_cannot() = runBlocking {
        save(rule("own", "ACTIVE", true), rule("app", "ACTIVE", true, builtIn = true))
        assertTrue(SiteRules.delete(db, "own"))
        assertNull(stored("own"))
        assertFalse(SiteRules.delete(db, "app"))
        assertTrue(stored("app") != null)
    }

    @Test
    fun a_hub_update_keeps_a_rule_the_user_switched_off_off() = runBlocking {
        fun entry(version: Int) = HubEntry(
            hubId = "lyrics.example.com/LYRICS", domain = "lyrics.example.com", mode = "LYRICS", name = "Example",
            version = version, minAppVersionCode = 1, path = "rules/lyrics.example.com/LYRICS.json", sha256 = "a".repeat(64)
        )
        fun hubRule(version: Int, selector: String) = HubRule(entry(version), RuleDraft(
            domain = "lyrics.example.com", name = "Example", mode = "LYRICS", contentSelector = selector,
            searchUrlTemplate = "https://lyrics.example.com/search?q={query}", searchResultSelector = "a.result"
        ), text = "{}")
        val id = RulesHubInstaller.ruleId("lyrics.example.com/LYRICS")
        RulesHubInstaller.install(db, entry(1), probes, { HubResult.Ok(hubRule(1, "div.v1")) }, bothFound, now = 10)
        assertTrue(stored(id)!!.isEnabled)
        assertTrue(SiteRules.setEnabled(db, id, false, now = 11))

        val result = RulesHubInstaller.install(db, entry(2), probes, { HubResult.Ok(hubRule(2, "div.v2")) }, bothFound, now = 12)
        assertTrue("got $result", result is HubInstallResult.UpdatedStaysOff)
        val updated = stored(id)!!
        assertFalse("still off", updated.isEnabled)
        assertTrue("new version stored", updated.ruleJson.contains("div.v2"))
        assertEquals(SiteRuleState.OFF, SiteRules.rowOf(updated).state)
        assertEquals(SiteRuleOrigin.HUB, SiteRules.rowOf(updated).origin)
    }
}
