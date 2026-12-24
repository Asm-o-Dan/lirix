package com.lirix.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.lirix.app.ui.theme.LirixTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A karaoke row owns its touches, so it must forward the double-tap that toggles Focus Mode. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class KaraokeFocusGestureUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun doubleTapOnLineTogglesFocusAndLongPressStillSeeks() {
        var toggles = 0
        val seeks = mutableListOf<Long>()
        rule.setContent {
            LirixTheme {
                HighFidelityKaraokePlayer(
                    lrcText = "[00:01.00]First line\n[00:05.00]Second line\n[00:09.00]Third line",
                    plainText = null,
                    playbackPositionMs = 1_500L,
                    isPlaying = false,
                    onSeekTo = { seeks += it },
                    isReducedMotion = true,
                    onDoubleTap = { toggles++ },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        rule.onNodeWithText("Second line").performTouchInput { doubleClick() }
        rule.runOnIdle {
            assertEquals(1, toggles)
            assertEquals(emptyList<Long>(), seeks)
        }

        rule.onNodeWithText("Second line").performTouchInput { longClick() }
        rule.runOnIdle {
            assertEquals(1, toggles)
            assertEquals(listOf(5_000L), seeks)
        }
    }
}
