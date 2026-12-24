package com.lirix.app.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The mini-player and the player header show one cover at one step and start reading it together. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class AlbumArtSharedLoadTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @After fun forget() = AlbumArtBitmapCache.clear()

    @Test fun aCoverReadByANeighbourInTheMeantimeIsShown() {
        val path = "/covers/only-in-the-cache.jpg"
        val cover = ImageBitmap(8, 8)
        var shown: ImageBitmap? = null
        rule.setContent {
            shown = rememberAlbumArtBitmap(path, 40.dp)
            // Lands after this composition found the cache empty and before its own reading starts:
            // the effects of a composition run only when all of it is done.
            AlbumArtBitmapCache.put(path, 40, cover)
        }
        rule.waitForIdle()
        assertSame(cover, shown)
    }
}
