package com.lirix.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.room.Room
import com.lirix.app.R
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.rules.HubResponse
import com.lirix.app.rules.HubTransport
import com.lirix.app.rules.RulesHubClient
import com.lirix.app.storage.AppDatabase
import com.lirix.app.ui.hub.RulesHubScreen
import com.lirix.app.ui.hub.RulesHubViewModel
import com.lirix.app.ui.theme.LirixTheme
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Rules hub screen states (SPEC-RULES-HUB-01 acceptance A8) at 200 % font, with a signed
 * synthetic catalogue served by a fake transport. Nothing here reaches the network.
 */
class RulesHubScreenUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private lateinit var db: AppDatabase

    @Before fun openDb() {
        db = Room.inMemoryDatabaseBuilder(ui.activity, AppDatabase::class.java).build()
    }

    @After fun closeDb() = db.close()

    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private val index = """{"schemaVersion":1,"generatedAt":1,"rules":[
        {"hubId":"lyrics.example.com/LYRICS","domain":"lyrics.example.com","mode":"LYRICS","name":"Lyrics Example","version":1,
         "minAppVersionCode":1,"path":"rules/lyrics.example.com/LYRICS.json","sha256":"${"a".repeat(64)}"},
        {"hubId":"chords.example.org/CHORDS","domain":"chords.example.org","mode":"CHORDS","name":"Chords Example","version":2,
         "minAppVersionCode":1,"path":"rules/chords.example.org/CHORDS.json","sha256":"${"b".repeat(64)}"},
        {"hubId":"future.example.com/LYRICS","domain":"future.example.com","mode":"LYRICS","name":"Future","version":1,
         "minAppVersionCode":99999,"path":"rules/future.example.com/LYRICS.json","sha256":"${"c".repeat(64)}"}]}""".toByteArray()

    private val transport = HubTransport { url, _ ->
        when {
            url.endsWith("index.json") -> HubResponse.Body(index, url)
            url.endsWith("index.json.sig") -> HubResponse.Body(Base64.getEncoder().encode(
                Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(index); sign() }), url)
            else -> HubResponse.HttpError(404)
        }
    }

    private fun show(keys: Boolean) {
        val vm = RulesHubViewModel(db, RulesHubClient(transport, if (keys) listOf(pair.public) else emptyList(), appVersionCode = 23),
            run = { _, _ -> RuleOutcome.Cancelled })
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                LirixTheme { RulesHubScreen(vm, onBack = {}) }
            }
        }
    }

    private fun text(id: Int, vararg args: Any) = ui.activity.getString(id, *args)

    @Test fun withoutABuiltInKeyTheHubSaysSoAndOffersNoRetry() {
        show(keys = false)
        ui.onNodeWithText(text(R.string.hub_not_configured)).assertIsDisplayed()
        ui.onNodeWithText(text(R.string.hub_retry)).assertDoesNotExist()
    }

    @Test fun aSignedCatalogueListsUsableRulesAndFilters() {
        show(keys = true)
        ui.waitUntil(5_000) { ui.onAllNodesWithTagExists("hub-entry-lyrics.example.com/LYRICS") }
        ui.onNodeWithText("Chords Example").assertIsDisplayed()
        ui.onNodeWithText("Future").assertDoesNotExist()
        ui.onNodeWithText(text(R.string.hub_hidden, 1)).assertExists()

        ui.onNodeWithText(text(R.string.teach_type_chords)).performClick()
        ui.onNodeWithText("Lyrics Example").assertDoesNotExist()
        ui.onNodeWithText(text(R.string.hub_filter_all)).performClick()

        ui.onNodeWithTag("hub-search").performTextInput("lyrics.example")
        ui.onNodeWithText("Chords Example").assertDoesNotExist()
        ui.onNodeWithText("Lyrics Example").assertIsDisplayed()
        ui.onNodeWithText(text(R.string.hub_install)).assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagExists(tag: String): Boolean =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
}
