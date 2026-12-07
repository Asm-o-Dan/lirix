package com.lirix.app.ui.wrapped

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.analytics.WrappedStatsEngine
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LirixTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// A typical phone window; Robolectric's default 320×470 px hides most of a story.
@Config(sdk = [33], qualifiers = "w360dp-h780dp-xhdpi")
class WrappedStoryUiTest {
    @get:Rule val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun str(id: Int, vararg args: Any): String = context.getString(id, *args)

    private val still = WrappedStoryMotion(animate = false, autoAdvance = false, accessibleControls = false)
    private val period = "Past 30 days"

    private fun story(stats: WrappedStats = WrappedFixtures.rich(), sound: SoundSummary? = WrappedFixtures.readySound(), metadataEnabled: Boolean = true) =
        WrappedStoryContent.of(AnalyticsTimeframe.MONTH, period, stats, sound, metadataEnabled)!!

    private fun screenState(stats: WrappedStats?, timeframe: AnalyticsTimeframe = AnalyticsTimeframe.MONTH, sound: SoundSummary? = null) =
        WrappedScreenState(timeframe, stats, sound, metadataEnabled = true, achievementGroups = emptyMap(), unlockedAchievements = 0, totalAchievements = 1)

    private fun status() = rule.onNodeWithTag("wrapped-story-status")
    private fun surface() = rule.onNodeWithTag("wrapped-story-surface")
    private fun tapNext() = surface().performTouchInput { click(Offset(width * 0.9f, height * 0.5f)) }
    private fun tapPrevious() = surface().performTouchInput { click(Offset(width * 0.1f, height * 0.5f)) }
    private fun assertSlide(slide: WrappedStorySlide) = rule.onNodeWithTag("wrapped-story-slide-${slide.name}").assertExists()
    private fun segmentFill(index: Int, fill: Float) = rule.onNodeWithTag("wrapped-story-segment-$index")
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(fill, 0f..1f)))

    // ---- Screen ----------------------------------------------------------------------------

    @Test fun heroButtonOpensTheStoriesWithTheRealPeriodFigures() {
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                WrappedScreenContent(screenState(WrappedFixtures.rich(), sound = WrappedFixtures.readySound()), {}, {}, reveal = { 1f }, profile = {}, motion = still)
            }
        }
        rule.onNodeWithTag("wrapped-hero-minutes").assertContentDescriptionContains("510", substring = true)
        rule.onNodeWithTag("wrapped-story-deck").assertDoesNotExist()

        rule.onNodeWithText(str(R.string.wrapped_stories_play)).assertHeightIsAtLeast(48.dp).performClick()

        rule.onNodeWithTag("wrapped-story-deck").assertIsDisplayed()
        assertSlide(WrappedStorySlide.HERO)
        status().assertTextEquals(str(R.string.wrapped_story_step, 1, 6))
        rule.onNodeWithTag("wrapped-story-minutes").assertContentDescriptionContains("510", substring = true)
        rule.onNodeWithText(str(R.string.wrapped_stat_tracks, 42)).assertExists()
        rule.onNodeWithText(str(R.string.wrapped_stat_artists, 17)).assertExists()
        rule.onNodeWithText(str(R.string.wrapped_archetype_casual)).assertExists()
    }

    @Test fun emptyPeriodExplainsItselfAndOffersNoStories() {
        val empty = WrappedStatsEngine.calculateStats(emptyList(), emptyList(), AnalyticsTimeframe.TODAY, 1_780_000_000_000L)
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                WrappedScreenContent(screenState(empty, AnalyticsTimeframe.TODAY), {}, {}, reveal = { 1f }, profile = {}, motion = still)
            }
        }
        rule.onNodeWithText(str(R.string.wrapped_empty_stats)).assertIsDisplayed()
        rule.onNodeWithTag("wrapped-hero").assertDoesNotExist()
        rule.onNodeWithTag("wrapped-play-stories").assertDoesNotExist()
        rule.onNodeWithTag("wrapped-rhythm-card").assertDoesNotExist()
    }

    @Test fun whileCalculatingTheScreenSaysSoAndExportIsDisabled() {
        var shared = 0
        rule.setContent {
            LirixTheme(AppThemeType.PASTEL_SERENITY) {
                WrappedScreenContent(screenState(null), {}, { shared++ }, reveal = { 0f }, profile = {}, motion = still)
            }
        }
        rule.onNodeWithText(str(R.string.wrapped_gathering_stats)).assertIsDisplayed()
        rule.onNodeWithTag("wrapped-play-stories").assertDoesNotExist()
        rule.onNodeWithTag("wrapped-share").assertIsNotEnabled()
        assertEquals(0, shared)
    }

    @Test fun periodSegmentsAreTabsThatSwitchThePeriod() {
        var selected by mutableStateOf(AnalyticsTimeframe.MONTH)
        val requested = mutableListOf<AnalyticsTimeframe>()
        rule.setContent {
            LirixTheme(AppThemeType.YANDEX_MUSIC) {
                WrappedScreenContent(screenState(WrappedFixtures.rich(), selected), { requested += it; selected = it }, {},
                    reveal = { 1f }, profile = {}, motion = still)
            }
        }
        rule.onNodeWithTag("wrapped-period-MONTH").assertIsSelected()
        rule.onNodeWithTag("wrapped-period-TODAY").assertIsNotSelected().assertHeightIsAtLeast(48.dp)
            .assertContentDescriptionContains(str(R.string.wrapped_period_today))

        rule.onNodeWithTag("wrapped-period-WEEK").performClick()
        rule.onNodeWithTag("wrapped-period-WEEK").assertIsSelected()
        rule.onNodeWithTag("wrapped-period-MONTH").assertIsNotSelected()
        // Re-selecting the current period does not recalculate.
        rule.onNodeWithTag("wrapped-period-WEEK").performClick()
        assertEquals(listOf(AnalyticsTimeframe.WEEK), requested)
        rule.onNodeWithText(str(R.string.wrapped_period_week)).assertExists() // Banner names the full period.
    }

    @Test fun finaleShareClosesTheDeckAndOpensExportExactlyOnce() {
        var shareRequests = 0
        rule.setContent {
            LirixTheme(AppThemeType.SPOTIFY_MOOD) {
                WrappedScreenContent(screenState(WrappedFixtures.rich(), sound = WrappedFixtures.readySound()), {}, { shareRequests++ },
                    reveal = { 1f }, profile = {}, motion = still)
            }
        }
        rule.onNodeWithTag("wrapped-play-stories").performClick()
        repeat(5) { tapNext() }
        assertSlide(WrappedStorySlide.FINALE)
        status().assertTextEquals(str(R.string.wrapped_story_step, 6, 6))
        rule.onNodeWithTag("wrapped-story-poster").assertContentDescriptionContains(period, substring = true)

        rule.onNodeWithText(str(R.string.wrapped_share_stories_cta)).performScrollTo().assertHeightIsAtLeast(48.dp).performClick()

        rule.onNodeWithTag("wrapped-story-deck").assertDoesNotExist()
        assertEquals(1, shareRequests)
    }

    // ---- Deck: navigation and gestures ------------------------------------------------------

    @Test fun tapZonesMoveBetweenSlidesWithinBounds() {
        rule.setContent { LirixTheme(AppThemeType.GRAPHITE_CHALK) { WrappedStoryDeck(story(), {}, {}, motion = still) } }
        assertSlide(WrappedStorySlide.HERO)
        tapPrevious() // Already first: stays.
        assertSlide(WrappedStorySlide.HERO)

        tapNext()
        assertSlide(WrappedStorySlide.TOP_TRACK)
        status().assertTextEquals(str(R.string.wrapped_story_step, 2, 6))
        segmentFill(0, 1f); segmentFill(1, 1f); segmentFill(2, 0f)

        tapPrevious()
        assertSlide(WrappedStorySlide.HERO)
        segmentFill(1, 0f)

        repeat(8) { tapNext() } // More taps than slides: stops at the finale.
        assertSlide(WrappedStorySlide.FINALE)
        status().assertTextEquals(str(R.string.wrapped_story_step, 6, 6))
    }

    @Test fun swipesNavigateAndHoldingPausesWithoutNavigating() {
        rule.setContent { LirixTheme(AppThemeType.OBSIDIAN_PULSE) { WrappedStoryDeck(story(), {}, {}, motion = still) } }
        surface().performTouchInput { swipeLeft() }
        assertSlide(WrappedStorySlide.TOP_TRACK)
        surface().performTouchInput { swipeRight() }
        assertSlide(WrappedStorySlide.HERO)

        surface().performTouchInput { down(Offset(width * 0.9f, height * 0.5f)) }
        status().assertTextEquals(str(R.string.wrapped_story_paused))
        surface().performTouchInput { advanceEventTime(600); up() }
        // A hold on the "next" side is a pause, not a tap.
        assertSlide(WrappedStorySlide.HERO)
        status().assertTextEquals(str(R.string.wrapped_story_step, 1, 6))

        surface().performTouchInput { longClick(Offset(width * 0.9f, height * 0.5f)) }
        assertSlide(WrappedStorySlide.HERO)
    }

    @Test fun closeButtonIsALabelledTouchTarget() {
        var closed = 0
        rule.setContent { LirixTheme(AppThemeType.PAPER_INK) { WrappedStoryDeck(story(), { closed++ }, {}, motion = still) } }
        rule.onNodeWithContentDescription(str(R.string.wrapped_story_close_cd))
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, closed)
        assertSlide(WrappedStorySlide.HERO) // The close tap was not also read as a slide tap.
    }

    @Test fun timerAdvancesLinearlyPausesOnRequestAndStopsAtTheFinale() {
        rule.mainClock.autoAdvance = false
        var closed = 0
        val timed = WrappedStoryMotion(animate = false, autoAdvance = true, accessibleControls = false)
        rule.setContent { LirixTheme(AppThemeType.SPOTIFY_MOOD) { WrappedStoryDeck(story(), { closed++ }, {}, motion = timed, slideDurationMs = 2_000) } }
        rule.mainClock.advanceTimeBy(1_000)
        assertSlide(WrappedStorySlide.HERO)
        val half = rule.onNodeWithTag("wrapped-story-segment-0").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
        assertTrue("half-way fill was $half", half in 0.4f..0.6f)

        rule.onNodeWithContentDescription(str(R.string.wrapped_story_pause_cd)).assertHeightIsAtLeast(48.dp).performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(10_000)
        assertSlide(WrappedStorySlide.HERO)
        status().assertTextEquals(str(R.string.wrapped_story_paused))

        rule.onNodeWithContentDescription(str(R.string.wrapped_story_resume_cd)).performClick()
        rule.mainClock.advanceTimeBy(1_300)
        assertSlide(WrappedStorySlide.TOP_TRACK)

        rule.mainClock.advanceTimeBy(30_000)
        assertSlide(WrappedStorySlide.FINALE)
        segmentFill(5, 1f)
        assertEquals(0, closed) // The deck waits on the finale for the share button.
    }

    @Test fun reducedMotionSettingStopsTheTimerAndHidesPause() {
        val resolver = context.contentResolver
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        val previous = Settings.Global.getString(resolver, key)
        try {
            Settings.Global.putFloat(resolver, key, 0f)
            rule.mainClock.autoAdvance = false
            rule.setContent { LirixTheme(AppThemeType.PASTEL_SERENITY) { WrappedStoryDeck(story(), {}, {}) } }
            rule.mainClock.advanceTimeBy(30_000)
            assertSlide(WrappedStorySlide.HERO)
            rule.onNodeWithTag("wrapped-story-pause").assertDoesNotExist()
            segmentFill(0, 1f) // Current position is shown, not a running bar.
            rule.mainClock.autoAdvance = true
            tapNext()
            assertSlide(WrappedStorySlide.TOP_TRACK)
        } finally {
            Settings.Global.putString(resolver, key, previous)
        }
    }

    @Test fun screenReaderControlsAndActionsNavigate() {
        val controls = WrappedStoryMotion(animate = false, autoAdvance = false, accessibleControls = true)
        rule.setContent { LirixTheme(AppThemeType.YANDEX_MUSIC) { WrappedStoryDeck(story(), {}, {}, motion = controls) } }
        rule.onNodeWithContentDescription(str(R.string.wrapped_story_previous)).assertIsNotEnabled()
        rule.onNodeWithContentDescription(str(R.string.wrapped_story_next)).assertIsEnabled().assertHeightIsAtLeast(48.dp).performClick()
        assertSlide(WrappedStorySlide.TOP_TRACK)

        val actions = surface().fetchSemanticsNode().config[SemanticsActions.CustomActions]
        rule.runOnIdle { actions.first { it.label == str(R.string.wrapped_story_next) }.action() }
        assertSlide(WrappedStorySlide.LEADERBOARD)
        rule.runOnIdle { actions.first { it.label == str(R.string.wrapped_story_previous) }.action() }
        assertSlide(WrappedStorySlide.TOP_TRACK)
    }

    // ---- Deck: honest content -------------------------------------------------------------

    @Test fun topTrackSlideShowsOnlyMeasuredFacts() {
        rule.setContent { LirixTheme(AppThemeType.OBSIDIAN_PULSE) { WrappedStoryDeck(story(), {}, {}, motion = still) } }
        tapNext()
        rule.onNodeWithText("Glass Harbour").assertExists()
        rule.onNodeWithText(str(R.string.wrapped_stat_plays, 12)).assertExists()
        // 102 of 510 minutes.
        rule.onNodeWithText(str(R.string.wrapped_listening_share, 20)).assertExists()
        rule.onNodeWithText(str(R.string.wrapped_obsession_badge, 12)).assertExists()
        // No cover file: the monogram stands in, described with the title.
        rule.onNodeWithContentDescription(str(R.string.wrapped_artwork_cd, "Glass Harbour")).assertExists()
    }

    @Test fun rhythmSlideNamesTheDominantSlotAndBusiestDay() {
        rule.setContent { LirixTheme(AppThemeType.GRAPHITE_CHALK) { WrappedStoryDeck(story(), {}, {}, motion = still) } }
        repeat(3) { tapNext() }
        assertSlide(WrappedStorySlide.RHYTHM)
        rule.onNodeWithText(str(R.string.wrapped_rhythm_peak_slot, str(R.string.wrapped_slot_evening))).assertExists()
        rule.onNodeWithTag("wrapped-rhythm-dial").assertContentDescriptionContains(str(R.string.wrapped_rhythm_slot_cd, str(R.string.wrapped_slot_evening), 40), substring = true)
        rule.onNodeWithText(str(R.string.wrapped_rhythm_peak_day, "Saturday")).assertExists()
        rule.onNodeWithText(str(R.string.wrapped_rhythm_basis_time)).assertExists()
    }

    @Test fun soundSlideExplainsDisabledDataInsteadOfInventingGenres() {
        val sparse = story(sound = SoundSummary(tracksListened = 8), metadataEnabled = false)
        rule.setContent { LirixTheme(AppThemeType.PAPER_INK) { WrappedStoryDeck(sparse, {}, {}, motion = still) } }
        repeat(4) { tapNext() }
        assertSlide(WrappedStorySlide.SOUND)
        rule.onNodeWithTag("wrapped-story-sound-note").assertTextEquals(str(R.string.wrapped_sound_disabled))
        rule.onNodeWithText(str(R.string.wrapped_genres_title)).assertDoesNotExist()
    }

    @Test fun soundSlideShowsTheSummaryWhenReady() {
        rule.setContent { LirixTheme(AppThemeType.SPOTIFY_MOOD) { WrappedStoryDeck(story(), {}, {}, motion = still) } }
        repeat(4) { tapNext() }
        assertSlide(WrappedStorySlide.SOUND)
        rule.onNodeWithText("Synth-pop ${str(R.string.wrapped_percent, 46)}").assertExists()
        rule.onNodeWithText("${str(R.string.wrapped_sound_tempo)}: ${str(R.string.wrapped_sound_tempo_value, 118)}").assertExists()
        rule.onNodeWithText(str(R.string.wrapped_sound_note, 11, 14)).assertExists()
        rule.onNodeWithTag("wrapped-story-sound-note").assertDoesNotExist()
    }

    @Test fun everyThemeRendersTheHeroAndFinale() {
        var theme by mutableStateOf(AppThemeType.entries.first())
        rule.setContent { LirixTheme(theme) { WrappedStoryDeck(story(), {}, {}, motion = still) } }
        for (type in AppThemeType.entries) {
            theme = type
            rule.waitForIdle()
            rule.onNodeWithTag("wrapped-story-archetype").assertExists()
        }
        repeat(5) { tapNext() }
        for (type in AppThemeType.entries) {
            theme = type
            rule.waitForIdle()
            rule.onNodeWithTag("wrapped-story-share").assertExists()
        }
    }
}
