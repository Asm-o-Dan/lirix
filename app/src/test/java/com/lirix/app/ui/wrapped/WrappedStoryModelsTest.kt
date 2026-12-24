package com.lirix.app.ui.wrapped

import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.DayOfWeekActivity
import com.lirix.app.analytics.DecadeShare
import com.lirix.app.analytics.GenreShare
import com.lirix.app.analytics.ListeningArchetype
import com.lirix.app.analytics.PeriodMood
import com.lirix.app.analytics.SoundMeter
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.SoundTrait
import com.lirix.app.analytics.TimeOfDaySlot
import com.lirix.app.analytics.TopArtistItem
import com.lirix.app.analytics.TopObsessionItem
import com.lirix.app.analytics.TopTrackItem
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.analytics.WrappedStatsEngine
import com.lirix.app.storage.TrackEntity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.ColorPalettes
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.wrapped.WrappedGeometry.startHour
import com.lirix.app.ui.wrapped.WrappedStorySlide.FINALE
import com.lirix.app.ui.wrapped.WrappedStorySlide.HERO
import com.lirix.app.ui.wrapped.WrappedStorySlide.LEADERBOARD
import com.lirix.app.ui.wrapped.WrappedStorySlide.RHYTHM
import com.lirix.app.ui.wrapped.WrappedStorySlide.SOUND
import com.lirix.app.ui.wrapped.WrappedStorySlide.TOP_TRACK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
            assertEquals(10, WrappedPalette.backdropExtremes(colors).size)
            assertReadable("$theme", colors)
        }
    }

    @Test fun everyThemeKeepsVisibleGlowAndLineWork() {
        for (theme in AppThemeType.entries) {
            val colors = ColorPalettes.getTokens(theme)
            val glow = WrappedPalette.blobAlpha(colors)
            val decor = WrappedPalette.decorAlpha(colors)
            // The budget never trades the slide motifs away entirely.
            assertTrue("$theme glow $glow", glow >= 0.12f)
            assertTrue("$theme line work $decor", decor > 0f)
            // Line work is drawn over the glow, so its extremes include every glow-only colour.
            assertTrue("$theme", WrappedPalette.decorExtremes(colors).containsAll(WrappedPalette.backdropExtremes(colors)))
        }
    }

    // ---- Cover colours --------------------------------------------------------------------

    @Test fun coverExtractionFindsTheDominantTheVividAndASecondHue() {
        // 70 % muted navy, 20 % vivid orange, 10 % teal.
        val navy = 0xFF1C2233.toInt(); val orange = 0xFFF2611D.toInt(); val teal = 0xFF1FB5A5.toInt()
        val palette = CoverPaletteExtractor.extract(IntArray(100) { i -> if (i < 70) navy else if (i < 90) orange else teal })!!
        assertColor(navy, palette.dominant)
        assertColor(orange, palette.vibrant)
        assertColor(teal, palette.companion!!)
    }

    @Test fun coverExtractionIgnoresTransparencyAndKeepsGreyCoversOnTheTheme() {
        assertNull(CoverPaletteExtractor.extract(IntArray(0)))
        assertNull(CoverPaletteExtractor.extract(IntArray(64) { 0x40FF2200 })) // A quarter opaque.
        // Transparent pixels do not vote: the opaque half decides.
        val half = CoverPaletteExtractor.extract(IntArray(64) { if (it % 2 == 0) 0x10FF0000 else 0xFF2D1BFF.toInt() })!!
        assertColor(0xFF2D1BFF.toInt(), half.dominant)

        val grey = CoverPaletteExtractor.extract(IntArray(64) { if (it % 2 == 0) 0xFF808080.toInt() else 0xFF303030.toInt() })!!
        assertEquals(grey.dominant, grey.vibrant)
        assertNull(grey.companion)
        val theme = ColorPalettes.getTokens(AppThemeType.OBSIDIAN_PULSE)
        assertSame(theme, theme.withCoverAccents(grey))
        assertSame(theme, theme.withCoverAccents(null))
    }

    @Test fun coverAccentsUseTheCoverHues() {
        val theme = ColorPalettes.getTokens(AppThemeType.GRAPHITE_CHALK)
        val tinted = theme.withCoverAccents(CoverPalette(Color(0xFF101010), Color(0xFFB00020), Color(0xFF00C2FF)))
        assertTrue(hueDistance(hue(Color(0xFFB00020)), hue(tinted.accentPrimary)) < 2f)
        assertTrue(hueDistance(hue(Color(0xFF00C2FF)), hue(tinted.accentSecondary)) < 2f)
        // Everything but the accents is the theme's.
        assertEquals(theme.appBackground, tinted.appBackground)
        assertEquals(theme.textPrimary, tinted.textPrimary)
        // A single-hue cover gets a neighbouring second hue instead of a flat glow.
        val single = theme.withCoverAccents(CoverPalette(Color(0xFFE8532A), Color(0xFFE8532A)))
        assertTrue(hueDistance(hue(single.accentPrimary), hue(single.accentSecondary)) in 20f..45f)
    }

    @Test fun coverAccentsKeepEveryContrastRuleOnEveryTheme() {
        val covers = listOf(
            CoverPalette(Color(0xFFFFE600), Color(0xFFFFE600)),                      // Pale yellow, one hue.
            CoverPalette(Color(0xFF0B0B3B), Color(0xFF2D1BFF), Color(0xFFFF2D95)),   // Ink blue and hot pink.
            CoverPalette(Color(0xFFF5F0E6), Color(0xFF9CCB3B)),                      // Paper white and lime.
            CoverPalette(Color(0xFF101010), Color(0xFFB00020), Color(0xFF00C2FF)),   // Black, crimson, cyan.
            CoverPalette(Color(0xFF3A2A1C), Color(0xFFD4402A), Color(0xFF2D7F6B))    // Mid-tone brick and pine.
        )
        for (theme in AppThemeType.entries) for (cover in covers) {
            assertReadable("$theme with ${cover.vibrant}", ColorPalettes.getTokens(theme).withCoverAccents(cover))
        }
    }

    @Test fun hueDistanceWrapsAroundTheCircle() {
        assertEquals(20f, hueDistance(350f, 10f), 1e-4f)
        assertEquals(180f, hueDistance(0f, 180f), 1e-4f)
        assertEquals(0f, hueDistance(720f, 0f), 1e-4f)
    }

    // ---- Chart geometry -------------------------------------------------------------------

    @Test fun radarAxesPointToTheCornersAndMirrorForRightToLeft() {
        assertEquals(listOf(-135f, -45f, 45f, 135f), (0..3).map { WrappedGeometry.radarAngle(it) })
        // Right-to-left swaps start and end: the first axis points top-right.
        assertEquals(listOf(-45f, -135f, 135f, 45f), (0..3).map { WrappedGeometry.radarAngle(it, mirrored = true) })
        val center = Offset(100f, 100f)
        val bottomEnd = WrappedGeometry.radarPoint(center, 50f, 2, 1f)
        assertEquals(135.355f, bottomEnd.x, 1e-2f)
        assertEquals(135.355f, bottomEnd.y, 1e-2f)
        val half = WrappedGeometry.radarPoint(center, 50f, 0, 0.5f)
        assertEquals(100f - 17.678f, half.x, 1e-2f)
        assertEquals(100f - 17.678f, half.y, 1e-2f)
        // Values are clamped to the web.
        assertEquals(bottomEnd, WrappedGeometry.radarPoint(center, 50f, 2, 1.7f))
        assertEquals(center, WrappedGeometry.radarPoint(center, 50f, 1, -0.2f))
    }

    @Test fun radarNeedsEveryTraitExactlyOnce() {
        val full = listOf(
            SoundMeter(SoundTrait.ACOUSTICNESS, 22), SoundMeter(SoundTrait.ENERGY, 72),
            SoundMeter(SoundTrait.DANCEABILITY, 61), SoundMeter(SoundTrait.VALENCE, 48)
        )
        assertEquals(SoundTrait.entries, WrappedGeometry.radarMeters(full)!!.map { it.trait })
        assertNull(WrappedGeometry.radarMeters(full.drop(1)))
        assertNull(WrappedGeometry.radarMeters(full.dropLast(1) + SoundMeter(SoundTrait.ENERGY, 10)))
        assertNull(WrappedGeometry.radarMeters(emptyList()))
    }

    @Test fun clockPutsMidnightOnTopAndSlotsOnTheirHours() {
        assertEquals(listOf(-90f, 0f, 90f, 180f, -90f), listOf(0f, 6f, 12f, 18f, 24f).map { WrappedGeometry.clockAngle(it) })
        assertEquals(listOf(0, 6, 12, 18), TimeOfDaySlot.entries.map { it.startHour() })
        val (start, sweep) = WrappedGeometry.slotSector(TimeOfDaySlot.EVENING)
        assertEquals(182f, start, 1e-4f)
        assertEquals(86f, sweep, 1e-4f)
        // Sectors tile the dial: each ends one gap before the next begins.
        TimeOfDaySlot.entries.zipWithNext().forEach { (a, b) ->
            val (aStart, aSweep) = WrappedGeometry.slotSector(a)
            assertEquals(WrappedGeometry.slotSector(b).first, aStart + aSweep + 4f, 1e-3f)
        }
    }

    @Test fun weeklyWaveSitsInItsColumnsAndGrowsFromTheBaseline() {
        val points = WrappedGeometry.weeklyPoints(listOf(0f, 0.5f, 1f), width = 300f, top = 10f, baseline = 110f)
        assertEquals(listOf(Offset(50f, 110f), Offset(150f, 60f), Offset(250f, 10f)), points)
        val growing = WrappedGeometry.weeklyPoints(listOf(0f, 0.5f, 1.4f), 300f, 10f, 110f, grow = 0.5f)
        assertEquals(listOf(110f, 85f, 60f), growing.map { it.y })
        assertEquals(emptyList<Offset>(), WrappedGeometry.weeklyPoints(emptyList(), 300f, 10f, 110f))
        assertEquals(emptyList<Offset>(), WrappedGeometry.weeklyPoints(listOf(1f), 0f, 10f, 110f))
    }

    @Test fun durationSplitsIntoHoursAndMinutes() {
        assertEquals(24L to 42L, WrappedGeometry.hoursAndMinutes(1_482))
        assertEquals(0L to 59L, WrappedGeometry.hoursAndMinutes(59))
        assertEquals(0L to 0L, WrappedGeometry.hoursAndMinutes(-5))
    }

    @Test fun generatedSleeveIsStablePerTrackAndDiffersBetweenTracks() {
        val seed = WrappedGeometry.sleeveSeed("Glass Harbour", "Nadia Velt")
        assertEquals(seed, WrappedGeometry.sleeveSeed("  glass harbour ", "NADIA VELT"))
        assertTrue(seed >= 0)
        assertNotEquals(seed, WrappedGeometry.sleeveSeed("Paper Moons", "Orchid Lane"))
        // Title and artist are not interchangeable.
        assertNotEquals(WrappedGeometry.sleeveSeed("a", "b"), WrappedGeometry.sleeveSeed("b", "a"))
    }

    @Test fun everyEntranceHasSettledWhenTheSlideHas() {
        for (order in 0..12) assertEquals("order $order", 1f, riseFraction(1f, order))
        assertEquals(0f, riseFraction(0f, 0))
        assertEquals(0.5f, riseFraction(0.25f, 0), 1e-6f)
        // Later elements start later.
        assertTrue(riseFraction(0.45f, 1) > riseFraction(0.45f, 3))
    }

    @Test fun onColorPicksTheMoreContrastingInk() {
        assertEquals(0xFF111215.toInt(), argb(WrappedPalette.onColor(androidx.compose.ui.graphics.Color(0xFFFFCC00))))
        assertEquals(0xFFFFFFFF.toInt(), argb(WrappedPalette.onColor(androidx.compose.ui.graphics.Color(0xFF29549E))))
    }

    private fun argb(color: androidx.compose.ui.graphics.Color): Int = color.toArgb()

    private fun hue(color: Color): Float = ContrastClampHelper.rgbToHsl(color)[0]

    /** Bucket averages of uniform pixels are the pixels themselves, give or take rounding. */
    private fun assertColor(expected: Int, actual: Color) {
        val e = Color(expected)
        assertEquals(e.red, actual.red, 1f / 255f)
        assertEquals(e.green, actual.green, 1f / 255f)
        assertEquals(e.blue, actual.blue, 1f / 255f)
    }

    /**
     * Body text 4.5:1 and display figures 3:1 on every colour the backdrop, its glow and its line
     * work can reach; button ink 4.5:1 on the accent.
     */
    private fun assertReadable(label: String, colors: LirixColors) {
        for (background in WrappedPalette.decorExtremes(colors)) {
            val text = WrappedPalette.contrast(colors.textPrimary, background)
            assertTrue("$label body text $text", text >= ContrastClampHelper.MIN_WCAG_AA_CONTRAST)
            val accent = WrappedPalette.contrast(WrappedPalette.displayAccent(colors), background)
            assertTrue("$label display accent $accent", accent >= WrappedPalette.LARGE_TEXT_CONTRAST)
        }
        val onAccent = WrappedPalette.contrast(WrappedPalette.onColor(colors.accentPrimary), colors.accentPrimary)
        assertTrue("$label button text $onAccent", onAccent >= ContrastClampHelper.MIN_WCAG_AA_CONTRAST)
    }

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
        archetype = ListeningArchetype.CASUAL_LISTENER,
        playCount = 90,
        // The evening is the loudest: 21:00 holds 1 h 20 min.
        hourlyListeningMs = List(24) { hour ->
            when (hour) { 21 -> 80L; in 18..23 -> 40L; in 12..17 -> 25L; in 6..11 -> 15L; else -> 5L } * MINUTE
        }
    )

    fun readySound() = SoundSummary(
        genres = listOf(GenreShare("Synth-pop", 46), GenreShare("Indie", 30)),
        tracksWithGenre = 9, tracksWithData = 11, tracksListened = 14,
        averageBpm = 118
    )

    /** Every sound fact: four meters for the radar, mood, key and decades. */
    fun fullSound() = readySound().copy(
        meters = listOf(
            SoundMeter(SoundTrait.ENERGY, 72), SoundMeter(SoundTrait.VALENCE, 48),
            SoundMeter(SoundTrait.DANCEABILITY, 61), SoundMeter(SoundTrait.ACOUSTICNESS, 22)
        ),
        mood = PeriodMood.BRIGHT_DRIVE, majorPercent = 38,
        decades = listOf(DecadeShare(1990, 12), DecadeShare(2000, 18), DecadeShare(2010, 31), DecadeShare(2020, 39))
    )
}
