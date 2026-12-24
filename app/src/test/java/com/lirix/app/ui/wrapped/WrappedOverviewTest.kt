package com.lirix.app.ui.wrapped

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.analytics.AchievementCatalog
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LirixTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The one page of «Итоги» with real fonts: it ends at the bottom bars and nothing in it is cut. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w384dp-h832dp-450dpi")
class WrappedOverviewTest {
    @get:Rule val rule = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val still = WrappedStoryMotion(animate = false, autoAdvance = false, accessibleControls = false)

    private fun state(): WrappedScreenState {
        val all = AchievementCatalog.defaults()
        return WrappedScreenState(AnalyticsTimeframe.MONTH, WrappedFixtures.rich(), WrappedFixtures.readySound(), true, achievementGroups(all), 12, all.size)
    }

    private fun overflow(): Float =
        rule.onNodeWithTag("wrapped-screen").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()

    /** Phone of the owner without the status bar, the mini-player and the navigation. */
    @Test fun theWholePageIsOnOneScreen() {
        rule.setContent {
            LirixTheme(AppThemeType.GRAPHITE_CHALK) {
                Box(Modifier.width(384.dp).height(640.dp)) { WrappedScreenContent(state(), {}, {}, reveal = { 1f }, motion = still) }
            }
        }
        assertEquals(0f, overflow(), 0f)
        rule.onNodeWithTag("wrapped-hours").assertIsDisplayed()
        rule.onNodeWithTag("wrapped-share").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "ru-w360dp-h640dp-xhdpi")
    fun aSmallPhoneScrollsInsteadOfCutting() {
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                Box(Modifier.width(360.dp).height(420.dp)) { WrappedScreenContent(state(), {}, {}, reveal = { 1f }, motion = still) }
            }
        }
        assertTrue(overflow() > 0f)
    }

    @Test fun headerFitsANarrowPhoneInRussian() = headerFits()

    @Test @Config(qualifiers = "en-w360dp-h780dp-xhdpi")
    fun headerFitsANarrowPhoneInEnglish() = headerFits()

    private fun headerFits() {
        var fontScale by mutableStateOf(1f)
        var period by mutableStateOf(AnalyticsTimeframe.MONTH)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                LirixTheme { Box(Modifier.width(360.dp).testTag("page")) { OverviewHeader(period, {}, animate = false) } }
            }
        }
        for (scale in listOf(1f, 1.3f)) for (timeframe in overviewPeriods) {
            rule.runOnIdle { fontScale = scale; period = timeframe }
            val page = rule.onNodeWithTag("page").fetchSemanticsNode().boundsInRoot
            var left = page.left
            for (tab in overviewPeriods) {
                val bounds = rule.onNodeWithTag("wrapped-period-${tab.name}").fetchSemanticsNode().boundsInRoot
                assertTrue("$tab overlaps its neighbour at $scale", bounds.left >= left - 1f)
                assertTrue("$tab leaves the page at $scale", bounds.right <= page.right + 1f)
                left = bounds.right
            }
            val title = context.getString(when (timeframe) {
                AnalyticsTimeframe.WEEK -> R.string.wrapped_period_week
                AnalyticsTimeframe.MONTH -> R.string.wrapped_period_month
                else -> R.string.wrapped_period_all_time
            })
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            // Not hasVisualOverflow: for a hugging one-line Text it also compares with the unused free width.
            val layout = layouts.single()
            assertTrue("\"$title\" is cut at $scale", !layout.didOverflowHeight && layout.getLineRight(0) <= layout.size.width + 1f)
        }
    }

    @Test fun theDayNamesItsPeakUntilAnotherHourIsTouched() {
        rule.setContent {
            LirixTheme { Box(Modifier.width(384.dp).height(200.dp)) { OverviewRhythm(WrappedFixtures.rich().hourlyListeningMs, { 1f }) } }
        }
        val hours = rule.onNodeWithTag("wrapped-hours")
        hours.assert(hasStateDescription("Пик 21:00 · 1 ч 20 м"))
        hours.performTouchInput { down(Offset(width * 0.5f / 24, height * 0.5f)); up() }
        hours.assert(hasStateDescription("00:00 · 5 м"))
        hours.performSemanticsAction(SemanticsActions.SetProgress) { it(12f) }
        hours.assert(hasStateDescription("12:00 · 25 м"))
    }

    @Test fun theTurntablePlaysOnlyALoadedSong() {
        var playing by mutableStateOf<WrappedNowPlaying?>(null)
        var toggles = 0
        rule.setContent {
            LirixTheme { WrappedScreenContent(state(), {}, {}, reveal = { 1f }, motion = still, nowPlaying = playing, onTogglePlayback = { toggles++ }) }
        }
        rule.onNodeWithTag("wrapped-turntable").assertDoesNotExist()
        rule.runOnIdle { playing = WrappedNowPlaying("k1", "Glass Harbour", "Nadia Velt", null, isPlaying = false) }
        rule.onNodeWithTag("wrapped-turntable").performClick()
        assertEquals(1, toggles)
    }

    @Test fun peakAndTouchedHours() {
        assertNull(peakHour(List(24) { 0L }))
        assertEquals(21, peakHour(WrappedFixtures.rich().hourlyListeningMs))
        assertEquals(0, hourAt(-5f, 240f))
        assertEquals(12, hourAt(120f, 240f))
        assertEquals(23, hourAt(999f, 240f))
        assertEquals(23, hourAt(0f, 240f, rtl = true))
        assertEquals(0, hourAt(10f, 0f))
    }
}
