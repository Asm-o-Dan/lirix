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
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.SoundTrait
import com.lirix.app.analytics.TopArtistItem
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
    /** Node inside the open story deck (the screen behind it shows some of the same facts). */
    private fun inDeck(matcher: SemanticsMatcher) = rule.onNode(matcher and hasAnyAncestor(hasTestTag("wrapped-story-deck")))
    private fun heading(text: String) = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading) and hasText(text, substring = true))
    private fun segmentFill(index: Int, fill: Float) = rule.onNodeWithTag("wrapped-story-segment-$index")
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(fill, 0f..1f)))

    // ---- Screen ----------------------------------------------------------------------------

    @Test fun heroButtonOpensTheStoriesWithTheRealPeriodFigures() {
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                WrappedScreenContent(screenState(WrappedFixtures.rich(), sound = WrappedFixtures.readySound()), {}, {}, reveal = { 1f }, motion = still)
            }
        }
        rule.onNodeWithTag("wrapped-hero-minutes").assertContentDescriptionContains(str(R.string.wrapped_duration_hm, 8, 30), substring = true)
        rule.onNodeWithTag("wrapped-story-deck").assertDoesNotExist()

        rule.onNodeWithText(str(R.string.wrapped_stories_count, 6)).assertExists()
        rule.onNodeWithTag("wrapped-play-stories").assertHeightIsAtLeast(48.dp).performClick()

        rule.onNodeWithTag("wrapped-story-deck").assertIsDisplayed()
        assertSlide(WrappedStorySlide.HERO)
        status().assertTextEquals(str(R.string.wrapped_story_step, 1, 6))
        rule.onNodeWithTag("wrapped-story-minutes").assertContentDescriptionContains("510", substring = true)
        // Metric lockups are read as whole phrases, not as a bare figure and a label.
        rule.onNodeWithContentDescription(str(R.string.wrapped_stat_tracks, 42)).assertExists()
        rule.onNodeWithContentDescription(str(R.string.wrapped_stat_artists, 17)).assertExists()
        inDeck(hasText(str(R.string.wrapped_archetype_casual))).assertExists()
        rule.onNodeWithTag("wrapped-story-archetype").assertExists()
    }

    @Test fun screenShowsTheTotalThreeMainTracksAndTheDay() {
        val opened = mutableListOf<String>()
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                WrappedScreenContent(screenState(WrappedFixtures.rich()), {}, {}, reveal = { 1f }, motion = still, onOpenTrack = { opened += it })
            }
        }
        rule.onNodeWithTag("wrapped-hero").assertExists()
        // 510 minutes = 8 h 30 min.
        rule.onNodeWithTag("wrapped-hero-minutes")
            .assertContentDescriptionContains("${str(R.string.wrapped_time_in_music)}: ${str(R.string.wrapped_duration_hm, 8, 30)}")
        rule.onNodeWithTag("wrapped-totals").assertTextEquals(
            context.resources.getQuantityString(R.plurals.wrapped_plays_count, 90, 90) + " · " +
                context.resources.getQuantityString(R.plurals.wrapped_artists_count, 17, 17))
        rule.onNodeWithTag("wrapped-play-stories").assertHeightIsAtLeast(48.dp)
        // Three songs, each one phrase for TalkBack and a way into the player; the rest lives in the stories.
        rule.onNodeWithTag("wrapped-top-track-0").assertHeightIsAtLeast(48.dp)
            .assertContentDescriptionContains("Glass Harbour, Nadia Velt, " + context.resources.getQuantityString(R.plurals.wrapped_plays_count, 12, 12))
        rule.onNodeWithTag("wrapped-top-track-2").assertExists()
        rule.onNodeWithTag("wrapped-top-track-3").assertDoesNotExist()
        rule.onNodeWithTag("wrapped-top-track-1").performClick()
        assertEquals(listOf("k2"), opened)
        rule.onNodeWithTag("wrapped-hours").assertIsDisplayed()
    }

    @Test fun emptyPeriodExplainsItselfAndOffersNoStories() {
        val empty = WrappedStatsEngine.calculateStats(emptyList(), emptyList(), AnalyticsTimeframe.TODAY, 1_780_000_000_000L)
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                WrappedScreenContent(screenState(empty, AnalyticsTimeframe.TODAY), {}, {}, reveal = { 1f }, motion = still)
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
                WrappedScreenContent(screenState(null), {}, { shared++ }, reveal = { 0f }, motion = still)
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
                    reveal = { 1f }, motion = still)
            }
        }
        rule.onNodeWithTag("wrapped-period-MONTH").assertIsSelected()
        rule.onNodeWithTag("wrapped-period-ALL_TIME").assertIsNotSelected().assertHeightIsAtLeast(48.dp)
            .assertContentDescriptionContains(str(R.string.wrapped_period_all_time))

        rule.onNodeWithTag("wrapped-period-WEEK").performClick()
        rule.onNodeWithTag("wrapped-period-WEEK").assertIsSelected()
        rule.onNodeWithTag("wrapped-period-MONTH").assertIsNotSelected()
        // Re-selecting the current period does not recalculate.
        rule.onNodeWithTag("wrapped-period-WEEK").performClick()
        assertEquals(listOf(AnalyticsTimeframe.WEEK), requested)
        rule.onNodeWithText(str(R.string.wrapped_period_week)).assertExists() // The title names the full period.
    }

    @Test fun footerSharesExactlyTheStoriesOfThePeriod() {
        val shared = mutableListOf<WrappedStoryContent>()
        rule.setContent {
            LirixTheme(AppThemeType.GRAPHITE_CHALK) {
                WrappedScreenContent(screenState(WrappedFixtures.rich(), sound = WrappedFixtures.readySound()), {}, { shared += it }, reveal = { 1f }, motion = still)
            }
        }
        rule.onNodeWithTag("wrapped-share").performClick()
        assertEquals(WrappedStorySlide.entries, shared.single().slides)
        assertEquals(period, shared.single().periodLabel)
    }

    @Test fun finaleShareKeepsTheStoryOpenAndDoesNotOpenTheCarousel() {
        var carouselRequests = 0
        rule.setContent {
            LirixTheme(AppThemeType.SPOTIFY_MOOD) {
                WrappedScreenContent(screenState(WrappedFixtures.rich(), sound = WrappedFixtures.readySound()), {}, { carouselRequests++ },
                    reveal = { 1f }, motion = still, onShareStory = { })
            }
        }
        rule.onNodeWithTag("wrapped-play-stories").performClick()
        repeat(5) { tapNext() }
        assertSlide(WrappedStorySlide.FINALE)
        status().assertTextEquals(str(R.string.wrapped_story_step, 6, 6))
        rule.onNodeWithTag("wrapped-story-poster").assertContentDescriptionContains(period, substring = true)

        rule.onNodeWithText(str(R.string.wrapped_share_stories_cta)).assertHeightIsAtLeast(48.dp).performClick()

        // The story shares its own slides (rendering is covered by ShareStudioUiTest); the carousel of the footer stays closed.
        assertEquals(0, carouselRequests)
        rule.onNodeWithTag("wrapped-story-deck").assertExists()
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
        rule.onNodeWithContentDescription(str(R.string.wrapped_stat_plays, 12)).assertExists()
        // 102 of 510 minutes.
        rule.onNodeWithContentDescription(str(R.string.wrapped_listening_share, 20)).assertExists()
        rule.onNodeWithContentDescription(str(R.string.wrapped_obsession_badge, 12)).assertExists()
        rule.onNodeWithText(str(R.string.wrapped_top_track_badge)).assertExists()
        // No cover file: the monogram stands in, described with the title.
        rule.onNodeWithContentDescription(str(R.string.wrapped_artwork_cd, "Glass Harbour")).assertExists()
    }

    @Test fun topTrackSlideLeavesOutFactsItCannotMeasure() {
        // No obsession and no listening time for the track: plays only.
        val stats = WrappedFixtures.rich().let { it.copy(topObsession = null, topTracks = listOf(it.topTracks.first().copy(durationMs = 0L)) + it.topTracks.drop(1)) }
        rule.setContent { LirixTheme(AppThemeType.YANDEX_MUSIC) { WrappedStoryDeck(story(stats), {}, {}, motion = still) } }
        tapNext()
        assertSlide(WrappedStorySlide.TOP_TRACK)
        rule.onNodeWithContentDescription(str(R.string.wrapped_stat_plays, 12)).assertExists()
        rule.onNode(hasContentDescription(str(R.string.wrapped_metric_share), substring = true)).assertDoesNotExist()
        rule.onNodeWithContentDescription(str(R.string.wrapped_obsession_badge, 12)).assertDoesNotExist()
    }

    @Test fun leaderboardReadsEveryRowAsOnePhraseAndShowsThreeArtists() {
        val stats = WrappedFixtures.rich().let { it.copy(topArtists = it.topArtists + TopArtistItem("Fourth Wave", 2, 5 * 60_000L)) }
        rule.setContent { LirixTheme(AppThemeType.GRAPHITE_CHALK) { WrappedStoryDeck(story(stats), {}, {}, motion = still) } }
        repeat(2) { tapNext() }
        assertSlide(WrappedStorySlide.LEADERBOARD)
        heading(str(R.string.wrapped_leaders_title).uppercase()).assertExists()
        rule.onNodeWithContentDescription("01, Glass Harbour, Nadia Velt, ${str(R.string.wrapped_stat_plays, 12)}").assertExists()
        rule.onNodeWithContentDescription("02, Paper Moons, Orchid Lane, ${str(R.string.wrapped_stat_plays, 6)}").assertExists()
        // An unknown artist is named as such, never as the raw placeholder.
        rule.onNodeWithContentDescription("05, Low Tide, ${str(R.string.unknown_artist)}, ${str(R.string.wrapped_stat_plays, 2)}").assertExists()
        rule.onNodeWithContentDescription("01, Nadia Velt, ${str(R.string.wrapped_stat_plays, 18)}").assertExists()
        rule.onNodeWithContentDescription("03, Kiro, ${str(R.string.wrapped_stat_plays, 4)}").assertExists()
        // The slide keeps to the top three artists.
        rule.onNode(hasContentDescription("Fourth Wave", substring = true)).assertDoesNotExist()
    }

    @Test fun rhythmSlideNamesTheDominantSlotAndBusiestDay() {
        rule.setContent { LirixTheme(AppThemeType.GRAPHITE_CHALK) { WrappedStoryDeck(story(), {}, {}, motion = still) } }
        repeat(3) { tapNext() }
        assertSlide(WrappedStorySlide.RHYTHM)
        rule.onNodeWithText(str(R.string.wrapped_rhythm_peak_slot, str(R.string.wrapped_slot_evening))).assertExists()
        rule.onNodeWithTag("wrapped-rhythm-dial").assertContentDescriptionContains(str(R.string.wrapped_rhythm_slot_cd, str(R.string.wrapped_slot_evening), 40), substring = true)
        rule.onNodeWithText(str(R.string.wrapped_rhythm_peak_day, "Saturday")).assertExists()
        rule.onNodeWithText(str(R.string.wrapped_rhythm_basis_time)).assertExists()
        rule.onNodeWithTag("wrapped-rhythm-week").assertExists()
        for (slot in listOf(R.string.wrapped_slot_night to 10, R.string.wrapped_slot_morning to 20, R.string.wrapped_slot_afternoon to 30)) {
            rule.onNodeWithTag("wrapped-rhythm-dial").assertContentDescriptionContains(str(R.string.wrapped_rhythm_slot_cd, str(slot.first), slot.second), substring = true)
        }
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
        rule.onNodeWithContentDescription("Synth-pop ${str(R.string.wrapped_percent, 46)}", substring = true).assertExists()
        rule.onNodeWithContentDescription("${str(R.string.wrapped_sound_tempo)}: ${str(R.string.wrapped_sound_tempo_value, 118)}").assertExists()
        rule.onNodeWithText(str(R.string.wrapped_sound_note, 11, 14)).assertExists()
        rule.onNodeWithTag("wrapped-story-sound-note").assertDoesNotExist()
        // Without all four meters there is no radar: no axis is ever invented.
        rule.onNodeWithTag("wrapped-story-radar").assertDoesNotExist()
    }

    @Test fun soundSlideDrawsTheRadarWithEveryAxisNamed() {
        rule.setContent { LirixTheme(AppThemeType.OBSIDIAN_PULSE) { WrappedStoryDeck(story(sound = WrappedFixtures.fullSound()), {}, {}, motion = still) } }
        repeat(4) { tapNext() }
        assertSlide(WrappedStorySlide.SOUND)
        val radar = rule.onNodeWithTag("wrapped-story-radar").assertIsDisplayed()
        for ((trait, percent) in listOf(R.string.wrapped_trait_energy to 72, R.string.wrapped_trait_valence to 48,
            R.string.wrapped_trait_danceability to 61, R.string.wrapped_trait_acousticness to 22)) {
            radar.assertContentDescriptionContains("${str(trait)}, ${str(R.string.wrapped_percent, percent)}", substring = true)
        }
        rule.onNodeWithText(str(R.string.wrapped_mood_bright_drive)).assertExists()
        rule.onNodeWithContentDescription("${str(R.string.wrapped_sound_major)}: ${str(R.string.wrapped_percent, 38)}").assertExists()
        rule.onNodeWithText(str(R.string.wrapped_sound_note, 11, 14)).assertIsDisplayed()
    }

    @Test fun threeMetersShowAsFiguresInsteadOfAnIncompleteRadar() {
        val partial = WrappedFixtures.fullSound().copy(meters = WrappedFixtures.fullSound().meters.filter { it.trait != SoundTrait.ACOUSTICNESS })
        rule.setContent { LirixTheme(AppThemeType.PASTEL_SERENITY) { WrappedStoryDeck(story(sound = partial), {}, {}, motion = still) } }
        repeat(4) { tapNext() }
        rule.onNodeWithTag("wrapped-story-radar").assertDoesNotExist()
        rule.onNodeWithContentDescription("${str(R.string.wrapped_trait_energy)}, ${str(R.string.wrapped_percent, 72)}").assertExists()
        rule.onNode(hasContentDescription(str(R.string.wrapped_trait_acousticness), substring = true)).assertDoesNotExist()
    }

    @Test fun finaleActionsAreLargeTouchTargets() {
        var replayed = false
        rule.setContent { LirixTheme(AppThemeType.PAPER_INK) { WrappedStoryDeck(story(), {}, {}, motion = still) } }
        repeat(5) { tapNext() }
        assertSlide(WrappedStorySlide.FINALE)
        heading(str(R.string.wrapped_finale_title).uppercase()).assertExists()
        rule.onNodeWithTag("wrapped-story-share").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("wrapped-story-replay").assertHeightIsAtLeast(48.dp).performClick()
        assertSlide(WrappedStorySlide.HERO)
    }

    @Test fun everyThemeRendersEverySlide() {
        var theme by mutableStateOf(AppThemeType.entries.first())
        rule.setContent { LirixTheme(theme) { WrappedStoryDeck(story(sound = WrappedFixtures.fullSound()), {}, {}, motion = still) } }
        val signature = mapOf(
            WrappedStorySlide.HERO to "wrapped-story-archetype",
            WrappedStorySlide.TOP_TRACK to "wrapped-story-slide-TOP_TRACK",
            WrappedStorySlide.LEADERBOARD to "wrapped-story-slide-LEADERBOARD",
            WrappedStorySlide.RHYTHM to "wrapped-rhythm-dial",
            WrappedStorySlide.SOUND to "wrapped-story-radar",
            WrappedStorySlide.FINALE to "wrapped-story-poster"
        )
        for ((index, slide) in WrappedStorySlide.entries.withIndex()) {
            if (index > 0) tapNext()
            assertSlide(slide)
            for (type in AppThemeType.entries) {
                theme = type
                rule.waitForIdle()
                rule.onNodeWithTag(signature.getValue(slide)).assertExists()
            }
        }
        rule.onNodeWithTag("wrapped-story-share").assertExists()
    }
}
