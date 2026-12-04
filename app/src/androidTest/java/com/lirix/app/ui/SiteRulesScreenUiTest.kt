package com.lirix.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.room.Room
import com.lirix.app.R
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.ui.rules.SiteRulesScreen
import com.lirix.app.ui.rules.SiteRulesViewModel
import com.lirix.app.ui.theme.LirixTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Settings → Lyrics sources at 200 % font (intake SITE_RULES_SOURCES_20261118, S7). No network. */
class SiteRulesScreenUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: AppDatabase

    @Before fun openDb() {
        db = Room.inMemoryDatabaseBuilder(ui.activity, AppDatabase::class.java).allowMainThreadQueries().build()
    }

    @After fun closeDb() = db.close()

    private fun rule(id: String, status: String, enabled: Boolean) = CustomLyricsRuleEntity(
        id = id, domain = "$id.example.com", name = id,
        ruleJson = """{"schemaVersion":2,"status":"$status","content":{"mode":"LYRICS","contentSelector":"div.song"}}""",
        isEnabled = enabled
    )

    private fun show() {
        val vm = SiteRulesViewModel(db, run = { _, _ -> RuleOutcome.Cancelled }, cyrillic = false)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                LirixTheme { SiteRulesScreen(vm, onBack = {}) }
            }
        }
    }

    private fun text(id: Int, vararg args: Any) = ui.activity.getString(id, *args)

    @Test
    fun no_rules_explains_where_they_come_from() {
        show()
        ui.onNodeWithTag("sources-empty").assertIsDisplayed()
    }

    @Test
    fun a_working_rule_can_be_switched_off_and_a_draft_offers_a_check() {
        runBlocking { db.lyricsDao().saveRule(rule("on", "ACTIVE", true)); db.lyricsDao().saveRule(rule("draft", "DRAFT", false)) }
        show()
        ui.onNodeWithText("on.example.com").assertIsDisplayed()
        val switch = ui.onNodeWithTag("sources-switch", useUnmergedTree = true)
        switch.assertIsOn().performClick()
        ui.waitUntil(5_000) { runBlocking { db.lyricsDao().getActiveRules().isEmpty() } }
        switch.assertIsOff()
        ui.onNodeWithText(text(R.string.sources_check)).assertIsDisplayed()
    }

    @Test
    fun deleting_asks_first() {
        runBlocking { db.lyricsDao().saveRule(rule("own", "ACTIVE", true)) }
        show()
        ui.onNodeWithTag("sources-more").performClick()
        ui.onNodeWithTag("sources-delete").performClick()
        ui.onNodeWithText(text(R.string.sources_delete_title)).assertIsDisplayed()
        assertEquals(1, runBlocking { db.lyricsDao().getActiveRules().size })
        ui.onNodeWithTag("sources-delete-confirm").performClick()
        ui.waitUntil(5_000) { runBlocking { db.lyricsDao().getRuleById("own") == null } }
        assertFalse(runBlocking { db.lyricsDao().getActiveRules().any { it.id == "own" } })
    }
}
