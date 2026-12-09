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
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LirixTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ROADMAP A4 (Teach Mode staged bottom dock): one primary command per stage
 * («Выберите фрагмент» -> «Сохранить для песни» -> «Проверить сайт»), with
 * «Сузить / Расширить / Убрать лишнее / Сброс» tucked inside the collapsible
 * «Изменить выделение» panel, and preview in a separate EditorialSheet.
 * Physical-device WebView verification: NOT RUN in this JVM/Robolectric suite.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class TeachStageDockUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun str(id: Int, vararg args: Any): String = rule.activity.getString(id, *args)
    private fun SemanticsNodeInteraction.assertTouchTarget() = assertHeightIsAtLeast(48.dp)

    private fun dockState(
        isInspectorMode: Boolean = false,
        hasValidSelection: Boolean = false,
        hasSavedBinding: Boolean = false,
        hasTargetTrack: Boolean = true,
        canNarrow: Boolean = true,
        strippedBlocksCount: Int = 0,
        bindingError: Boolean = false
    ) = TeachDockState(
        isInspectorMode = isInspectorMode,
        hasValidSelection = hasValidSelection,
        hasSavedBinding = hasSavedBinding,
        hasTargetTrack = hasTargetTrack,
        trackTitle = "Звезда по имени Солнце",
        domain = "lyrics.example.org",
        selectedLinesCount = 14,
        strippedBlocksCount = strippedBlocksCount,
        canNarrow = canNarrow,
        contentType = TargetContentType.LYRICS,
        isSavingBinding = false,
        bindingError = bindingError
    )

    @Test fun stageResolutionFollowsLinearSelectSaveCheckOrder() {
        assertEquals(TeachStage.SELECT, resolveTeachStage(hasSavedBinding = false, hasValidSelection = false))
        assertEquals(TeachStage.SAVE, resolveTeachStage(hasSavedBinding = false, hasValidSelection = true))
        assertEquals(TeachStage.CHECK_SITE, resolveTeachStage(hasSavedBinding = true, hasValidSelection = true))
        assertEquals(TeachStage.CHECK_SITE, resolveTeachStage(hasSavedBinding = true, hasValidSelection = false))
    }

    @Test fun stageOneShowsSingleSelectFragmentCommandAndSwitchesToPickingMode() {
        var inspector by mutableStateOf(false)
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TeachStageDock(
                    state = dockState(isInspectorMode = inspector),
                    onStartSelection = { inspector = true },
                    onStopSelection = { inspector = false },
                    onContentTypeSelected = {},
                    onNarrow = {},
                    onExpand = {},
                    onEnterStripMode = {},
                    onResetSelection = {},
                    onOpenPreview = {},
                    onSaveForTrack = {},
                    onCheckSite = {},
                    onFinishWithoutSiteCheck = {}
                )
            }
        }
        rule.onNodeWithTag("teach-primary-action")
            .assertIsDisplayed()
            .assertTouchTarget()
            .assertTextContains(str(R.string.teach_stage_select_cta))
            .performClick()

        rule.onNodeWithTag("teach-picking-banner").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.teach_stage_picking_hint)).assertIsDisplayed()
        rule.onNodeWithTag("teach-switch-browse").assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-primary-action").assertTextContains(str(R.string.teach_stage_select_cta))
    }

    @Test fun stageTwoKeepsToolsCollapsedUntilExpandedAndExposesNarrowExpandStripReset() {
        var canNarrow by mutableStateOf(true)
        var narrowCalls = 0
        var expandCalls = 0
        var stripCalls = 0
        var resetCalls = 0
        var previewCalls = 0
        var saveCalls = 0

        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                TeachStageDock(
                    state = dockState(hasValidSelection = true, canNarrow = canNarrow, strippedBlocksCount = 1),
                    onStartSelection = {},
                    onStopSelection = {},
                    onContentTypeSelected = {},
                    onNarrow = { narrowCalls++ },
                    onExpand = { expandCalls++ },
                    onEnterStripMode = { stripCalls++ },
                    onResetSelection = { resetCalls++ },
                    onOpenPreview = { previewCalls++ },
                    onSaveForTrack = { saveCalls++ },
                    onCheckSite = {},
                    onFinishWithoutSiteCheck = {}
                )
            }
        }

        // Primary command is «Сохранить для песни»; refinement tools stay collapsed initially.
        rule.onNodeWithTag("teach-primary-action")
            .assertIsDisplayed()
            .assertTouchTarget()
            .assertTextContains(str(R.string.teach_save_selection))
        rule.onAllNodesWithTag("teach-tool-narrow").assertCountEquals(0)
        rule.onAllNodesWithTag("teach-tool-expand").assertCountEquals(0)
        rule.onAllNodesWithTag("teach-tool-strip").assertCountEquals(0)

        // Expand «Изменить выделение».
        rule.onNodeWithTag("teach-selection-tools-toggle").assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-tool-narrow").assertIsDisplayed().assertIsEnabled().assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-tool-expand").assertIsDisplayed().assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-tool-strip").assertIsDisplayed().assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-strip-hint").assertIsDisplayed()
        assertEquals(1, narrowCalls)
        assertEquals(1, expandCalls)
        assertEquals(1, stripCalls)

        // Narrow disables when JS reports no deeper child history.
        canNarrow = false
        rule.onNodeWithTag("teach-tool-narrow").assertIsNotEnabled()

        // Preview and primary Save work independently.
        rule.onNodeWithTag("teach-preview-button").assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-primary-action").performClick()
        assertEquals(1, previewCalls)
        assertEquals(1, saveCalls)

        // Reset triggers callback and collapses panel.
        rule.onNodeWithTag("teach-tool-reset").assertTouchTarget().performClick()
        assertEquals(1, resetCalls)
    }

    @Test fun stageThreeOffersOptionalCheckSiteAndAllowsFinishingWithoutSiteCheck() {
        var checkCalls = 0
        var doneCalls = 0
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TeachStageDock(
                    state = dockState(hasSavedBinding = true),
                    onStartSelection = {},
                    onStopSelection = {},
                    onContentTypeSelected = {},
                    onNarrow = {},
                    onExpand = {},
                    onEnterStripMode = {},
                    onResetSelection = {},
                    onOpenPreview = {},
                    onSaveForTrack = {},
                    onCheckSite = { checkCalls++ },
                    onFinishWithoutSiteCheck = { doneCalls++ }
                )
            }
        }
        rule.onNodeWithTag("teach-check-summary").assertTextContains("lyrics.example.org", substring = true)
        rule.onNodeWithTag("teach-check-privacy").assertIsDisplayed()
        rule.onNodeWithTag("teach-done-without-rule").assertTouchTarget().performClick()
        assertEquals(1, doneCalls)
        assertEquals(0, checkCalls)

        rule.onNodeWithTag("teach-primary-action")
            .assertTouchTarget()
            .assertTextContains(str(R.string.teach_stage_check_cta))
            .performClick()
        assertEquals(1, checkCalls)
    }

    @Test fun previewSheetShowsSelectedLyricsAndAllowsSaveOrRetry() {
        var open by mutableStateOf(true)
        var error by mutableStateOf(false)
        var saves = 0
        var dismissed = 0
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                if (open) {
                    TeachSelectionPreviewSheet(
                        selectedText = "Белый снег, серый лёд\nНа растрескавшейся земле",
                        linesCount = 2,
                        canSave = true,
                        isSaving = false,
                        bindingError = error,
                        onSave = { saves++ },
                        onDismiss = { dismissed++; open = false }
                    )
                }
            }
        }
        rule.onNodeWithText("Белый снег, серый лёд", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("teach-preview-save").assertTouchTarget().assertTextContains(str(R.string.teach_save_selection)).performClick()
        assertEquals(1, saves)
        error = true
        rule.onNodeWithText(str(R.string.teach_bind_failed)).assertIsDisplayed()
        rule.onNodeWithTag("teach-preview-save").assertTextContains(str(R.string.lookup_retry))
        rule.onNodeWithTag("teach-preview-back").assertTouchTarget().performClick()
        assertEquals(1, dismissed)
        rule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "en-w360dp-h780dp-xhdpi", fontScale = 2.0f)
    fun englishLocaleAt200PercentFontKeepsAllStageCommandsAndTargetsAccessible() {
        var saved by mutableStateOf(false)
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TeachStageDock(
                    state = dockState(hasValidSelection = !saved, hasSavedBinding = saved),
                    onStartSelection = {},
                    onStopSelection = {},
                    onContentTypeSelected = {},
                    onNarrow = {},
                    onExpand = {},
                    onEnterStripMode = {},
                    onResetSelection = {},
                    onOpenPreview = {},
                    onSaveForTrack = { saved = true },
                    onCheckSite = {},
                    onFinishWithoutSiteCheck = {}
                )
            }
        }
        rule.onNodeWithTag("teach-primary-action").assertTouchTarget().assertTextContains("Save for this song")
        rule.onNodeWithTag("teach-selection-tools-toggle").assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-tool-narrow").assertTouchTarget().assertTextContains("Narrow")
        rule.onNodeWithTag("teach-tool-expand").assertTouchTarget().assertTextContains("Expand")
        rule.onNodeWithTag("teach-tool-strip").assertTouchTarget().assertTextContains("Remove clutter")
        rule.onNodeWithTag("teach-primary-action").performClick()
        rule.onNodeWithTag("teach-primary-action").assertTouchTarget().assertTextContains("Check site")
        rule.onNodeWithTag("teach-done-without-rule").assertTouchTarget().assertTextContains("Done")
    }

    @Test fun translationTypeShowsLanguagePickerPreviewMetaAndOptionalNextTimeSiteCheck() {
        var type by mutableStateOf(TargetContentType.LYRICS)
        var lang by mutableStateOf("ru")
        var saved by mutableStateOf(false)
        var previewOpen by mutableStateOf(false)
        var checkCalls = 0

        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TeachStageDock(
                    state = dockState(
                        hasValidSelection = !saved,
                        hasSavedBinding = saved
                    ).copy(contentType = type, targetLanguage = lang),
                    onStartSelection = {},
                    onStopSelection = {},
                    onContentTypeSelected = { type = it },
                    onTargetLanguageSelected = { lang = it },
                    onNarrow = {},
                    onExpand = {},
                    onEnterStripMode = {},
                    onResetSelection = {},
                    onOpenPreview = { previewOpen = true },
                    onSaveForTrack = { saved = true },
                    onCheckSite = { checkCalls++ },
                    onFinishWithoutSiteCheck = {}
                )
                if (previewOpen) {
                    TeachSelectionPreviewSheet(
                        selectedText = "White snow, grey ice\nOn the cracked earth",
                        linesCount = 2,
                        canSave = true,
                        isSaving = false,
                        bindingError = false,
                        onSave = { previewOpen = false; saved = true },
                        onDismiss = { previewOpen = false },
                        translationLanguage = lang,
                        sourceDomain = "lyricstranslate.com"
                    )
                }
            }
        }

        // Language chips hidden until «Перевод» is selected.
        rule.onAllNodesWithTag("teach-translation-languages").assertCountEquals(0)
        rule.onNodeWithTag("teach-type-translation").assertTouchTarget().performClick()
        rule.onNodeWithTag("teach-translation-languages").assertIsDisplayed()
        rule.onNodeWithTag("teach-lang-en").assertTouchTarget().performClick()
        assertEquals("en", lang)

        // Preview shows language and source domain before saving.
        rule.onNodeWithTag("teach-preview-button").performClick()
        rule.onNodeWithText("English · lyricstranslate.com", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("teach-preview-save").assertTouchTarget().performClick()

        // Stage 3 shows translation-specific next-time site check prompt.
        rule.onNodeWithTag("teach-check-summary")
            .assertTextContains("English", substring = true)
            .assertTextContains("lyrics.example.org", substring = true)
        rule.onNodeWithTag("teach-primary-action").assertTouchTarget().performClick()
        assertEquals(1, checkCalls)
    }
}
