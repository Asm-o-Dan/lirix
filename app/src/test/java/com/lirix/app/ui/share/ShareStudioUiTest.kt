package com.lirix.app.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LirixTheme
import com.lirix.app.ui.wrapped.WrappedFixtures
import com.lirix.app.ui.wrapped.WrappedStoryContent
import com.lirix.app.ui.wrapped.WrappedStoryPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The sharing screen with real rendering: what is chosen in the carousel is what leaves the app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w384dp-h832dp-450dpi")
class ShareStudioUiTest {
    @get:Rule val rule = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private class Outbox(private val works: Boolean = true) : ShareTarget {
        val sent = mutableListOf<List<ImageBitmap>>()
        val saved = mutableListOf<ImageBitmap>()
        override suspend fun send(images: List<ImageBitmap>): Boolean { sent += images; return works }
        override suspend fun save(image: ImageBitmap): Boolean { saved += image; return works }
    }

    private val lyrics = QuotableLyrics(List(12) { "Строка номер ${it + 1} этой песни" }, current = 4)
    private val song = SongCardText("Riptide", "Vance Joy", 204_000)

    private lateinit var view: View

    /** Robolectric never draws a window by itself, and a picture is taken while drawing. */
    private fun drawUntil(timeoutMs: Long, done: () -> Boolean) {
        val screen = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        // Painting every frame in software would take most of the time, and a picture waits 30 frames for its paint.
        rule.waitUntil(timeoutMs) { rule.mainClock.advanceTimeBy(8 * 16L); view.draw(Canvas(screen)); done() }
    }

    private fun label(id: Int) = rule.onNodeWithTag("share-label").assert(hasText(context.getString(id)))

    private fun showSong(outbox: Outbox, lyrics: QuotableLyrics = this.lyrics, quoteFirst: Boolean = true) = rule.setContent {
        view = LocalView.current
        LirixTheme(AppThemeType.GRAPHITE_CHALK) { SongShareStudio(song, SongCardArt.EMPTY, lyrics, quoteFirst, outbox, onClose = {}) }
    }

    @Test fun aSongOpensOnItsLinesAndSendsTheCardInTheChosenFormat() {
        val outbox = Outbox()
        showSong(outbox)
        label(R.string.share_style_lines)
        rule.onNodeWithTag("share-format-CARD").performClick()
        rule.onNodeWithTag("share-send").performClick()
        drawUntil(5_000) { outbox.sent.isNotEmpty() }
        val picture = outbox.sent.single().single()
        assertEquals(1080 to 1350, picture.width to picture.height)
        val pixels = IntArray(picture.width * picture.height).also { picture.readPixels(it) }
        assertTrue("the card is drawn", pixels.toSet().size > 50)
        rule.onNodeWithTag("share-save").performClick()
        drawUntil(5_000) { outbox.saved.isNotEmpty() }
    }

    @Test fun linesAreChosenOnThePageOfTheSong() {
        showSong(Outbox())
        rule.onNodeWithTag("share-pick-lines").performClick()
        rule.onNodeWithTag("share-line-4").assertIsOn()
        rule.onNodeWithTag("share-line-5").assertIsOn()
        rule.onNodeWithTag("share-line-6").assertIsOff().performClick()
        rule.onNodeWithTag("share-line-6").assertIsOn()
        rule.onNodeWithTag("share-line-4").performClick().assertIsOff()
        rule.onNodeWithTag("share-lines-done").performClick()
        rule.onNodeWithTag("share-lines").assertDoesNotExist()
        label(R.string.share_style_lines)
    }

    @Test fun aSongWithoutLyricsHasNoQuoteCard() {
        showSong(Outbox(), QuotableLyrics.NONE)
        label(R.string.share_style_cover)
        rule.onNodeWithTag("share-page-LINES").assertDoesNotExist()
        rule.onNodeWithTag("share-pick-lines").assertDoesNotExist()
    }

    @Test fun aTapOnTheNeighbourBringsItForward() {
        showSong(Outbox(), quoteFirst = false)
        label(R.string.share_style_cover)
        rule.onNodeWithTag("share-page-LINES").performClick()
        rule.waitForIdle()
        label(R.string.share_style_lines)
    }

    @Test fun storiesAreSentOneByOneOrAllTogether() {
        val outbox = Outbox()
        val content = checkNotNull(WrappedStoryContent.of(AnalyticsTimeframe.MONTH, "За 30 дней", WrappedFixtures.rich(), WrappedFixtures.readySound(), true))
        rule.setContent {
            view = LocalView.current
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                ShareStudio("Поделиться", "Итоги", content.slides.map { ShareItem(it.name, it.name) { WrappedStoryPicture(it, content) } }, outbox, onClose = {},
                    allLabel = "Отправить все ${content.slides.size}")
            }
        }
        rule.onNodeWithTag("share-format-CARD").assertDoesNotExist()
        rule.onNodeWithTag("share-send").performClick()
        drawUntil(5_000) { outbox.sent.size == 1 }
        assertEquals(1, outbox.sent.last().size)
        rule.onNodeWithTag("share-all").performClick()
        drawUntil(20_000) { outbox.sent.size == 2 }
        assertEquals(content.slides.size, outbox.sent.last().size)
        assertTrue(outbox.sent.last().all { it.width == 1080 && it.height == 1920 })
    }

    @Test @Config(qualifiers = "ru-w360dp-h592dp-xhdpi") fun everythingFitsASmallPhone() = bothButtonsAreWhole()

    @Test @Config(qualifiers = "ru-w740dp-h360dp-land-xhdpi") fun everythingFitsALandscapePhone() = bothButtonsAreWhole()

    private fun bothButtonsAreWhole() {
        showSong(Outbox())
        val screen = rule.onNodeWithTag("share-studio").fetchSemanticsNode().boundsInRoot
        for (tag in listOf("share-save", "share-send", "share-close", "share-pick-lines", "share-page-LINES")) {
            rule.onNodeWithTag(tag).assertIsDisplayed()
            val bounds = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag $bounds in $screen", bounds.bottom <= screen.bottom && bounds.right <= screen.right && bounds.top >= 0f)
        }
        assertTrue(rule.onNodeWithTag("share-page-LINES").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single().startsWith("Строки"))
    }
}
