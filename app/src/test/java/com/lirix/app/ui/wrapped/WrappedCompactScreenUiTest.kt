package com.lirix.app.ui.wrapped

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.analytics.AchievementCatalog
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.SoundAchievements
import com.lirix.app.storage.AchievementEntity
import com.lirix.app.ui.ProfileAvatarButton
import com.lirix.app.ui.ProfileAvatarStore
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
 * «Итоги» after the declutter: the avatar sits in the sticky header, the profile and facts cards
 * no longer repeat the banner and «Звучание», and the 42 achievements are a compact summary
 * whose full catalogue (categories, progress, the sound-data note) opens in an editorial sheet.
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
    private fun list() = rule.onNodeWithTag("wrapped-screen")

    @Test fun achievementsAreACompactSummaryInsteadOfFortyTwoRows() {
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) { WrappedScreenContent(state(), {}, {}, reveal = { 1f }, profile = {}, motion = still) }
        }
        assertEquals(42, catalogue().size)
        list().performScrollToNode(hasTestTag("wrapped-achievements"))
        heading("ДОСТИЖЕНИЯ").assertExists()
        rule.onNodeWithTag("wrapped-achievements-figure").assert(hasContentDescription("Достижения: открыто 5 из 42"))
        rule.onNodeWithTag("wrapped-achievements-closest").assert(hasContentDescription("Ближе всего: На волне, 2 из 3"))
        rule.onNodeWithTag("wrapped-achievements-best").assert(hasContentDescription("Лучший раздел: Тексты, 2 из 4"))
        // Not a single catalogue row lives on the main screen.
        catalogue().forEach { rule.onNodeWithTag("achievement-${it.id}").assertDoesNotExist() }
        rule.onNodeWithTag("wrapped-achievements-open").assertHeightIsAtLeast(48.dp)
            .assert(hasText("Все достижения")).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button))
    }

    @Test fun theSheetHoldsTheWholeCatalogueByCategoryWithProgressAndTheSoundNote() {
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                WrappedScreenContent(state(metadataEnabled = false), {}, {}, reveal = { 1f }, profile = {}, motion = still)
            }
        }
        list().performScrollToNode(hasTestTag("wrapped-achievements"))
        rule.onNodeWithTag("wrapped-achievements-open").performClick()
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

    @Test fun avatarLivesInTheHeaderAndOpensTheEditorWithoutRepeatingStats() {
        rule.setContent {
            LirixTheme(AppThemeType.YANDEX_MUSIC) {
                WrappedScreenContent(state(), {}, {}, reveal = { 1f }, profile = { ProfileAvatarButton(emptyList(), emptyList()) }, motion = still)
            }
        }
        val avatar = rule.onNodeWithTag("profile-avatar")
        avatar.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).assert(hasContentDescription(str(R.string.profile_avatar_change)))
        // The old profile card with its genre summary and the facts card are gone.
        rule.onNodeWithTag("profile-card").assertDoesNotExist()
        rule.onNodeWithText(str(R.string.profile_title)).assertDoesNotExist()
        rule.onNodeWithText("Уникальных треков").assertDoesNotExist()
        // The one fact no other block shows: 42 tracks × 25 % with lyrics ≈ 11.
        list().performScrollToNode(hasTestTag("wrapped-lyrics-coverage"))
        rule.onNodeWithContentDescription("С сохранённым текстом: 11 из 42").assertExists()

        avatar.performClick()
        rule.onNodeWithTag("profile-avatar-sheet").assertExists()
        heading(str(R.string.profile_avatar_title)).assertExists()
        rule.onNodeWithTag("avatar-from-stats").performScrollTo().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("avatar-palette-3").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithTag("avatar-done").assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithTag("profile-avatar-sheet").assertDoesNotExist()
        assertEquals(3, ProfileAvatarStore.of(context).avatar.value.palette)
    }

    @Config(qualifiers = "en-w360dp-h780dp-xhdpi")
    @Test fun summaryAndSheetReadInEnglish() {
        LirixStrings.currentLanguage = InterfaceLanguage.EN
        rule.setContent {
            LirixTheme(AppThemeType.SPOTIFY_MOOD) { WrappedScreenContent(state(), {}, {}, reveal = { 1f }, profile = {}, motion = still) }
        }
        list().performScrollToNode(hasTestTag("wrapped-achievements"))
        heading("ACHIEVEMENTS").assertExists()
        rule.onNodeWithTag("wrapped-achievements-figure").assert(hasContentDescription("Achievements: 5 of 42 unlocked"))
        rule.onNodeWithTag("wrapped-achievements-closest").assert(hasContentDescription("Closest: On a roll, 2 of 3"))
        rule.onNodeWithTag("wrapped-achievements-best").assert(hasContentDescription("Best category: Lyrics, 2 of 4"))
        rule.onNodeWithText("All achievements").performClick()
        heading("5 of 42 unlocked").assertExists()
        heading("LYRICS · 2 OF 4").performScrollTo().assertExists()
        rule.onNodeWithText("Close").assertHeightIsAtLeast(48.dp)
    }
}
