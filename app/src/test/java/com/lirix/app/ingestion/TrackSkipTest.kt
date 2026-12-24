package com.lirix.app.ingestion

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Process
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackSkipTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun mark(title: String = "One", state: Int = PlaybackState.STATE_PLAYING, position: Long = 40_000) =
        SessionMark(title, "Artist", null, state, position)

    @Test fun onlyARealChangeCountsAsAReaction() {
        val before = mark()
        assertFalse("Playback simply went on", mark(position = 41_200).reactedSince(before))
        assertFalse("A pause is not another track", mark(state = PlaybackState.STATE_PAUSED).reactedSince(before))
        assertTrue(mark(title = "Two", position = 0).reactedSince(before))
        assertTrue("The next song is being downloaded", mark(state = PlaybackState.STATE_BUFFERING).reactedSince(before))
        assertTrue("Previous restarts a song that has played for a while", mark(position = 300).reactedSince(before))
    }

    @Test fun positionOfAPlayingSessionRunsWithTheClock() {
        val state = PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 10_000, 1f, 1_000).build()
        val metadata = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "One").build()
        assertEquals(12_000, SessionMark.of(metadata, state, nowMs = 3_000).positionMs)
        assertEquals("One", SessionMark.of(metadata, state, nowMs = 3_000).title)
        val paused = PlaybackState.Builder().setState(PlaybackState.STATE_PAUSED, 10_000, 1f, 1_000).build()
        assertEquals(10_000, SessionMark.of(null, paused, nowMs = 3_000).positionMs)
    }

    @Test fun skipButtonsAreKnownByIconOrByTitle() {
        assertTrue(NotificationSkip.matches(true, "ic_action_next", null))
        assertTrue(NotificationSkip.matches(true, null, "Следующий"))
        assertTrue(NotificationSkip.matches(false, "ic_action_previous", "Назад"))
        assertFalse(NotificationSkip.matches(false, "ic_action_next", "Next"))
        assertFalse(NotificationSkip.matches(true, "ic_action_pause", "Пауза"))
        assertFalse(NotificationSkip.matches(true, null, null))
    }

    @Test fun pressesTheButtonOfTheRightSessionOnly() {
        val playing = MediaSession(context, "playing")
        val other = MediaSession(context, "other")
        fun button(action: String) = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource("android", android.R.drawable.ic_media_play), action,
            PendingIntent.getBroadcast(context, action.hashCode(), Intent("test.$action"), PendingIntent.FLAG_IMMUTABLE)
        ).build()
        fun posted(session: MediaSession, vararg actions: String): StatusBarNotification {
            val notification = Notification.Builder(context, "media").setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
                .apply { actions.forEach { addAction(button(it)) } }.build()
            @Suppress("DEPRECATION")
            return StatusBarNotification("player", "player", 1, null, 0, 0, 0, notification, Process.myUserHandle(), 0L)
        }
        val shade = arrayOf(posted(other, "Next other"), posted(playing, "Previous", "Pause", "Next"))
        fun sent() = shadowOf(context as android.app.Application).broadcastIntents.map { it.action }

        assertTrue(NotificationSkip.press(context, shade, "player", playing.sessionToken, isNext = true))
        assertEquals(listOf("test.Next"), sent())
        assertTrue(NotificationSkip.press(context, shade, "player", playing.sessionToken, isNext = false))
        assertEquals(listOf("test.Next", "test.Previous"), sent())
        assertFalse(NotificationSkip.press(context, shade, "another.player", playing.sessionToken, isNext = true))
        assertFalse(NotificationSkip.press(context, arrayOf(posted(playing, "Pause")), "player", playing.sessionToken, isNext = true))
        playing.release(); other.release()
    }
}
