package com.lirix.app.ui.wrapped

import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.DayOfWeekActivity
import com.lirix.app.analytics.GenreShare
import com.lirix.app.analytics.ListeningArchetype
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.TimeOfDaySlot
import com.lirix.app.analytics.TopArtistItem
import com.lirix.app.analytics.TopObsessionItem
import com.lirix.app.analytics.TopTrackItem
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.analytics.WrappedStatsEngine
import com.lirix.app.storage.TrackEntity
import androidx.compose.ui.graphics.toArgb
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.ColorPalettes
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.wrapped.WrappedStorySlide.FINALE
import com.lirix.app.ui.wrapped.WrappedStorySlide.HERO
import com.lirix.app.ui.wrapped.WrappedStorySlide.LEADERBOARD
import com.lirix.app.ui.wrapped.WrappedStorySlide.RHYTHM
import com.lirix.app.ui.wrapped.WrappedStorySlide.SOUND
import com.lirix.app.ui.wrapped.WrappedStorySlide.TOP_TRACK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WrappedStoryModelsTest {

    // ---- Slide planning -------------------------------------------------------------------

    @Test fun richPeriodGetsAllSixSlidesInStoryOrder() {
        assertEquals(listOf(HERO, TOP_TRACK, LEADERBOARD, RHYTHM, SOUND, FINALE),
            WrappedStoryPlanner.plan(WrappedFixtures.rich(), WrappedFixtures.readySound(), metadataEnabled = true))
    }

    @Test fun noStatsOrNoListeningMeansNoStoriesAtAll() {
        assertEquals(emptyList<WrappedStorySlide>(), WrappedStoryPlanner.plan(null, WrappedFixtures.readySound(), true))
        // The real engine's answer for an empty library.
        val empty = WrappedStatsEngine.calculateStats(emptyList(), emptyList(), AnalyticsTimeframe.WEEK, NOW)
        assertEquals(emptyList<WrappedStorySlide>(), WrappedStoryPlanner.plan(empty, SoundSummary(), false))
    }

    @Test fun singleTrackSkipsTheLeaderboardInsteadOfRepeatingTheSpotlight() {
        val stats = WrappedFixtures.rich().copy(
            topTracks = WrappedFixtures.rich().topTracks.take(1),
            topArtists = WrappedFixtures.rich().topArtists.take(1)
        )
        assertEquals(listOf(HERO, TOP_TRACK, RHYTHM, FINALE), WrappedStoryPlanner.plan(stats, null, true))
    }

    @Test fun twoArtistsWithoutTracksStillGetALeaderboard() {
        val stats = WrappedFixtures.rich().copy(topTracks = emptyList(), topObsession = null)
        assertEquals(listOf(HERO, LEADERBOARD, RHYTHM, FINALE), WrappedStoryPlanner.plan(stats, null, true))
    }

    @Test fun legacyAllTimeHistoryWithoutSessionsHasNoRhythmSlide() {
        // Libraries recorded before sessions existed: the engine knows totals but no start times.
        val tracks = listOf(
            track("a", "Alpha", "Artist One", plays = 5, minutes = 30),
            track("b", "Beta", "Artist Two", plays = 2, minutes = 10)
        )
        val stats = WrappedStatsEngine.calculateStats(tracks, emptyList(), AnalyticsTimeframe.ALL_TIME, NOW)
        assertTrue(stats.hasListening())
        assertTrue(stats.timeOfDayDistribution.isEmpty())
        assertEquals(listOf(HERO, TOP_TRACK, LEADERBOARD, FINALE), WrappedStoryPlanner.plan(stats, null, true))
    }

    @Test fun soundSlideExplainsMissingDataButNeverClaimsNoListening() {
        val stats = WrappedFixtures.rich()
        // Track data switched off: the slide stays and explains why.
        assertTrue(SOUND in WrappedStoryPlanner.plan(stats, SoundSummary(tracksListened = 8), metadataEnabled = false))
        // Too few tracks with data: the slide stays and explains the threshold.
        assertTrue(SOUND in WrappedStoryPlanner.plan(stats, SoundSummary(tracksWithData = 2, tracksListened = 8), metadataEnabled = true))
        // Summary says nothing was listened (e.g. only unknown artists) while the period has listening: skipped.
        assertFalse(SOUND in WrappedStoryPlanner.plan(stats, SoundSummary(tracksWithData = 0, tracksListened = 0), metadataEnabled = true))
        // Not calculated yet: skipped rather than shown empty.
        assertFalse(SOUND in WrappedStoryPlanner.plan(stats, null, metadataEnabled = true))
    }

    @Test fun soundAvailabilityFollowsTheScreenExplanations() {
        assertEquals(SoundAvailability.READY, soundAvailability(WrappedFixtures.readySound(), metadataEnabled = false))
        assertEquals(SoundAvailability.DISABLED, soundAvailability(SoundSummary(tracksListened = 4), metadataEnabled = false))
        // Data loaded earlier still counts even when the setting is now off.
        assertEquals(SoundAvailability.TOO_FEW, soundAvailability(SoundSummary(tracksWithData = 3, tracksListened = 9), metadataEnabled = false))
        assertEquals(SoundAvailability.NO_LISTENING, soundAvailability(SoundSummary(), metadataEnabled = true))
        assertEquals(SoundAvailability.TOO_FEW, soundAvailability(SoundSummary(tracksWithData = 4, tracksListened = 6), metadataEnabled = true))
    }

    // ---- Navigation, tap zones, progress --------------------------------------------------

    @Test fun navigationStaysInsideTheDeck() {
        var nav = StoryNavigation.start(3)
        assertTrue(nav.isFirst)
        assertEquals(0, nav.previous().index)
        nav = nav.next().next()
        assertEquals(2, nav.index)
        assertTrue(nav.isLast)
        assertEquals(2, nav.next().index)
        assertEquals(1, nav.previous().index)
        assertEquals(0, nav.restart().index)
        val empty = StoryNavigation.start(0)
        assertTrue(empty.isFirst && empty.isLast)
        assertEquals(empty, empty.next())
    }

    @Test(expected = IllegalArgumentException::class)
    fun navigationRejectsAnIndexOutsideTheDeck() {
        StoryNavigation(3, 3)
    }

    @Test fun tapZonesUseTheStartSideThirtyPercentForGoingBack() {
        assertEquals(StoryTapZone.PREVIOUS, storyTapZone(0f, 1000f, isRtl = false))
        assertEquals(StoryTapZone.PREVIOUS, storyTapZone(299f, 1000f, isRtl = false))
        assertEquals(StoryTapZone.NEXT, storyTapZone(300f, 1000f, isRtl = false))
        assertEquals(StoryTapZone.NEXT, storyTapZone(999f, 1000f, isRtl = false))
        // Right-to-left: the start side is on the right.
        assertEquals(StoryTapZone.PREVIOUS, storyTapZone(950f, 1000f, isRtl = true))
        assertEquals(StoryTapZone.NEXT, storyTapZone(100f, 1000f, isRtl = true))
        assertEquals(StoryTapZone.NEXT, storyTapZone(690f, 1000f, isRtl = true))
        // Unmeasured surface never goes back by accident.
        assertEquals(StoryTapZone.NEXT, storyTapZone(10f, 0f, isRtl = false))
    }

    @Test fun segmentsBeforeTheCurrentAreFullAndAfterItEmpty() {
        assertEquals(listOf(1f, 1f, 0.4f, 0f, 0f), (0..4).map { storySegmentFill(it, current = 2, progress = 0.4f) })
        assertEquals(1f, storySegmentFill(0, 0, 3f))
        assertEquals(0f, storySegmentFill(0, 0, -1f))
    }

    @Test fun progressAdvancesLinearlyAndStopsAtTheEnd() {
        assertEquals(0.5f, advanceStoryProgress(0f, 3_500, 7_000), 1e-6f)
        assertEquals(0.75f, advanceStoryProgress(0.5f, 1_750, 7_000), 1e-6f)
        assertEquals(1f, advanceStoryProgress(0.9f, 5_000, 7_000), 0f)
        assertEquals(0.3f, advanceStoryProgress(0.3f, -200, 7_000), 1e-6f)
        assertEquals(1f, advanceStoryProgress(0f, 0, 0), 0f)
    }

    // ---- Rhythm ---------------------------------------------------------------------------

    @Test fun rhythmHighlightsTheBusiestSlotAndDay() {
        val rhythm = listeningRhythm(WrappedFixtures.rich())!!
        assertEquals(TimeOfDaySlot.entries, rhythm.slots.map { it.first })
        assertEquals(TimeOfDaySlot.EVENING, rhythm.dominantSlot)
        // Minutes per day 0, 60, 120, 30, 0, 240, 60 → relative to Saturday's 240.
        assertEquals(listOf(0f, 0.25f, 0.5f, 0.125f, 0f, 1f, 0.25f), rhythm.dayLevels)
        assertEquals(5, rhythm.peakDayIndex)
        assertTrue(rhythm.daysByDuration)
    }

    @Test fun rhythmTiesResolveToTheEarlierSlotAndFallBackToPlays() {
        val stats = WrappedFixtures.rich().copy(
            timeOfDayDistribution = mapOf(TimeOfDaySlot.NIGHT to 0.5f, TimeOfDaySlot.EVENING to 0.5f),
            weeklyActivity = listOf(2, 0, 0, 4, 0, 0, 1).mapIndexed { i, plays -> DayOfWeekActivity("d$i", plays, 0L) }
        )
        val rhythm = listeningRhythm(stats)!!
        assertEquals(TimeOfDaySlot.NIGHT, rhythm.dominantSlot)
        assertEquals(0f, rhythm.slots.first { it.first == TimeOfDaySlot.MORNING }.second)
        assertFalse(rhythm.daysByDuration)
        assertEquals(listOf(0.5f, 0f, 0f, 1f, 0f, 0f, 0.25f), rhythm.dayLevels)
        assertEquals(3, rhythm.peakDayIndex)
    }

    @Test fun rhythmIsAbsentWithoutTimeOfDayAndWeeklyBarsWithoutSevenDays() {
        assertNull(listeningRhythm(WrappedFixtures.rich().copy(timeOfDayDistribution = emptyMap())))
        assertNull(listeningRhythm(WrappedFixtures.rich().copy(timeOfDayDistribution = TimeOfDaySlot.entries.associateWith { 0f })))
        val partial = listeningRhythm(WrappedFixtures.rich().copy(weeklyActivity = emptyList()))!!
        assertEquals(emptyList<Float>(), partial.dayLevels)
        assertNull(partial.peakDayIndex)
    }

    // ---- Shares, levels, monogram ---------------------------------------------------------

    @Test fun listeningShareIsAWholePercentOrUnknown() {
        assertEquals(25, listeningSharePercent(15 * MINUTE, 60 * MINUTE))
        assertEquals(33, listeningSharePercent(1, 3))
        assertEquals(100, listeningSharePercent(90 * MINUTE, 60 * MINUTE))
        assertNull(listeningSharePercent(5, 0))
        assertNull(listeningSharePercent(-1, 10))
        assertEquals(40, percentOf(0.4f))
        assertEquals(100, percentOf(1.7f))
    }

    @Test fun levelsAreRelativeToTheLeader() {
        assertEquals(listOf(1f, 0.5f, 0.25f), relativeLevels(listOf(8, 4, 2)))
        assertEquals(listOf(0f, 0f), relativeLevels(listOf(0, 0)))
        assertEquals(emptyList<Float>(), relativeLevels(emptyList()))
    }

    @Test fun monogramIsTheFirstLetterOrDigit() {
        assertEquals("I", artworkMonogram("  (intro) beat"))
        assertEquals("Ё", artworkMonogram("ёлка"))
        assertEquals("1", artworkMonogram("1999"))
        assertEquals("♪", artworkMonogram("!!!"))
        assertEquals("♪", artworkMonogram(""))
    }

    // ---- Readability in every theme -------------------------------------------------------

    @Test fun storyTextStaysReadableOnEveryThemeBackdrop() {
        for (theme in AppThemeType.entries) {
            val colors = ColorPalettes.getTokens(theme)
            val extremes = WrappedPalette.backdropExtremes(colors)
            assertEquals(10, extremes.size)
            for (background in extremes) {
                val text = WrappedPalette.contrast(colors.textPrimary, background)
                assertTrue("$theme body text $text", text >= ContrastClampHelper.MIN_WCAG_AA_CONTRAST)
                // Display figures are large text (WCAG AA 3:1).
                val accent = WrappedPalette.contrast(WrappedPalette.displayAccent(colors), background)
                assertTrue("$theme display accent $accent", accent >= WrappedPalette.LARGE_TEXT_CONTRAST)
            }
            val onAccent = WrappedPalette.contrast(WrappedPalette.onColor(colors.accentPrimary), colors.accentPrimary)
            assertTrue("$theme button text $onAccent", onAccent >= ContrastClampHelper.MIN_WCAG_AA_CONTRAST)
        }
    }

    @Test fun onColorPicksTheMoreContrastingInk() {
        assertEquals(0xFF111215.toInt(), argb(WrappedPalette.onColor(androidx.compose.ui.graphics.Color(0xFFFFCC00))))
        assertEquals(0xFFFFFFFF.toInt(), argb(WrappedPalette.onColor(androidx.compose.ui.graphics.Color(0xFF29549E))))
    }

    private fun argb(color: androidx.compose.ui.graphics.Color): Int = color.toArgb()

    private fun track(key: String, title: String, artist: String, plays: Int, minutes: Long) = TrackEntity(
        trackKey = key, title = title, artist = artist, sourcePackage = "test", playCount = plays,
        totalDurationMs = minutes * MINUTE, firstPlayedAt = NOW - 86_400_000L, lastPlayedAt = NOW - 3_600_000L
    )

    companion object {
        const val MINUTE = 60_000L
        const val NOW = 1_780_000_000_000L
    }
}

