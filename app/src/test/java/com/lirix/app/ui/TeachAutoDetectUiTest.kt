package com.lirix.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.AutoDetectRejection
import com.lirix.app.feature.lyrics.ContentBlockDetection
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LirixTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ROADMAP Н2 (Slice 2) / SPEC-TEACH-H2-01 UI tests:
 * «Подобрать автоматически» button in [TeachStageDock] + [TeachAutoDetectPreviewSheet]
 * driven by the real [com.lirix.app.feature.lyrics.ContentBlockAutoDetector] and golden
 * HTML fixtures in `fixtures/rules/`.
 *
 * Physical-device WebView verification: NOT RUN in this JVM/Robolectric suite.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class TeachAutoDetectUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun str(id: Int, vararg args: Any): String = rule.activity.getString(id, *args)
    private fun SemanticsNodeInteraction.assertTouchTarget() = assertHeightIsAtLeast(48.dp)

    private fun fixture(path: String): String =
        javaClass.classLoader?.getResourceAsStream("fixtures/rules/$path")?.bufferedReader()?.use { it.readText() }
            ?: error("Fixture not found: $path")

    private fun expectedText(site: String): String =
        fixture("$site/expected.txt").replace("\r\n", "\n").trimEnd('\n')

    private fun selectDockState(
        domain: String,
        isAutoDetecting: Boolean = false
    ) = TeachDockState(
        isInspectorMode = false,
        hasValidSelection = false,
        hasSavedBinding = false,
        hasTargetTrack = true,
        trackTitle = "Огни над рекой",
        domain = domain,
        selectedLinesCount = 0,
        strippedBlocksCount = 0,
        canNarrow = false,
        contentType = TargetContentType.CHORDS,
        isSavingBinding = false,
        bindingError = false,
        isAutoDetecting = isAutoDetecting,
        canAutoDetect = domain.isNotBlank()
    )

    @Test
    fun stageOneAutoDetectButtonRespectsDomainStateShowsProgressAndFiresCallback() {
        var domain by mutableStateOf("")
        var running by mutableStateOf(false)
        var clicks = 0

        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TeachStageDock(
                    state = selectDockState(domain = domain, isAutoDetecting = running),
                    onStartSelection = {},
                    onStopSelection = {},
                    onContentTypeSelected = {},
                    onNarrow = {},
                    onExpand = {},
                    onEnterStripMode = {},
                    onResetSelection = {},
                    onOpenPreview = {},
                    onSaveForTrack = {},
                    onCheckSite = {},
                    onFinishWithoutSiteCheck = {},
                    onAutoDetect = { clicks++ }
                )
            }
        }

        // Disabled until a content site domain is open (e.g. still on search engine).
        rule.onNodeWithTag("teach-auto-detect-button")
            .assertIsDisplayed()
            .assertTouchTarget()
            .assertIsNotEnabled()
            .assertTextContains(str(R.string.teach_auto_detect_cta))

        // Enabled on a song site; clicking triggers auto-detect.
        domain = "amdm.ru"
        rule.onNodeWithTag("teach-auto-detect-button")
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clicks)

        // Running state shows spinner and disables both manual and auto-detect actions.
        running = true
        rule.onNodeWithTag("teach-auto-detect-progress").assertIsDisplayed()
        rule.onNodeWithTag("teach-auto-detect-button")
            .assertIsNotEnabled()
            .assertTextContains(str(R.string.teach_auto_detect_running))
        rule.onNodeWithTag("teach-primary-action").assertIsNotEnabled()
    }

    @Test
    fun amdmChordsFixturePreviewDisplaysSelectorStrippedMetaGoldenTextAndActions() {
        val html = fixture("amdm/song.html")
        val detection = detectContentBlockForTeach(html, TargetContentType.CHORDS, "Огни над рекой", "Тихий Причал")
        assertTrue("Expected Detected for amdm fixture, got $detection", detection is ContentBlockDetection.Detected)

        var applied: ContentBlockDetection.Detected? = null
        var edited: ContentBlockDetection.Detected? = null
        var session by mutableStateOf(
            TeachAutoDetectSession(html, "amdm.ru", TargetContentType.CHORDS, detection)
        )

        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                TeachAutoDetectPreviewSheet(
                    session = session,
                    canSave = true,
                    isSaving = false,
                    bindingError = false,
                    targetLanguage = "ru",
                    onContentTypeSelected = {},
                    onTargetLanguageSelected = {},
                    onApplyAndSave = { applied = it },
                    onEditSelection = { edited = it },
                    onSelectManually = {},
                    onDismiss = {}
                )
            }
        }

        rule.onNodeWithTag("teach-autodetect-sheet").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.teach_auto_detect_found_title)).assertIsDisplayed()
        rule.onNodeWithTag("teach-autodetect-selector").assertTextContains("pre.b-podbor__text", substring = true)
        rule.onNodeWithTag("teach-autodetect-stripped").assertIsDisplayed()
        rule.onNodeWithTag("teach-autodetect-preview-text")
            .performScrollTo()
            .assertTextContains(expectedText("amdm").lineSequence().first(), substring = true)

        rule.onNodeWithTag("teach-autodetect-edit")
            .assertTouchTarget()
            .assertTextContains(str(R.string.teach_auto_detect_edit_manual))
            .performClick()
        assertNotNull(edited)
        assertEquals("pre.b-podbor__text", edited?.contentSelector)
        assertEquals(expectedText("amdm"), edited?.extractedText)
        assertTrue(encodeStripSelectorsJson(edited!!.stripSelectors).contains(".podbor-tip"))

        rule.onNodeWithTag("teach-autodetect-apply")
            .assertTouchTarget()
            .assertTextContains(str(R.string.teach_save_selection))
            .performClick()
        assertNotNull(applied)
        assertEquals(expectedText("amdm"), applied?.extractedText)
    }

    @Test
    fun amalgamaBilingualPageRejectsLyricsThenDetectsTranslationOnLiveModeSwitch() {
        val html = fixture("amalgama/song.html")
        val initial = detectContentBlockForTeach(html, TargetContentType.LYRICS, "Paper Boats", "Harbor Lights")
        assertEquals(ContentBlockDetection.Rejected(AutoDetectRejection.BILINGUAL_AMBIGUOUS), initial)

        var session by mutableStateOf(
            TeachAutoDetectSession(html, "amalgama-lab.com", TargetContentType.LYRICS, initial)
        )
        var targetLang by mutableStateOf("ru")
        var manualCalls = 0
        var saved: ContentBlockDetection.Detected? = null

        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TeachAutoDetectPreviewSheet(
                    session = session,
                    canSave = true,
                    isSaving = false,
                    bindingError = false,
                    targetLanguage = targetLang,
                    onContentTypeSelected = { newType ->
                        val next = detectContentBlockForTeach(html, newType, "Paper Boats", "Harbor Lights")
                        session = session.copy(contentType = newType, detection = next)
                    },
                    onTargetLanguageSelected = { targetLang = it },
                    onApplyAndSave = { saved = it },
                    onEditSelection = {},
                    onSelectManually = { manualCalls++ },
                    onDismiss = {}
                )
            }
        }

        // Initially rejected as bilingual ambiguous in LYRICS mode; no Save button shown.
        rule.onNodeWithText(str(R.string.teach_auto_detect_rejected_title)).assertIsDisplayed()
        rule.onNodeWithTag("teach-autodetect-rejection")
            .assertTextContains(str(R.string.teach_auto_detect_reject_bilingual))
        rule.onAllNodesWithTag("teach-autodetect-apply").assertCountEquals(0)
        rule.onNodeWithTag("teach-autodetect-manual").assertTouchTarget().assertIsDisplayed()

        // Switching to «Перевод» re-runs ContentBlockAutoDetector on the captured HTML and detects #click_area.
        rule.onNodeWithTag("teach-autodetect-type-translation").assertTouchTarget().performClick()
        rule.onNodeWithText(str(R.string.teach_auto_detect_found_title)).assertIsDisplayed()
        rule.onNodeWithTag("teach-autodetect-languages").assertIsDisplayed()
        rule.onNodeWithTag("teach-autodetect-selector").assertTextContains("#click_area", substring = true)
        rule.onNodeWithTag("teach-autodetect-apply").assertTouchTarget().performClick()

        assertNotNull(saved)
        assertEquals("#click_area", saved?.contentSelector)
        assertEquals(expectedText("amalgama"), saved?.extractedText)
        assertEquals(0, manualCalls)
    }

    @Test
    fun modernLyricsFixtureRejectsChordsAndRecoversOnLyricsSwitch() {
        val html = fixture("modern/song.html")
        val chordsResult = detectContentBlockForTeach(html, TargetContentType.CHORDS, "Rain", "Echo Lane")
        assertEquals(ContentBlockDetection.Rejected(AutoDetectRejection.NO_CHORDS_FOUND), chordsResult)

        var session by mutableStateOf(
            TeachAutoDetectSession(html, "modern-lyrics.example", TargetContentType.CHORDS, chordsResult)
        )

        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                TeachAutoDetectPreviewSheet(
                    session = session,
                    canSave = false,
                    isSaving = false,
                    bindingError = false,
                    targetLanguage = "ru",
                    onContentTypeSelected = { newType ->
                        val next = detectContentBlockForTeach(html, newType, "Rain", "Echo Lane")
                        session = session.copy(contentType = newType, detection = next)
                    },
                    onTargetLanguageSelected = {},
                    onApplyAndSave = {},
                    onEditSelection = {},
                    onSelectManually = {},
                    onDismiss = {}
                )
            }
        }

        rule.onNodeWithTag("teach-autodetect-rejection")
            .assertTextContains(str(R.string.teach_auto_detect_reject_no_chords))

        rule.onNodeWithTag("teach-autodetect-type-lyrics").assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-autodetect-selector")
            .assertTextContains("""div[data-lyrics-container="true"]""", substring = true)
        // Without a target track, primary CTA says «Использовать блок».
        rule.onNodeWithTag("teach-autodetect-apply")
            .assertTouchTarget()
            .assertTextContains(str(R.string.teach_auto_detect_use_block))
    }

    @Test
    fun badSongListPageShowsClearRejectionAndFallsBackToManualInspector() {
        val songListHtml = """
            <html><head><title>Тихий Причал — Огни над рекой и другие песни</title></head><body>
            <div class="song-catalog">
              <a href="/song/1">Огни над рекой — текст песни</a><br>
              <a href="/song/2">Вечерний поезд — текст песни</a><br>
              <a href="/song/3">Дорога домой — текст песни</a><br>
              <a href="/song/4">Зимний берег — текст песни</a><br>
              <a href="/song/5">Свет маяка — текст песни</a><br>
              <a href="/song/6">Город за рекой — текст песни</a><br>
              <a href="/song/7">Последний трамвай — текст песни</a><br>
              <a href="/song/8">Тихий причал — текст песни</a>
            </div>
            </body></html>
        """.trimIndent()
        val detection = detectContentBlockForTeach(songListHtml, TargetContentType.LYRICS, "Огни над рекой", "Тихий Причал")
        assertEquals(ContentBlockDetection.Rejected(AutoDetectRejection.SONG_LIST_PAGE), detection)

        var manualSelected = 0
        var dismissed = 0

        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TeachAutoDetectPreviewSheet(
                    session = TeachAutoDetectSession(songListHtml, "catalog.example", TargetContentType.LYRICS, detection),
                    canSave = true,
                    isSaving = false,
                    bindingError = false,
                    targetLanguage = "ru",
                    onContentTypeSelected = {},
                    onTargetLanguageSelected = {},
                    onApplyAndSave = {},
                    onEditSelection = {},
                    onSelectManually = { manualSelected++ },
                    onDismiss = { dismissed++ }
                )
            }
        }

        rule.onAllNodesWithTag("teach-autodetect-apply").assertCountEquals(0)
        rule.onNodeWithTag("teach-autodetect-rejection")
            .assertTextContains(str(R.string.teach_auto_detect_reject_song_list))
        rule.onNodeWithTag("teach-autodetect-manual")
            .assertTouchTarget()
            .assertTextContains(str(R.string.teach_auto_detect_pick_manual))
            .performClick()
        assertEquals(1, manualSelected)
        assertEquals(0, dismissed)
    }

    @Test
    @Config(qualifiers = "en-w360dp-h780dp-xhdpi", fontScale = 2.0f)
    fun englishLocaleAt200PercentFontKeepsAutoDetectActionsAccessibleAndCoversAllRejections() {
        // Every AutoDetectRejection must map to a distinct, non-blank localized explanation.
        val resolvedMessages = AutoDetectRejection.entries.map { reason ->
            str(autoDetectRejectionStringRes(reason)).trim()
        }
        assertTrue("All rejection strings must be non-blank", resolvedMessages.all { it.isNotEmpty() })
        assertEquals(
            "Every rejection reason should have a distinct message",
            AutoDetectRejection.entries.size,
            resolvedMessages.toSet().size
        )

        val html = fixture("amdm/song.html")
        val detected = detectContentBlockForTeach(html, TargetContentType.CHORDS, "Огни над рекой", "Тихий Причал")
        assertTrue(detected is ContentBlockDetection.Detected)

        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TeachAutoDetectPreviewSheet(
                    session = TeachAutoDetectSession(html, "amdm.ru", TargetContentType.CHORDS, detected),
                    canSave = true,
                    isSaving = false,
                    bindingError = false,
                    targetLanguage = "en",
                    onContentTypeSelected = {},
                    onTargetLanguageSelected = {},
                    onApplyAndSave = {},
                    onEditSelection = {},
                    onSelectManually = {},
                    onDismiss = {}
                )
            }
        }

        rule.onNodeWithTag("teach-autodetect-edit")
            .assertTouchTarget()
            .assertTextContains("Edit selection")
        rule.onNodeWithTag("teach-autodetect-apply")
            .assertTouchTarget()
            .assertTextContains("Save for this song")
    }
}
