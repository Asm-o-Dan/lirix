package com.lirix.app.ingestion

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Binder
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.diagnostics.DiagnosticLog
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Telegram before 13.3 on MIUI and HyperOS publishes the same song in two sessions: its own one and
 * the one Android makes for the old RemoteControlClient. The second one lists ⏮ and ⏭ among its
 * actions and accepts the commands, but nothing listens to them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EmptySessionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = mock(MediaSessionManager::class.java)
    /** Commands that reached the player's side of each session, in order. */
    private val received = HashMap<MediaSession.Token, MutableList<String>>()

    @Before fun setUp() {
        MediaSessionCollector.resetInstanceForTesting()
        MediaSessionCollector.appContext = context
        MediaSessionCollector.sessionManager = manager
    }

    @After fun tearDown() {
        MediaSessionCollector.resetInstanceForTesting()
        MediaSessionCollector.sessionManager = null
        MediaSessionCollector.skipReactionMs = 2_500
        MediaSessionCollector.skipRetryMs = 1_500
    }

    /** A real controller; only the player's side of the binder is a stand-in that writes down what it was told. */
    private fun session(tag: String, actions: Long, player: String = TELEGRAM): MediaController {
        val commands = CopyOnWriteArrayList<String>()
        val identity = Binder()
        val side = Class.forName("android.media.session.ISessionController")
        val binder = Proxy.newProxyInstance(side.classLoader, arrayOf(side)) { proxy, method, args ->
            when (method.name) {
                "asBinder" -> identity
                "getTag" -> tag
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> tag
                else -> {
                    commands += method.name
                    when (method.returnType) {
                        Boolean::class.javaPrimitiveType -> true
                        Int::class.javaPrimitiveType -> 0
                        Long::class.javaPrimitiveType -> 0L
                        else -> null
                    }
                }
            }
        }
        val token = MediaSession.Token::class.java.getDeclaredConstructor(Int::class.javaPrimitiveType, side)
            .apply { isAccessible = true }.newInstance(10_001, binder)
        received[token] = commands
        return MediaController(context, token).also {
            shadowOf(it).setPackageName(player)
            shadowOf(it).setMetadata(song("Song"))
            shadowOf(it).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 30_000, 1f).setActions(actions).build())
        }
    }

    private fun song(title: String) = MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, "Band").build()
    private fun askedOf(session: MediaController) = received.getValue(session.sessionToken).filter { it in setOf("next", "previous", "sendMediaButton") }

    private val basic = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
    private fun real() = session("telegramAudioPlayer", basic or PlaybackState.ACTION_SEEK_TO)
    private fun empty() = session("MediaSessionHelper-$TELEGRAM", basic or PlaybackState.ACTION_STOP)

    @Test fun skipGoesToTheSessionThatListens() {
        val real = real()
        val empty = empty()
        // The session registered last comes first in the system's list.
        `when`(manager.getActiveSessions(any())).thenReturn(listOf(empty, real))

        MediaSessionCollector.skipToNext()
        MediaSessionCollector.skipToPrevious()

        assertEquals(listOf("next", "previous"), askedOf(real).take(2))
        assertEquals(emptyList<String>(), askedOf(empty))
    }

    @Test fun aPlayerWithOnlyTheOldSessionKeepsIt() {
        val old = empty()
        val another = session("other.player", basic, player = "other.player")
        assertEquals(listOf(old, another), EmptySessions.dropFrom(listOf(old, another)))
        val silent = session("telegramAudioPlayer", 0).also { shadowOf(it).setPlaybackState(null) }
        assertEquals("A session that shows nothing does not replace it", listOf(old, silent), EmptySessions.dropFrom(listOf(old, silent)))
    }

    @Test fun anyOtherWayIsTriedBeforeGivingUpAndTheReportTellsIt(): Unit = runBlocking {
        val real = real()
        `when`(manager.getActiveSessions(any())).thenReturn(listOf(empty(), real))
        startCollector()
        val refusal = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { MediaSessionCollector.skipRefusals.first() } }

        MediaSessionCollector.skipToNext()

        assertEquals(SkipRefusal(TELEGRAM, isNext = true), refusal.await())
        assertEquals("next", askedOf(real).first())
        assertTrue(askedOf(real).toString(), "sendMediaButton" in askedOf(real))
        val report = DiagnosticLog.notes().single().lines
        assertTrue(report.toString(), report.first().startsWith("Next in $TELEGRAM"))
        assertTrue(report.toString(), report.any { "MediaSessionHelper-$TELEGRAM" in it && "empty, ignored" in it })
        assertTrue(report.toString(), report.any { "telegramAudioPlayer" in it && "can next previous seek" in it && "asked first" in it })
        assertTrue(report.toString(), "Command: no reaction" in report && "Notification button: not found" in report && "Headset key: no reaction" in report)
        assertFalse("The song is never named", report.any { "Song" in it || "Band" in it })
    }

    @Test fun aChangeInAnySessionOfThePlayerIsAReaction() {
        val asked = real()
        val twin = session("MusicService", 0)
        val before = listOf(asked, twin).associate { it.sessionToken to SessionMark.of(it) }
        fun switched(vararg now: MediaController) = MediaSessionCollector.switchedSession(now.toList(), before, asked.sessionToken)
        assertNull("Nothing happened yet", switched(asked, twin))
        assertNull("One more session with the same song is not another song", switched(asked, twin, session("new", 0)))
        shadowOf(twin).setMetadata(song("Next song"))
        assertSame(twin, switched(asked, twin))
        val fresh = session("new", 0)
        assertSame("The player opened a new session instead of the old one", fresh, switched(fresh))
    }

    private fun startCollector() {
        MediaSessionCollector.getInstance(context)
        MediaSessionCollector.sessionManager = manager
        MediaSessionCollector.skipReactionMs = 300
        MediaSessionCollector.skipRetryMs = 200
        DiagnosticLog.clear()
    }

    private companion object {
        const val TELEGRAM = "org.telegram.messenger"
    }
}
