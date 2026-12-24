package com.lirix.app.ui.wrapped

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.analytics.AchievementCatalog
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.SoundAchievements
import com.lirix.app.storage.AchievementEntity
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LirixTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Итоги» keep the 42 achievements as one line of the footer. The sheet behind it holds the ledger
 * (what is closest, the strongest category, saved lyrics) and the full catalogue with categories,
 * progress and the sound-data note.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class WrappedCompactScreenUiTest {
    @get:Rule val rule = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun str(id: Int, vararg args: Any): String = context.getString(id, *args)
    private val still = WrappedStoryMotion(animate = false, autoAdvance = false, accessibleControls = false)
    private var previousLanguage = InterfaceLanguage.EN

    @Before fun russian() { previousLanguage = LirixStrings.currentLanguage; LirixStrings.currentLanguage = InterfaceLanguage.RU }
    @After fun restore() { LirixStrings.currentLanguage = previousLanguage }

    /**
     * The real 42-entry catalogue (26 base + 16 sound). Five unlocked: two listening, one
     * discovery, both first lyrics ones; «На волне» stands at 2 of 3, «Картотека» at 5 of 25.
     */
    private fun catalogue(): List<AchievementEntity> = (AchievementCatalog.defaults() + SoundAchievements.definitions()).map { a ->
        when (a.id) {
            "FIRST_TRACK", "SHORT_SESSION", "DISCOVERY_5", "LYRICS_NOVICE", "CHORD_STRUMMER" -> a.copy(isUnlocked = true, currentProgress = a.maxProgress)
            "STREAK_3" -> a.copy(currentProgress = 2)
            "SOUND_CARD_INDEX" -> a.copy(currentProgress = 5)
            else -> a
        }
    }

    private fun state(metadataEnabled: Boolean = true): WrappedScreenState {
        val all = catalogue()
        return WrappedScreenState(AnalyticsTimeframe.MONTH, WrappedFixtures.rich(), WrappedFixtures.readySound(), metadataEnabled,
            achievementGroups(all), unlockedAchievements = all.count { it.isUnlocked }, totalAchievements = all.size)
    }

    private fun heading(text: String) = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading) and hasText(text))
    private fun openSheet() = rule.onNodeWithTag("wrapped-achievements-open").performScrollTo().performClick()

    @Test fun achievementsAreOneLineInsteadOfFortyTwoRows() {
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) { WrappedScreenContent(state(), {}, {}, reveal = { 1f }, motion = still) }
        }
        assertEquals(42, catalogue().size)
        // Not a single catalogue row and no ledger live on the main screen.
        catalogue().forEach { rule.onNodeWithTag("achievement-${it.id}").assertDoesNotExist() }
        rule.onNodeWithTag("wrapped-achievements-closest").assertDoesNotExist()
        rule.onNodeWithTag("wrapped-achievements-open").assertHeightIsAtLeast(48.dp)
            .assert(hasText("Достижения · 5 из 42")).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button))
        openSheet()
        rule.onNodeWithTag("wrapped-achievements-closest").assert(hasContentDescription("Ближе всего: На волне, 2 из 3"))
        rule.onNodeWithTag("wrapped-achievements-best").assert(hasContentDescription("Лучший раздел: Тексты, 2 из 4"))
    }

    @Test fun theSheetHoldsTheWholeCatalogueByCategoryWithProgressAndTheSoundNote() {
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                WrappedScreenContent(state(metadataEnabled = false), {}, {}, reveal = { 1f }, motion = still)
            }
        }
        openSheet()
        rule.onNodeWithTag("wrapped-achievements-sheet").assertExists()
        heading("Открыто 5 из 42").assertExists()
        rule.onNodeWithTag("wrapped-achievements-sound-hint").assert(hasText(str(R.string.achievement_sound_needs_data)))
        listOf("ПРОСЛУШИВАНИЕ · 2 ИЗ 10", "ОТКРЫТИЯ · 1 ИЗ 6", "ЗВУЧАНИЕ · 0 ИЗ 16", "ТЕКСТЫ · 2 ИЗ 4", "ОСОБЫЕ · 0 ИЗ 6").forEach {
            heading(it).performScrollTo().assertExists()
        }
        // Every one of the 42 achievements is still there, each read as one phrase.
        catalogue().forEach { rule.onNodeWithTag("achievement-${it.id}").assertExists() }
        rule.onNodeWithTag("achievement-STREAK_3").performScrollTo()
            .assert(hasText("На волне")).assert(hasText("2 / 3")).assert(hasContentDescription("Заблокировано"))
        rule.onNodeWithTag("achievement-FIRST_TRACK").performScrollTo().assert(hasContentDescription("Выполнено"))
        rule.onNodeWithTag("wrapped-achievements-close").assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithTag("wrapped-achievements-sheet").assertDoesNotExist()
    }

    @Test fun profileAndFactsCardsAreAbsentWhileSavedLyricsStayInTheSheet() {
        rule.setContent {
            LirixTheme(AppThemeType.YANDEX_MUSIC) {
                WrappedScreenContent(state(), {}, {}, reveal = { 1f }, motion = still)
            }
        }
        // Neither the old profile card nor the header avatar nor the facts card appear on «Итоги».
        rule.onNodeWithTag("profile-avatar").assertDoesNotExist()
        rule.onNodeWithTag("profile-card").assertDoesNotExist()
        rule.onNodeWithText(str(R.string.profile_title)).assertDoesNotExist()
        rule.onNodeWithText("Уникальных треков").assertDoesNotExist()
        // The one fact no other block shows: 42 tracks × 25 % with lyrics ≈ 11.
        rule.onNodeWithTag("wrapped-lyrics-coverage").assertDoesNotExist()
        openSheet()
        rule.onNodeWithContentDescription("С сохранённым текстом: 11 из 42").assertExists()
    }

    @Config(qualifiers = "en-w360dp-h780dp-xhdpi")
    @Test fun summaryAndSheetReadInEnglish() {
        LirixStrings.currentLanguage = InterfaceLanguage.EN
        rule.setContent {
            LirixTheme(AppThemeType.SPOTIFY_MOOD) { WrappedScreenContent(state(), {}, {}, reveal = { 1f }, motion = still) }
        }
        rule.onNodeWithTag("wrapped-achievements-open").assert(hasText("Achievements · 5 of 42"))
        openSheet()
        rule.onNodeWithTag("wrapped-achievements-closest").assert(hasContentDescription("Closest: On a roll, 2 of 3"))
        rule.onNodeWithTag("wrapped-achievements-best").assert(hasContentDescription("Best category: Lyrics, 2 of 4"))
        heading("5 of 42 unlocked").assertExists()
        heading("LYRICS · 2 OF 4").performScrollTo().assertExists()
        rule.onNodeWithText("Close").assertHeightIsAtLeast(48.dp)
    }
}
