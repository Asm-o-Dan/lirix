package com.lirix.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.IntentCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.analytics.ListeningIntervals
import com.lirix.app.feature.MusicFeatureEngine
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LibrarySnapshot
import com.lirix.app.storage.ListeningSessionEntity
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.transfer.LibraryFiles
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.library.LibraryExclusions
import com.lirix.app.ui.settings.PhoneLibrary
import com.lirix.app.ui.settings.SettingsContent
import com.lirix.app.ui.theme.LirixTheme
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Settings → «Перенос библиотеки» on a real database: from one phone to a file and from the file to another phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class LibraryTransferUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val uri = Uri.parse("content://test.documents/Lirix.lirix")
    private val databaseInstance = AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private val exclusionsInstance = LibraryExclusions::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private var previousDatabase: Any? = null
    private var previousExclusions: Any? = null
    private val previousLanguage = LirixStrings.currentLanguage
    private val opened = mutableListOf<AppDatabase>()
    private val queries = Executors.newSingleThreadExecutor()
    private val transactions = Executors.newSingleThreadExecutor()
    private lateinit var exclusions: LibraryExclusions

    /** The system picker: it answers at once with the same document. */
    private val picker = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                assertTrue(contract is ActivityResultContracts.CreateDocument || contract is ActivityResultContracts.OpenDocument)
                @Suppress("UNCHECKED_CAST") dispatchResult(requestCode, uri as O)
            }
        }
    }

    @Before fun setUp() {
        previousDatabase = databaseInstance.get(null)
        previousExclusions = exclusionsInstance.get(null)
        exclusions = LibraryExclusions(context.getSharedPreferences("transfer-${System.nanoTime()}", Context.MODE_PRIVATE))
        exclusionsInstance.set(null, exclusions)
        LirixStrings.currentLanguage = InterfaceLanguage.RU
    }

    @After fun tearDown() {
        queries.shutdown(); transactions.shutdown()
        assertTrue(queries.awaitTermination(5, TimeUnit.SECONDS) && transactions.awaitTermination(5, TimeUnit.SECONDS))
        databaseInstance.set(null, previousDatabase)
        exclusionsInstance.set(null, previousExclusions)
        LirixStrings.currentLanguage = previousLanguage
        opened.forEach { it.close() }
    }

    private fun phone(): AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .allowMainThreadQueries().setQueryExecutor(queries).setTransactionExecutor(transactions).build().also { opened += it }

    private fun track(key: String, notes: String = "") = TrackEntity(key, "Песня $key", "Группа", sourcePackage = "player", playCount = 2, userNotes = notes)

    private fun settings() = StateRestorationTester(rule).apply {
        setContent { CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) { LirixTheme { SettingsContent(onBack = null) } } }
        rule.onNodeWithTag("settings-transfer").performScrollTo().performClick()
        rule.onNodeWithTag("library-transfer").assertIsDisplayed()
    }

    private fun waitFor(tag: String) = rule.waitUntil(5_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theLibraryIsSavedToTheChosenFile() {
        val db = phone(); databaseInstance.set(null, db)
        runBlocking {
            db.musicDao().insertOrUpdateTrack(track("a", "Каподастр"))
            db.musicDao().insertOrUpdateTrack(track("b"))
            exclusions.remove("b")
        }
        val file = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStream(uri, file)
        settings()
        waitForEnabledSave()
        rule.onNodeWithTag("transfer-save").performClick()
        waitFor("transfer-message")
        rule.onNodeWithTag("transfer-message").assertTextContains("Сохранено", substring = true)
        val saved = LibraryFiles.read(ByteArrayInputStream(file.toByteArray()))
        assertEquals("android", saved.origin)
        assertEquals("Каподастр", saved.data.tracks.single { it.trackKey == "a" }.userNotes)
        assertEquals(listOf("b"), saved.data.hiddenTracks)
    }

    private fun waitForEnabledSave() = rule.waitUntil(5_000) {
        rule.onAllNodesWithTag("transfer-save").fetchSemanticsNodes().any { androidx.compose.ui.semantics.SemanticsProperties.Disabled !in it.config }
    }

    @Test fun aFileIsAddedAfterAPreviewThatSurvivesATurnedScreen() {
        val db = phone(); databaseInstance.set(null, db)
        runBlocking {
            db.musicDao().insertOrUpdateTrack(track("a", "Заметка здесь"))
            db.lyricsDao().saveLyrics(LyricsCacheEntity("a", "Слова отсюда", null, null, null, "USER:EDIT", 5))
        }
        val file = ByteArrayOutputStream()
        LibraryFiles.write(LibrarySnapshot(tracks = listOf(track("a", "Заметка там"), track("b"), track("c")), hiddenTracks = listOf("c"),
            lyrics = listOf(LyricsCacheEntity("a", "Слова из файла", null, "Am", null, "USER:EDIT", 6))), LibraryFiles.COMPUTER, file)
        shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(file.toByteArray()))
        val screen = settings()
        rule.onNodeWithTag("transfer-open").performScrollTo().performClick()
        waitFor("transfer-conflicts")
        rule.onNodeWithTag("transfer-conflicts").assertTextContains("Песня a — Группа")
        rule.onNodeWithTag("transfer-keep-own").assertIsSelected()
        rule.onNodeWithTag("transfer-take-file").performScrollTo().performClick()
        assertEquals("Nothing is written yet", 1, runBlocking { db.musicDao().getAllTracks().size })

        screen.emulateSavedInstanceStateRestore()
        rule.onNodeWithTag("transfer-take-file").assertIsSelected()
        rule.onNodeWithTag("transfer-add").performClick()
        waitFor("transfer-done")
        runBlocking {
            assertEquals("Слова из файла", db.lyricsDao().getLyrics("a")!!.plainLyrics)
            assertEquals("Слова из файла", db.musicDao().getTrackByKey("a")!!.plainLyrics)
            assertTrue(db.musicDao().getTrackByKey("a")!!.userNotes.run { contains("Заметка здесь") && contains("Заметка там") })
            assertEquals(3, db.musicDao().getAllTracks().size)
        }
        assertEquals("Removed on the other device, removed here", setOf("c"), exclusions.removed.value)
        rule.onNodeWithTag("transfer-done").performClick()
        rule.onAllNodesWithTag("library-transfer").assertCountEquals(0)
    }

    @Test fun aWrongFileIsExplainedAndTheLibraryStays() {
        val db = phone(); databaseInstance.set(null, db)
        runBlocking { db.musicDao().insertOrUpdateTrack(track("a")) }
        shadowOf(context.contentResolver).registerInputStream(uri, "просто текст".byteInputStream())
        settings()
        rule.onNodeWithTag("transfer-open").performScrollTo().performClick()
        waitFor("transfer-message")
        rule.onNodeWithTag("transfer-message").assertTextContains("Это не файл библиотеки Lirix.")
        assertEquals(1, runBlocking { db.musicDao().getAllTracks().size })
    }

    @Test fun theFileIsHandedToTheShareSheet() {
        val db = phone(); databaseInstance.set(null, db)
        runBlocking { db.musicDao().insertOrUpdateTrack(track("a")) }
        settings()
        waitForEnabledSave()
        rule.onNodeWithTag("transfer-share").performScrollTo().performClick()
        var started: Intent? = null
        rule.waitUntil(5_000) { started = started ?: shadowOf(rule.activity).nextStartedActivity; started != null }
        assertEquals(Intent.ACTION_CHOOSER, started!!.action)
        val send = IntentCompat.getParcelableExtra(started!!, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("${context.packageName}.fileprovider", IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java)!!.authority)
        val file = context.cacheDir.resolve("library").listFiles()!!.single()
        assertEquals("a", file.inputStream().use { LibraryFiles.read(it) }.data.tracks.single().trackKey)
    }

    /** The recorder writes whole rows it read before: while a file is added it has to wait. */
    @Test fun listeningGoesOnWhileAFileIsAdded(): Unit = runBlocking {
        val db = phone(); val dao = db.musicDao()
        val engine = MusicFeatureEngine(dao, db.lyricsDao())
        val wall = 1_700_000_000_000L
        val key = engine.recordPlaybackSignal("Song", "Band", sourcePackage = "player", playbackState = "PLAYING", timestamp = wall, monotonicMs = 0)!!.trackKey
        engine.updateActiveSessionProgress("player", 10_000, wall + 10_000, 10_000)
        val file = LibrarySnapshot(tracks = listOf(TrackEntity(key, "Song", "Band", sourcePackage = "desktop", playCount = 1, totalDurationMs = 60_000, userNotes = "С компьютера")),
            sessions = listOf(ListeningSessionEntity(trackKey = key, sourcePackage = "desktop", startTimeMs = 1_000_000, endTimeMs = 1_060_000, durationMs = 60_000)))
        assertEquals(1, PhoneLibrary(db, exclusions).add(file, false).newSessions)
        engine.updateActiveSessionProgress("player", 20_000, wall + 20_000, 20_000)
        val track = dao.getTrackByKey(key)!!
        assertEquals("С компьютера", track.userNotes)
        assertEquals(80_000L, track.totalDurationMs)
        assertEquals(2, track.playCount)
        val current = dao.getAllSessions().single { it.sourcePackage == "player" }
        assertEquals(20_000L, current.durationMs)
        assertEquals(1, ListeningIntervals.read(current).size)
        assertNull("Nothing to hide", exclusions.removed.value.firstOrNull())
    }
}
