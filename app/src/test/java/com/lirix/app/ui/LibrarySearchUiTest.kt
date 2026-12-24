package com.lirix.app.ui

import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.hasAnyAncestor
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.library.LibraryExclusions
import com.lirix.app.ui.theme.LirixTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Library search on real rendered Compose (`.sdd/intake/LIRIX_LIBRARY_TEACH_20261107.md` §1): the
 * scope pill («Всё» / one field / «Название +N»), why a row matched with the matched words in bold
 * accent, chord matches opening the player's chords tab, and the query surviving recreation.
 * The database is a real in-memory Room instance.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class LibrarySearchUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun str(id: Int, vararg args: Any): String = rule.activity.getString(id, *args)

    private lateinit var db: AppDatabase
    private lateinit var exclusionPrefsName: String
    private val databaseInstance = AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private val exclusionsInstance = LibraryExclusions::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private var previousDatabase: Any? = null
    private var previousExclusions: Any? = null
    private val queryExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val transactionExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var libraryShown by mutableStateOf(true)

    private val groupa = TrackEntity("search-groupa", "Группа крови", "Кино", album = "Группа крови", sourcePackage = "test", lastPlayedAt = 3_000L)
    private val zvezda = TrackEntity("search-zvezda", "Звезда по имени Солнце", "Кино", album = "Звезда", sourcePackage = "test", lastPlayedAt = 2_000L)
    private val notes = TrackEntity("search-notes", "Пачка сигарет", "Кино", sourcePackage = "test", lastPlayedAt = 1_000L,
        userNotes = "Каподастр на втором ладу", plainLyrics = "Каподастр на втором ладу")
    private val groupaLyrics = "Тёплое место, но улицы ждут отпечатков наших ног"

    @Before fun installLibraryFixtures() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor(queryExecutor).setTransactionExecutor(transactionExecutor).build()
        previousDatabase = databaseInstance.get(null)
        databaseInstance.set(null, db)
        exclusionPrefsName = "library-search-ui-${System.nanoTime()}"
        previousExclusions = exclusionsInstance.get(null)
        exclusionsInstance.set(null, LibraryExclusions(context.getSharedPreferences(exclusionPrefsName, Context.MODE_PRIVATE)))
        runBlocking {
            listOf(groupa, zvezda, notes).forEach { db.musicDao().insertOrUpdateTrack(it) }
            db.lyricsDao().saveLyrics(LyricsCacheEntity(groupa.trackKey, groupaLyrics, null, null, null, "USER:EDIT"))
            db.lyricsDao().saveLyrics(LyricsCacheEntity(zvezda.trackKey, null, null, "Am C Dm G\nAm C Dm G", null, "builtin:amdm"))
            db.lyricsDao().saveLyrics(LyricsCacheEntity(notes.trackKey, notes.userNotes, null, null, notes.userNotes, "note:user"))
        }
    }

    @After fun restoreSingletons() {
        libraryShown = false
        rule.waitForIdle()
        queryExecutor.shutdown()
        transactionExecutor.shutdown()
        assertTrue(queryExecutor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(transactionExecutor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS))
        databaseInstance.set(null, previousDatabase)
        exclusionsInstance.set(null, previousExclusions)
        db.close()
        context.getSharedPreferences(exclusionPrefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private val selected = mutableListOf<String>()
    private val chordMatches = mutableListOf<String>()

    private fun setLibrary(restoration: StateRestorationTester? = null) {
        val content: @androidx.compose.runtime.Composable () -> Unit = {
            if (libraryShown) LirixTheme {
                LibraryScreen(onTrackSelected = { selected += it.trackKey }, onChordsMatchSelected = { chordMatches += it.trackKey })
            }
        }
        if (restoration != null) restoration.setContent(content) else rule.setContent(content)
        waitForText(groupa.title)
    }

    private fun waitForText(text: String, present: Boolean = true, substring: Boolean = false) = rule.waitUntil(5_000) {
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() == present
    }

    private fun search(query: String) = rule.onNode(hasSetTextAction()).performTextReplacement(query)

    private fun scope(): SemanticsNodeInteraction = rule.onNodeWithTag("library-search-scope")

    private fun scopeSays(label: String) = scope().assertIsDisplayed()
        .assert(hasContentDescription(str(R.string.library_search_scope_a11y, label)))

    /** The single text of the excerpt line holding [fragment], with its styles. */
    private fun excerptText(fragment: String): AnnotatedString =
        rule.onNode(hasText(fragment, substring = true), useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].single()

    private fun AnnotatedString.bold(): List<String> =
        spanStyles.filter { it.item.fontWeight == FontWeight.Bold }.map { text.substring(it.start, it.end) }

    @Test fun scopePillReadsAllOneFieldOrFirstPlusAndKeepsTheLastField() {
        setLibrary()
        scopeSays(str(R.string.library_search_scope_all)).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        scope().performClick()
        rule.onNodeWithText(str(R.string.library_search_fields_select_all)).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        // The filter tabs under the menu carry the same words («Аккорды»).
        fun item(field: Int) = rule.onNode(hasText(str(field)) and hasClickAction() and hasAnyAncestor(isPopup()))
        item(R.string.library_search_field_text).assertHeightIsAtLeast(48.dp).performClick()
        item(R.string.library_search_field_chords).performClick()
        val title = str(R.string.library_search_field_title)
        scopeSays(str(R.string.library_search_scope_more, title, 1))
        item(R.string.library_search_field_artist).performClick()
        scopeSays(title)
        // The last selected field cannot be cleared.
        item(R.string.library_search_field_title).assertIsNotEnabled()

        // Only titles are searched now: lyrics words find nothing.
        rule.onNodeWithText(str(R.string.library_search_fields_select_all)).performClick()
        scopeSays(str(R.string.library_search_scope_all))
        item(R.string.library_search_field_text).performClick()
        item(R.string.library_search_field_chords).performClick()
        item(R.string.library_search_field_artist).performClick()
        scopeSays(title)
        scope().performClick() // a second tap closes the menu
        rule.onNodeWithText(str(R.string.library_search_fields_select_all)).assertDoesNotExist()
        search("улицы")
        waitForText(str(R.string.library_no_results))
        waitForText(groupa.title, present = false)
    }

    @Test fun lyricsMatchShowsItsReasonAndTheMatchedWordsAndOpensThePlayer() {
        setLibrary()
        rule.onNodeWithTag("library-match-excerpt").assertDoesNotExist()
        search("УЛИЦЫ")
        waitForText(zvezda.title, present = false)
        waitForText("Тёплое место", substring = true)
        val lyrics = excerptText("Тёплое место")
        // One paragraph: the reason as an inline micro label, then the excerpt with the query in bold.
        assertEquals("ТЕКСТ\u2002$groupaLyrics", lyrics.text)
        assertEquals(listOf("улицы"), lyrics.bold())
        rule.onNodeWithTag("library-match-excerpt")
            .assert(hasContentDescription("${str(R.string.library_search_field_text)}: $groupaLyrics")).assertIsDisplayed()
        rule.onNodeWithText(groupa.title).performClick()
        rule.runOnIdle {
            assertEquals(listOf(groupa.trackKey), selected)
            assertTrue(chordMatches.isEmpty())
        }
    }

    @Test fun personalNotesAreNotFoundAsLyrics() {
        setLibrary()
        search("каподастр")
        waitForText(str(R.string.library_no_results))
        rule.onNodeWithText(notes.title).assertDoesNotExist()
    }

    @Test fun chordMatchShowsTheSequenceAndOpensTheChordsTab() {
        setLibrary()
        search("Am C")
        waitForText(groupa.title, present = false)
        val chords = excerptText("Dm G")
        assertEquals("АККОРДЫ\u2002Am C Dm G Am …", chords.text)
        assertEquals(listOf("Am C"), chords.bold())
        rule.onNodeWithText(zvezda.title).performClick()
        rule.runOnIdle {
            assertEquals(listOf(zvezda.trackKey), chordMatches)
            assertTrue(selected.isEmpty())
        }
    }

    @Test fun titleMatchMarksTheTitleWithoutAnExcerpt() {
        setLibrary()
        search("звезда")
        waitForText(groupa.title, present = false)
        rule.onAllNodesWithTag("library-match-excerpt").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        assertEquals(listOf("Звезда"), excerptText(zvezda.title).bold())
    }

    @Test fun queryAndResultsSurviveRecreation() {
        val restoration = StateRestorationTester(rule)
        setLibrary(restoration)
        rule.onNode(hasSetTextAction()).performTextInput("улицы")
        waitForText(zvezda.title, present = false)
        restoration.emulateSavedInstanceStateRestore()
        rule.onNode(hasSetTextAction()).assertTextContains("улицы")
        waitForText("Тёплое место", substring = true)
        waitForText(zvezda.title, present = false)
    }

    @Test fun removedTracksOpenAsAnEditorialSheet() {
        setLibrary()
        rule.onNodeWithContentDescription(str(R.string.library_track_actions, groupa.title)).performClick()
        rule.onNodeWithText(str(R.string.library_remove)).performClick()
        waitForText(groupa.title, present = false)
        rule.onNodeWithTag("library-tools-button").performClick()
        rule.onNodeWithText(str(R.string.library_removed_title)).performClick()
        rule.onNodeWithTag("library-removed-sheet").assertIsDisplayed()
        rule.onNodeWithText(str(R.string.library_removed_lead)).assertIsDisplayed()
        rule.onNode(hasText(str(R.string.library_removed_kicker).uppercase())).assertIsDisplayed()
        rule.onNodeWithText(groupa.title).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.library_restore)).assertHeightIsAtLeast(48.dp).performClick()
        waitForText(str(R.string.library_removed_empty))
        rule.onNodeWithText(str(R.string.action_close)).assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithTag("library-removed-sheet").assertDoesNotExist()
        waitForText(groupa.title)
    }
}