/** Synthetic Wrapped data with independently chosen values. */
internal object WrappedFixtures {
    private const val MINUTE = 60_000L

    fun rich() = WrappedStats(
        totalListeningTimeMs = 510 * MINUTE,
        uniqueTracksCount = 42,
        uniqueArtistsCount = 17,
        repeatRatio = 2.1f,
        lyricsCoverageRatio = 0.25f,
        topArtists = listOf(
            TopArtistItem("Nadia Velt", 18, 120 * MINUTE),
            TopArtistItem("Orchid Lane", 9, 60 * MINUTE),
            TopArtistItem("Kiro", 4, 20 * MINUTE)
        ),
        topTracks = listOf(
            TopTrackItem("Glass Harbour", "Nadia Velt", 12, 102 * MINUTE, "k1", null),
            TopTrackItem("Paper Moons", "Orchid Lane", 6, 40 * MINUTE, "k2", null),
            TopTrackItem("Static Bloom", "Nadia Velt", 4, 18 * MINUTE, "k3", null),
            TopTrackItem("Northbound", "Kiro", 3, 12 * MINUTE, "k4", null),
            TopTrackItem("Low Tide", "Unknown Artist", 2, 7 * MINUTE, "k5", null)
        ),
        topObsession = TopObsessionItem("k1", "Glass Harbour", "Nadia Velt", null, 12, 102 * MINUTE),
        timeOfDayDistribution = mapOf(
            TimeOfDaySlot.NIGHT to 0.1f, TimeOfDaySlot.MORNING to 0.2f,
            TimeOfDaySlot.AFTERNOON to 0.3f, TimeOfDaySlot.EVENING to 0.4f
        ),
        weeklyActivity = listOf(0L, 60L, 120L, 30L, 0L, 240L, 60L).mapIndexed { i, minutes ->
            DayOfWeekActivity("d$i", if (minutes > 0) 3 else 0, minutes * MINUTE)
        },
        archetype = ListeningArchetype.CASUAL_LISTENER
    )

    fun readySound() = SoundSummary(
        genres = listOf(GenreShare("Synth-pop", 46), GenreShare("Indie", 30)),
        tracksWithGenre = 9, tracksWithData = 11, tracksListened = 14,
        averageBpm = 118
    )
}
