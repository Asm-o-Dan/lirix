package com.lirix.app.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.classifier.SharedMediaPayload
import com.lirix.app.feature.MusicFeatureEngine
import com.lirix.app.ingestion.LivePlaybackSnapshot
import com.lirix.app.ingestion.MediaSessionCollector
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.library.LibraryExclusions
import com.lirix.app.ui.theme.LirixTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Turning the phone must not lose what the user opened or wrote. The whole app on a real in-memory database. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class TurnedScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun str(id: Int): String = rule.activity.getString(id)

    private lateinit var db: AppDatabase
    private val databaseInstance = AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private val exclusionsInstance = LibraryExclusions::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private var previousDatabase: Any? = null
    private var previousExclusions: Any? = null
    private var previousProxy: ProxySelector? = null
    private val queries = Executors.newSingleThreadExecutor()
    private val transactions = Executors.newSingleThreadExecutor()
    private var shown by mutableStateOf(true)
    private var payload by mutableStateOf<SharedMediaPayload?>(null)

    @Suppress("UNCHECKED_CAST")
    private val live = MediaSessionCollector::class.java.getDeclaredField("_livePlaybackFlow")
        .apply { isAccessible = true }.get(null) as MutableStateFlow<LivePlaybackSnapshot?>

    private fun song(title: String, artist: String, playedAt: Long, notes: String = "") = TrackEntity(
        MusicFeatureEngine.computeTrackKey(title, artist, ""), title, artist, sourcePackage = "test", lastPlayedAt = playedAt, userNotes = notes
    )
    private val paused = song("Песня на паузе", "Первый", 3_000L, notes = "Каподастр на втором ладу")
    private val other = song("Другая песня", "Второй", 2_000L)

    @Before fun setUp() {
        // The player looks lyrics up by itself: here every request is refused at once.
        previousProxy = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI?) = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 9)))
            override fun connectFailed(uri: URI?, address: SocketAddress?, error: IOException?) = Unit
        })
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "${context.packageName}/com.lirix.app.ingestion.NotificationListener")
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor(queries).setTransactionExecutor(transactions).build()
        previousDatabase = databaseInstance.get(null)
        databaseInstance.set(null, db)
        previousExclusions = exclusionsInstance.get(null)
        exclusionsInstance.set(null, LibraryExclusions(context.getSharedPreferences("turned-${System.nanoTime()}", Context.MODE_PRIVATE)))
        runBlocking {
            listOf(paused, other).forEach { db.musicDao().insertOrUpdateTrack(it) }
            db.lyricsDao().saveLyrics(LyricsCacheEntity(paused.trackKey, "Старые слова", null, "Am C G", paused.userNotes, "LRCLIB"))
        }
        live.value = LivePlaybackSnapshot("test", paused.title, paused.artist, isPlaying = false, basePositionMs = 5_000L, lastPositionUpdateTimeMs = 0L, durationMs = 200_000L)
    }

    @After fun tearDown() {
        shown = false
        rule.waitForIdle()
        live.value = null
        queries.shutdown(); transactions.shutdown()
        assertTrue(queries.awaitTermination(5, TimeUnit.SECONDS) && transactions.awaitTermination(5, TimeUnit.SECONDS))
        databaseInstance.set(null, previousDatabase)
        exclusionsInstance.set(null, previousExclusions)
        ProxySelector.setDefault(previousProxy)
        db.close()
    }

    private fun start(): StateRestorationTester = StateRestorationTester(rule).apply {
        setContent {
            if (shown) LirixTheme { AppScaffold(initialSharedPayload = payload, onSharedPayloadConsumed = { payload = null }) }
        }
    }

    private fun waitForText(text: String) = rule.waitUntil(5_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun savedNotesAreShownInThePlayerAndNotReplacedByTheFirstLetter() {
        val screen = start()
        rule.onNodeWithText(str(R.string.karaoke_mode_notes)).performClick()
        waitForText(paused.userNotes)
        screen.emulateSavedInstanceStateRestore()
        waitForText(paused.userNotes)
        rule.onNodeWithTag("notes-editor").performTextInput("!")
        // Whatever the database reports now, the text being typed stays.
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodesWithText("${paused.userNotes}!").fetchSemanticsNodes().size + rule.onAllNodesWithText("!${paused.userNotes}").fetchSemanticsNodes().size)
    }

    /** The header of the player is one button named after the song. */
    private fun inPlayer(track: TrackEntity) = rule.onAllNodesWithContentDescription(rule.activity.getString(R.string.player_track_info_a11y, track.title, track.artist))
    private fun waitForPlayer(track: TrackEntity) = rule.waitUntil(5_000) { inPlayer(track).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theSongOpenedFromTheLibraryStaysOpenAndKeepsItsOwnClock() {
        val screen = start()
        waitForPlayer(paused)
        rule.onNodeWithTag("player-collapse").performClick()
        waitForText(other.title)
        rule.onAllNodesWithText(other.title).onFirst().performClick()
        waitForPlayer(other)
        inPlayer(paused).assertCountEquals(0)
        // 3:20 belongs to the paused song.
        rule.onNodeWithText("3:20").assertDoesNotExist()
        screen.emulateSavedInstanceStateRestore()
        waitForPlayer(other)
        inPlayer(paused).assertCountEquals(0)
    }

    @Test fun sharedLyricsWaitForAChoiceAndAreSavedOnceWithoutLosingTheChords() {
        payload = SharedMediaPayload.LyricsText("Новые слова\nот самого слушателя")
        val screen = start()
        waitForText(str(R.string.share_attach_title))
        screen.emulateSavedInstanceStateRestore()
        rule.onNodeWithText(str(R.string.share_attach_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.share_attach_action)).performClick()
        rule.waitUntil(5_000) { runBlocking { db.lyricsDao().getLyrics(paused.trackKey)?.plainLyrics?.startsWith("Новые") == true } }
        val saved = runBlocking { db.lyricsDao().getLyrics(paused.trackKey)!! }
        assertEquals("Am C G", saved.chordsAmDm)
        assertEquals(paused.userNotes, saved.userNotes)
        assertTrue(saved.provider.startsWith("USER:"))
        screen.emulateSavedInstanceStateRestore()
        rule.onNodeWithText(str(R.string.share_attach_title)).assertDoesNotExist()
        assertNull(payload)
    }

    @Test fun theActivityAnswersAnIntentOnce() {
        val send = Intent(context, com.lirix.app.MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "Первая строка\nВторая строка\nТретья строка")
        fun received(activity: com.lirix.app.MainActivity) =
            com.lirix.app.MainActivity::class.java.getDeclaredField("sharedPayload\$delegate").apply { isAccessible = true }
                .get(activity).let { (it as androidx.compose.runtime.State<*>).value }
        val first = org.robolectric.Robolectric.buildActivity(com.lirix.app.MainActivity::class.java, send).create()
        assertTrue(received(first.get()) is SharedMediaPayload.LyricsText)
        val state = android.os.Bundle()
        first.start().resume().saveInstanceState(state)
        val second = org.robolectric.Robolectric.buildActivity(com.lirix.app.MainActivity::class.java, send).create(state)
        assertNull(received(second.get()))
        val fromRecents = Intent(send).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertNull(received(org.robolectric.Robolectric.buildActivity(com.lirix.app.MainActivity::class.java, fromRecents).create().get()))
    }
}
