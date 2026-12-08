package com.lirix.app.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.feature.lrchub.LrcHubActions
import com.lirix.app.feature.lrchub.LrcHubSettings
import com.lirix.app.lrchub.LrcHubHttpRequest
import com.lirix.app.lrchub.LrcHubHttpResponse
import com.lirix.app.lrchub.LrcHubReportReason
import com.lirix.app.lrchub.LrcHubTransport
import com.lirix.app.ui.components.LrcHubReportDialog
import com.lirix.app.ui.components.PlayerContextOverflow
import com.lirix.app.ui.components.StudioPublishDialog
import com.lirix.app.ui.components.StudioPublishDraft
import com.lirix.app.ui.settings.LrcHubSettingsDialog
import com.lirix.app.ui.theme.LirixTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * LRC Hub UI (SPEC-LRC-HUB-01 §UI) on real rendered Compose (Robolectric): the opt-in settings
 * dialog, community LRC actions in "⋮", the report reason picker and publishing from the Studio.
 * Only the HTTP transport is a fake. Physical-device checks: NOT RUN in this suite.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "en-w360dp-h780dp-xhdpi")
class LrcHubUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun str(id: Int, vararg args: Any): String = rule.activity.getString(id, *args)
    private fun SemanticsNodeInteraction.assertTouchTarget() = assertHeightIsAtLeast(48.dp)

    private val requests = mutableListOf<LrcHubHttpRequest>()
    private val transport = LrcHubTransport { request ->
        requests += request
        LrcHubHttpResponse.Received(200, """{"ok":true,"service":"lirix-lrc-hub","version":1}""".toByteArray())
    }

    private fun newSettings(): LrcHubSettings {
        val suffix = System.nanoTime()
        return LrcHubSettings(context.getSharedPreferences("ui-hub-$suffix", Context.MODE_PRIVATE),
            context.getSharedPreferences("ui-hub-id-$suffix", Context.MODE_PRIVATE))
    }

    @Test fun settingsDialogIsOptInValidatesTheAddressAndChecksOnlyWhenOn() {
        val settings = newSettings()
        var open by mutableStateOf(true)
        var dismissed = false
        rule.setContent {
            LirixTheme {
                if (open) {
                    LrcHubSettingsDialog(settings, onDismiss = { dismissed = true; open = false }, actions = LrcHubActions(settings, transport))
                }
            }
        }
        rule.onNodeWithTag("lrc-hub-switch").assertIsOff().assertTouchTarget()
        // What is sent, as a ledger read as one phrase per row, plus the SHA-256 footnote.
        rule.onNodeWithText(str(R.string.lrc_hub_ledger_lookup_value)).assertTextContains(str(R.string.lrc_hub_ledger_lookup))
        rule.onNodeWithText(str(R.string.lrc_hub_ledger_publish_value)).assertTextContains(str(R.string.lrc_hub_ledger_publish))
        rule.onNodeWithText(str(R.string.lrc_hub_ledger_yours_value)).assertTextContains(str(R.string.lrc_hub_ledger_yours))
        rule.onNodeWithTag("lrc-hub-privacy").assertTextContains("SHA-256", substring = true)
        rule.onNodeWithTag("lrc-hub-check").assertIsNotEnabled().assertTouchTarget()
        rule.onNodeWithTag("lrc-hub-status").assertTextContains(str(R.string.lrc_hub_check_needs_switch))
        // Custom server field is hidden by default; normal users only flip the switch.
        rule.onAllNodesWithTag("lrc-hub-url").assertCountEquals(0)
        rule.onNodeWithTag("lrc-hub-custom-server-toggle").assertTouchTarget()
        assertTrue(requests.isEmpty())
        // Turning the switch on activates the default server immediately.
        rule.onNodeWithTag("lrc-hub-switch").performClick().assertIsOn()
        assertTrue(settings.enabled.value)
        rule.onNodeWithTag("lrc-hub-check").assertIsEnabled().performClick()
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("lrc-hub-status").assertTextContains(str(R.string.lrc_hub_check_ok, 1)) }.isSuccess }
        assertEquals(listOf("${LrcHubSettings.DEFAULT_BASE_URL}/v1/health"), requests.map { it.url })
        // Expanding "Custom server" reveals URL validation and reset to default.
        rule.onNodeWithTag("lrc-hub-custom-server-toggle").performClick()
        rule.onNodeWithTag("lrc-hub-url").performTextReplacement("http://lrc.example.org")
        rule.onNodeWithTag("lrc-hub-url-support", useUnmergedTree = true).assertTextContains(str(R.string.lrc_hub_url_not_https))
        rule.onNodeWithTag("lrc-hub-done").assertIsNotEnabled()
        rule.onNodeWithTag("lrc-hub-check").assertIsNotEnabled()
        rule.onNodeWithTag("lrc-hub-url").performTextReplacement("https://10.0.0.7")
        rule.onNodeWithTag("lrc-hub-url-support", useUnmergedTree = true).assertTextContains(str(R.string.lrc_hub_url_local))
        rule.onNodeWithTag("lrc-hub-url").performTextReplacement("https://LRC.example.org")
        rule.onNodeWithTag("lrc-hub-done").assertIsEnabled()
        rule.onNodeWithTag("lrc-hub-check").assertIsEnabled().performClick()
        rule.waitUntil(5_000) { requests.size == 2 }
        assertEquals("https://lrc.example.org/v1/health", requests.last().url)
        // Reset button clears the custom input back to the default server, then re-enter to verify save.
        rule.onNodeWithTag("lrc-hub-reset-url").assertTouchTarget().performClick()
        rule.onAllNodesWithTag("lrc-hub-reset-url").assertCountEquals(0)
        rule.onNodeWithTag("lrc-hub-url").performTextReplacement("https://LRC.example.org")
        // The key: none until the first signed action, so nothing to reset; then its ID, and a
        // confirmed reset replaces it.
        rule.onNodeWithTag("lrc-hub-key").assertTextContains(str(R.string.lrc_hub_key_none))
        rule.onAllNodesWithTag("lrc-hub-reset-key").assertCountEquals(0)
        val first = settings.getOrCreateIdentity().keyId
        rule.onNodeWithTag("lrc-hub-key").performScrollTo().assertContentDescriptionEquals(str(R.string.lrc_hub_key_value, first.take(8)))
        rule.onNodeWithTag("lrc-hub-reset-key").performScrollTo().assertTouchTarget().performClick()
        rule.onNodeWithTag("lrc-hub-reset-confirm").assertTouchTarget().performClick()
        val keyId = settings.keyId.value!!
        assertTrue("a new key", keyId != first)
        rule.onNodeWithTag("lrc-hub-key").assertContentDescriptionEquals(str(R.string.lrc_hub_key_value, keyId.take(8)))
        rule.onNodeWithTag("lrc-hub-status").assertTextContains(str(R.string.lrc_hub_key_reset_done))
        rule.onNodeWithTag("lrc-hub-done").performClick()
        assertTrue(dismissed)
        assertEquals("https://lrc.example.org", settings.baseUrl.value)
        assertEquals("https://lrc.example.org", settings.activeOrigin())
    }

    @Test @Config(qualifiers = "ru-w360dp-h780dp-xhdpi")
    fun overflowOffersLikeAndReportOnlyForCommunityLrc() {
        var community by mutableStateOf(false)
        var liked by mutableStateOf(false)
        var likes = 0
        var reports = 0
        rule.setContent {
            LirixTheme {
                PlayerContextOverflow(NowPlayingMode.KARAOKE, "hub-track", false, false,
                    onToggleOverlay = {}, onEditLyrics = {}, onSync = {}, onTranslations = {},
                    onSaveNotes = {}, onCalibrate = {}, onTeach = null, onTrackInfo = {}, onSettings = {},
                    onLikeCommunityLrc = { likes += 1 }.takeIf { community }, communityLrcLiked = liked,
                    onReportCommunityLrc = { reports += 1 }.takeIf { community })
            }
        }
        val menu = str(R.string.menu_overflow)
        rule.onNodeWithContentDescription(menu).performClick()
        rule.onAllNodesWithTag("menu-lrc-hub-like").assertCountEquals(0)
        rule.onAllNodesWithTag("menu-lrc-hub-report").assertCountEquals(0)
        rule.onNodeWithText(str(R.string.menu_edit_lyrics)).performClick() // closes the menu
        community = true
        rule.onNodeWithContentDescription(menu).performClick()
        rule.onNodeWithTag("menu-lrc-hub-like").assertTouchTarget().assertTextContains("Одобрить LRC").performClick()
        assertEquals(1, likes)
        liked = true
        rule.onNodeWithContentDescription(menu).performClick()
        rule.onNodeWithTag("menu-lrc-hub-like").assertTextContains("Убрать лайк LRC")
        rule.onNodeWithTag("menu-lrc-hub-report").assertTouchTarget().assertTextContains("Пожаловаться на LRC").performClick()
        assertEquals(1, reports)
    }

    @Test fun reportNeedsAReasonAndSendsTheChosenOne() {
        var open by mutableStateOf(true)
        var sent: LrcHubReportReason? = null
        rule.setContent {
            LirixTheme {
                if (open) LrcHubReportDialog(onDismiss = { open = false }, onReport = { sent = it; open = false })
            }
        }
        rule.onNodeWithTag("lrc-hub-report-send").assertIsNotEnabled().assertTouchTarget()
        LrcHubReportReason.entries.forEach { rule.onNodeWithTag("lrc-hub-report-${it.name}").assertIsDisplayed().assertTouchTarget() }
        rule.onNodeWithTag("lrc-hub-report-BAD_TIMING").performClick()
        rule.onNodeWithTag("lrc-hub-report-send").assertIsEnabled().performClick()
        assertEquals(LrcHubReportReason.BAD_TIMING, sent)
    }

    /*
     * Publishing from the Studio: the confirmation itself. What it carries (the Studio's export in
     * the hub's canonical form) is `StudioPublishCheckTest`. The whole Studio is not rendered here:
     * its playback poll and draft I/O outlive a Robolectric test and stall later Compose tests in
     * the same sandbox; the button is shown only when NowPlaying passes `onPublishLrc` (hub on).
     */
    @Test fun publishConfirmationNamesTheTrackLinesAndServerAndSendsOnlyOnConfirm() {
        val draft = StudioPublishDraft("[00:05.00]a\n[00:09.00]b\n[00:13.00]c\n[00:17.00]d\n[00:21.00]e\n[00:25.00]f", 60_000, 6)
        var open by mutableStateOf(true)
        var busy by mutableStateOf(false)
        var confirmed = 0
        var dismissed = 0
        rule.setContent {
            LirixTheme {
                if (open) {
                    StudioPublishDialog(draft, artist = "Кино", trackTitle = "Звезда", server = "lrc.example.org", busy = busy,
                        onConfirm = { confirmed += 1 }, onDismiss = { dismissed += 1 })
                }
            }
        }
        rule.onNodeWithText("Звезда").assertIsDisplayed() // The track is the title, the artist its lead.
        rule.onNodeWithText("Кино").assertIsDisplayed()
        rule.onNodeWithTag("studio-publish-lines").assertTextContains(str(R.string.lrc_hub_ledger_lines)).assertTextContains("6")
        rule.onNodeWithTag("studio-publish-server").assertTextContains("lrc.example.org")
        rule.onNodeWithText(str(R.string.lrc_hub_publish_notice)).assertIsDisplayed()
        assertEquals("nothing is sent before the confirmation", 0, confirmed)
        rule.onNodeWithTag("studio-publish-cancel").assertTouchTarget().performClick()
        assertEquals(1, dismissed)
        rule.onNodeWithTag("studio-publish-confirm").assertTouchTarget().assertTextContains(str(R.string.lrc_hub_publish_confirm)).performClick()
        assertEquals(1, confirmed)
        busy = true
        rule.onNodeWithTag("studio-publish-confirm").assertIsNotEnabled().assertTextContains(str(R.string.lrc_hub_publish_running))
        rule.onNodeWithTag("studio-publish-cancel").assertIsNotEnabled()
        open = false
        rule.waitForIdle()
    }
}
