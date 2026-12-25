package com.lirix.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.lirix.app.ui.theme.LirixTheme
import com.lirix.app.ui.theme.LirixThemeTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** The active line fills with light word by word when the LRC has word times, and is lit whole when it has not. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class KaraokeWordFillUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val timed = "[00:01.00]mmmm mmmm\n[re:words/1 9 0@0-400 5@1000-1400]\n[00:05.00]nnnn nnnn\n[re:words/1 9 0@0-400 5@1000-1400]"
    private var lrc by mutableStateOf(timed)
    private var position by mutableLongStateOf(0L)
    private var byWords by mutableStateOf(true)
    private var reduced by mutableStateOf(false)

    private fun show() = rule.setContent {
        LirixTheme {
            Box(Modifier.fillMaxSize().background(LirixThemeTokens.colors.appBackground)) {
                val at = position
                val exact = remember(at) { { at } }
                HighFidelityKaraokePlayer(
                    lrcText = lrc, plainText = null, playbackPositionMs = at, isPlaying = false, onSeekTo = {},
                    isReducedMotion = reduced, wordPositionMs = exact.takeIf { byWords }, modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    /** How strongly the columns of a line are inked, from 0 (background) to 255. */
    private fun columns(text: String): List<Int> {
        rule.waitForIdle()
        val bounds = rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
        return rule.runOnIdle {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            val background = bitmap.getPixel(view.width - 2, 2) shr 8 and 255
            // Without the accent bar at the start of the row.
            val left = bounds.left.toInt() + 20
            val strength = (left until bounds.right.toInt()).map { x ->
                (bounds.top.toInt() until bounds.bottom.toInt()).maxOf { y -> abs((bitmap.getPixel(x, y) shr 8 and 255) - background) }
            }
            strength.dropWhile { it < 40 }.dropLastWhile { it < 40 }
        }
    }

    private fun halves(text: String = "mmmm mmmm"): Pair<Int, Int> = columns(text).let { it.take(it.size / 2 - 6).max() to it.drop(it.size / 2 + 6).max() }

    @Test
    fun theLineFillsWordByWord() {
        show()
        position = 1_700
        val (sung, waiting) = halves()
        assertTrue("sung $sung, waiting $waiting", sung > waiting * 1.4)
        // Half of the second word: its beginning is lit, its end is not.
        position = 2_200
        val second = columns("mmmm mmmm").let { it.drop(it.size / 2 + 6) }
        assertTrue("$second", second.take(second.size / 3).max() > second.takeLast(second.size / 3).max() * 1.4)
        position = 2_600
        val (first, last) = halves()
        assertEquals(first.toDouble(), last.toDouble(), 6.0)
        // The next line waits for its turn in one shade.
        val (left, right) = halves("nnnn nnnn")
        assertEquals(left.toDouble(), right.toDouble(), 6.0)
    }

    @Test
    fun reducedMotionLightsTheWholeWordAtOnce() {
        reduced = true
        show()
        position = 2_001
        val (first, last) = halves()
        assertEquals(first.toDouble(), last.toDouble(), 6.0)
    }

    @Test
    fun withoutWordTimesOrWithTheSwitchOffTheLineIsLitAsBefore() {
        show()
        position = 1_700
        byWords = false
        val off = columns("mmmm mmmm")
        byWords = true
        lrc = "[00:01.00]mmmm mmmm\n[00:05.00]nnnn nnnn"
        assertEquals(off, columns("mmmm mmmm"))
        // A tag of another text must not dim anything.
        lrc = "[00:01.00]mmmm mmmm\n[re:words/1 8 0@0-400 5@1000-1400]\n[00:05.00]nnnn nnnn"
        assertEquals(off, columns("mmmm mmmm"))
    }

    @Test
    fun theFillFollowsThePlayerBetweenRecompositions() {
        rule.mainClock.autoAdvance = false
        var now = 1_000L
        val clock = { now }
        rule.setContent {
            LirixTheme {
                Box(Modifier.fillMaxSize().background(LirixThemeTokens.colors.appBackground)) {
                    // The player gives the position of line starts only; everything between comes from the clock.
                    HighFidelityKaraokePlayer(lrcText = timed, plainText = null, playbackPositionMs = 1_000, isPlaying = true,
                        onSeekTo = {}, wordPositionMs = clock, modifier = Modifier.fillMaxSize())
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        fun frame(at: Long): Pair<Int, Int> {
            now = at
            rule.mainClock.advanceTimeBy(300)
            return halves()
        }
        val (_, before) = frame(1_700)
        val (first, after) = frame(2_600)
        assertTrue("before $before, after $after", after > before * 1.4)
        assertEquals(first.toDouble(), after.toDouble(), 6.0)
    }
}
