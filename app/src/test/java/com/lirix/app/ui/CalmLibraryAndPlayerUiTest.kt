package com.lirix.app.ui

import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsSelected
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lirix.app.R
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.components.EditLyricsDialog
import com.lirix.app.ui.components.PlayerContextOverflow
import com.lirix.app.ui.library.LibraryExclusions
import com.lirix.app.ui.theme.LirixTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * ROADMAP A2 / A3 acceptance on real rendered Compose (Robolectric): calm library header and
 * filters, durable removal with Undo, single "Sync" CTA for untimed lyrics, Edit / Copy in "⋮",
 * and the lyrics editor's single completion action with an unsaved-changes guard.
 * Physical-device checks are tracked separately (NOT RUN in this suite).
 */
@RunWith(RobolectricTestRunner::class)
// Real text metrics: LEGACY graphics reports placeholder glyph widths, so clipping checks need NATIVE.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = CalmLibraryAndPlayerUiTest.EN_PORTRAIT)
class CalmLibraryAndPlayerUiTest {
    companion object {
        const val EN_PORTRAIT = "en-w360dp-h780dp-xhdpi"
        const val RU_PORTRAIT = "ru-w360dp-h780dp-xhdpi"
        const val RU_LANDSCAPE = "ru-w780dp-h360dp-land-xhdpi"
        const val RU_NARROW = "ru-w320dp-h640dp-xhdpi"
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun str(id: Int, vararg args: Any): String = rule.activity.getString(id, *args)

    // ---- Library fixtures: an in-memory Room database and a fresh exclusions store ----------

    private lateinit var db: AppDatabase
    private lateinit var exclusionPrefsName: String
    private val databaseInstance = AppDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private val exclusionsInstance = LibraryExclusions::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private var previousDatabase: Any? = null
    private var previousExclusions: Any? = null

    private val groupa = TrackEntity("calm-groupa", "Группа крови", "Кино", album = "Группа крови", sourcePackage = "test", lastPlayedAt = 3_000L)
    private val zvezda = TrackEntity("calm-zvezda", "Звезда по имени Солнце", "Кино", sourcePackage = "test", lastPlayedAt = 2_000L)
    private val kukushka = TrackEntity("calm-kukushka", "Кукушка", "Кино", sourcePackage = "test", lastPlayedAt = 1_000L)
    private val notesOnly = TrackEntity("calm-notes", "Пачка сигарет", "Кино", sourcePackage = "test", lastPlayedAt = 500L,
        userNotes = "Каподастр 2", plainLyrics = "Каподастр 2")
    private val groupaLyrics = "Тёплое место, но улицы ждут отпечатков наших ног"

    // Own Room executors so teardown can wait for in-flight Flow queries before closing the DB.
    private val queryExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val transactionExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    /** The library stays composed (and collecting Room flows) until teardown removes it. */
    private var libraryShown by mutableStateOf(true)

    @Before fun installLibraryFixtures() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(queryExecutor)
            .setTransactionExecutor(transactionExecutor)
            .build()
        previousDatabase = databaseInstance.get(null)
        databaseInstance.set(null, db)
        exclusionPrefsName = "calm-library-ui-${System.nanoTime()}"
        previousExclusions = exclusionsInstance.get(null)
        exclusionsInstance.set(null, LibraryExclusions(context.getSharedPreferences(exclusionPrefsName, Context.MODE_PRIVATE)))
        runBlocking {
            listOf(groupa, zvezda, kukushka, notesOnly).forEach { db.musicDao().insertOrUpdateTrack(it) }
            // Lyrics edited after the track row was written live only in the cache (editor / studio / Teach Mode).
            db.lyricsDao().saveLyrics(LyricsCacheEntity(groupa.trackKey, groupaLyrics, null, null, null, "USER:EDIT"))
            db.lyricsDao().saveLyrics(LyricsCacheEntity(kukushka.trackKey, null, "[00:01.00]Песен ещё ненаписанных", null, null, "LRCLIB"))
            db.lyricsDao().saveLyrics(LyricsCacheEntity(notesOnly.trackKey, "Каподастр 2", null, null, "Каподастр 2", "note:user"))
        }
    }

    @After fun restoreSingletons() {
        // The compose rule destroys the activity only after @After: dispose the library first so its
        // Room flows stop, then drain queries already running, and only then close the database.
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

    private fun setLibrary() {
        rule.setContent { if (libraryShown) LirixTheme { LibraryScreen() } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText(groupa.title).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForTrack(title: String, present: Boolean) = rule.waitUntil(5_000) {
        rule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() == present
    }

    private fun storedExclusions() =
        LibraryExclusions(context.getSharedPreferences(exclusionPrefsName, Context.MODE_PRIVATE)).removed.value

    private fun SemanticsNodeInteraction.assertTouchTarget(): SemanticsNodeInteraction =
        assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    // ---- A2: library ---------------------------------------------------------------------------

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun libraryHeaderIsTitleSearchAndFilterTabsWithToolsInTheMenu() = libraryHeaderChecks()

    @Test @Config(qualifiers = RU_LANDSCAPE)
    fun libraryHeaderStaysCalmInLandscape() = libraryHeaderChecks()

    @Test
    fun libraryHeaderIsCalmInEnglish() = libraryHeaderChecks()

    private fun libraryHeaderChecks() {
        setLibrary()
        val search = rule.onNode(hasSetTextAction()).assertIsDisplayed().assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        val tools = rule.onNodeWithTag("library-tools-button").assertIsDisplayed().assertTouchTarget()
        // Title row: the place, what is listed, how many and the tools; the filters are tabs under the search.
        val segment = rule.onNodeWithText(str(R.string.library_segment_tracks)).assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        val filter = rule.onNodeWithTag("library-filter-ALL").assertHeightIsAtLeast(48.dp).assertIsSelected().getUnclippedBoundsInRoot()
        assertTrue(segment.bottom <= search.top + 1.dp && search.bottom <= filter.top + 1.dp)
        assertEquals(filter.top.value, rule.onNodeWithTag("library-filter-FAVORITES").assertExists().getUnclippedBoundsInRoot().top.value, 1f)
        rule.onNodeWithContentDescription("${str(R.string.library_segment_tracks)}: 4").assertExists()
        rule.onNodeWithText(str(R.string.library_removed_title)).assertDoesNotExist()
        rule.onNodeWithText(str(R.string.library_blacklist_button)).assertDoesNotExist()
        // Excerpt of a lyrics match is shown only for a non-empty query.
        rule.onNodeWithText(groupaLyrics, substring = true).assertDoesNotExist()

        tools.performClick()
        rule.onNodeWithText(str(R.string.library_removed_title)).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText(str(R.string.library_blacklist_button)).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("library-menu-settings").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun lyricsExcerptAppearsOnlyWhileSearching() {
        setLibrary()
        rule.onNodeWithText("Тёплое место", substring = true).assertDoesNotExist()
        rule.onNode(hasSetTextAction()).performTextInput("улицы")
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Тёплое место", substring = true).fetchSemanticsNodes().isNotEmpty() }
        waitForTrack(zvezda.title, present = false)
        rule.onNodeWithContentDescription(str(R.string.library_clear_search)).assertTouchTarget().performClick()
        waitForTrack(zvezda.title, present = true)
        rule.onNodeWithText("Тёплое место", substring = true).assertDoesNotExist()
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun offlineFilterKeepsSavedLyricsAndChordsOnlyAndBadgesFollowTheCache() {
        setLibrary()
        // Badges reflect the lyrics cache, not only the track row.
        rule.onNode(hasText(str(R.string.badge_lyrics))).assertExists()
        rule.onNode(hasText(str(R.string.badge_synced))).assertExists()
        rule.onNodeWithTag("library-filter-OFFLINE").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        waitForTrack(zvezda.title, present = false)
        rule.onNodeWithText(groupa.title).assertExists()
        rule.onNodeWithText(kukushka.title).assertExists()
        // Personal notes alone are not offline lyrics.
        rule.onNodeWithText(notesOnly.title).assertDoesNotExist()
        rule.onNodeWithContentDescription("${str(R.string.library_segment_tracks)}: 2").assertExists()
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun trackMenuTogglesFavoriteAndRemovalIsDurableWithUndoAndRestore() {
        setLibrary()
        val actions = str(R.string.library_track_actions, groupa.title)
        rule.onNodeWithContentDescription(actions).assertTouchTarget().performClick()
        rule.onNodeWithText(str(R.string.action_add_favorite)).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText(str(R.string.library_remove)).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText(str(R.string.action_add_favorite)).performClick()
        rule.waitUntil(5_000) { runBlocking { db.musicDao().getTrackByKey(groupa.trackKey)?.isFavorite == true } }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithContentDescription(str(R.string.action_favorite)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithContentDescription(actions).performClick()
        rule.onNodeWithText(str(R.string.action_remove_favorite)).assertIsDisplayed()

        // TalkBack exposes the same commands as custom actions on the row.
        val row = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and hasAnyDescendant(hasText(groupa.title)))
        val labels = row.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }
        assertEquals(listOf(str(R.string.action_remove_favorite), str(R.string.library_remove)), labels)

        // Removal: durable exclusion + Snackbar with Undo.
        rule.onNodeWithText(str(R.string.library_remove)).performClick()
        waitForTrack(groupa.title, present = false)
        assertTrue(groupa.trackKey in storedExclusions())
        rule.waitUntil(5_000) { rule.onAllNodesWithText(str(R.string.action_undo)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(str(R.string.library_removed_message, groupa.title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.action_undo)).performClick()
        waitForTrack(groupa.title, present = true)
        assertFalse(groupa.trackKey in storedExclusions())
        // History, lyrics and the favorite survive removal + undo.
        runBlocking {
            assertTrue(db.musicDao().getTrackByKey(groupa.trackKey)!!.isFavorite)
            assertEquals(groupaLyrics, db.lyricsDao().getLyrics(groupa.trackKey)?.plainLyrics)
        }

        // Removal again, then restore from "⋮ → Removed from library".
        rule.onNodeWithContentDescription(actions).performClick()
        rule.onNodeWithText(str(R.string.library_remove)).performClick()
        waitForTrack(groupa.title, present = false)
        rule.onNodeWithTag("library-tools-button").performClick()
        rule.onNodeWithText(str(R.string.library_removed_title)).performClick()
        rule.onNodeWithText(groupa.title).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.action_close)).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText(str(R.string.library_restore)).assertHeightIsAtLeast(48.dp).performClick()
        rule.waitUntil(5_000) { groupa.trackKey !in storedExclusions() }
        rule.waitUntil(5_000) { rule.onAllNodesWithText(str(R.string.library_removed_empty)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(str(R.string.library_removed_empty)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.action_close)).performClick()
        waitForTrack(groupa.title, present = true)
    }

    // ---- A3: player reading surface --------------------------------------------------------

    private val untimedLyrics = "Первая строка\nВторая строка"

    /** Every line fits the laid-out text box and the box fits its container: nothing is cut off. */
    private fun assertTextNotClipped(text: String, container: androidx.compose.ui.geometry.Rect) {
        val node = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        assertTrue(node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true)
        val layout = layouts.single()
        val details = "\"$text\": size=${layout.size}, lines=${layout.lineCount}, box=${node.boundsInRoot}, container=$container"
        assertFalse("Height overflow $details", layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines)
        for (line in 0 until layout.lineCount) {
            val lineWidth = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue("Line $line is wider than its box: $details", lineWidth <= layout.size.width + 1f)
        }
        val box = node.boundsInRoot
        assertTrue("Text box leaves its container: $details",
            box.left >= container.left - 1f && box.right <= container.right + 1f &&
                box.top >= container.top - 1f && box.bottom <= container.bottom + 1f)
    }

    private fun assertSyncCtaFits() {
        rule.onNodeWithText(str(R.string.lyrics_unsynced_badge)).assertIsDisplayed()
        val cta = rule.onNodeWithTag("player-sync-cta").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val header = rule.onNodeWithTag("player-untimed-header").fetchSemanticsNode().boundsInRoot
        val ctaBounds = cta.fetchSemanticsNode().boundsInRoot
        assertTextNotClipped(str(R.string.action_sync), ctaBounds)
        assertTextNotClipped(str(R.string.lyrics_unsynced_badge), header)
        assertTrue("CTA leaves the header: cta=$ctaBounds header=$header",
            ctaBounds.right <= header.right + 1f && ctaBounds.left >= header.left - 1f)
        // Edit and Copy are no longer inline; the old "Studio" button is gone.
        rule.onNodeWithContentDescription(str(R.string.action_edit_lyrics)).assertDoesNotExist()
        rule.onNodeWithContentDescription(str(R.string.action_copy)).assertDoesNotExist()
        rule.onNodeWithText(str(R.string.player_studio)).assertDoesNotExist()
        rule.onAllNodesWithText(str(R.string.action_sync)).assertCountEqualsOne()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountEqualsOne() =
        assertEquals(1, fetchSemanticsNodes().size)

    @Test @Config(qualifiers = RU_PORTRAIT, fontScale = 2.0f)
    fun untimedLyricsShowOneSyncCtaThatFitsAtDoubleFontOn360dp() = untimedCtaChecks(360)

    @Test @Config(qualifiers = RU_NARROW, fontScale = 2.0f)
    fun untimedLyricsShowOneSyncCtaThatFitsAtDoubleFontOn320dp() = untimedCtaChecks(320)

    @Test @Config(qualifiers = RU_LANDSCAPE)
    fun untimedLyricsShowOneSyncCtaInLandscape() = untimedCtaChecks(520)

    @Test
    fun untimedLyricsShowOneSyncCtaInEnglish() = untimedCtaChecks(360)

    private fun untimedCtaChecks(widthDp: Int) {
        var syncs = 0
        var fontScale = 0f
        rule.setContent {
            fontScale = LocalDensity.current.fontScale
            LirixTheme {
                Box(Modifier.width(widthDp.dp).height(600.dp)) {
                    PlainLyricsReadingView(untimedLyrics, onStartTapSync = { syncs++ })
                }
            }
        }
        assertSyncCtaFits()
        rule.onNodeWithTag("player-sync-cta").performClick()
        rule.runOnIdle { assertEquals(1, syncs) }
        assertTrue(fontScale > 0f)
    }

    @Test @Config(qualifiers = RU_PORTRAIT, fontScale = 2.0f)
    fun doubleFontScaleIsActiveForLargeTypeChecks() {
        var fontScale = 0f
        rule.setContent { fontScale = LocalDensity.current.fontScale }
        rule.runOnIdle { assertEquals(2f, fontScale, 0.01f) }
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun untimedBadgeWithoutStudioShowsNoButtons() {
        rule.setContent { LirixTheme { PlainLyricsReadingView(untimedLyrics, onStartTapSync = null) } }
        rule.onNodeWithText(str(R.string.lyrics_unsynced_badge)).assertIsDisplayed()
        rule.onNodeWithTag("player-sync-cta").assertDoesNotExist()
        rule.onNodeWithContentDescription(str(R.string.action_copy)).assertDoesNotExist()
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun menuOffersEditAndCopyAndHidesStudioOnlyWhileTheInlineSyncIsVisible() = playerMenuChecks()

    @Test
    fun menuOffersEditAndCopyInEnglish() = playerMenuChecks()

    private fun playerMenuChecks() {
        var synced by mutableStateOf(false)
        var edits = 0
        var clipboard: ClipboardManager? = null
        rule.setContent {
            clipboard = LocalClipboardManager.current
            val snackbar = remember { SnackbarHostState() }
            val lrc = if (synced) "[00:01.00]Первая строка\n[00:02.00]Вторая строка" else null
            val actions = karaokeInlineLyricsActions(NowPlayingMode.KARAOKE, false, lrc, untimedLyrics, synced)
            val copy = rememberCopyTextAction(playerCopyableText(NowPlayingMode.KARAOKE, untimedLyrics, lrc, null), snackbar)
            LirixTheme {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.End) {
                        PlayerContextOverflow(NowPlayingMode.KARAOKE, "calm-player", false, false,
                            onToggleOverlay = {}, onEditLyrics = { edits++ }, onSync = {}, onTranslations = {},
                            onSaveNotes = {}, onCalibrate = {}, onTeach = null, onTrackInfo = {}, onSettings = {},
                            inlineEditVisible = actions.edit, inlineStudioVisible = actions.studio, onCopy = copy)
                        if (actions.studio) PlainLyricsReadingView(untimedLyrics, onStartTapSync = {})
                    }
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
                }
            }
        }
        val menu = str(R.string.menu_overflow)
        rule.onNodeWithTag("player-sync-cta").assertIsDisplayed()
        rule.onNodeWithContentDescription(menu).assertTouchTarget().performClick()
        rule.onNodeWithText(str(R.string.menu_edit_lyrics)).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText(str(R.string.menu_sync_studio)).assertDoesNotExist()
        rule.onNodeWithText(str(R.string.action_copy)).assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        rule.runOnIdle { assertEquals(untimedLyrics, clipboard?.getText()?.text) }
        rule.onNodeWithText(str(R.string.snackbar_lyrics_copied)).assertIsDisplayed()

        rule.onNodeWithContentDescription(menu).performClick()
        rule.onNodeWithText(str(R.string.menu_edit_lyrics)).performClick()
        rule.runOnIdle { assertEquals(1, edits) }

        // Once the song is synced, the inline CTA disappears and "Sync — studio" returns to the menu.
        rule.runOnIdle { synced = true }
        rule.onNodeWithTag("player-sync-cta").assertDoesNotExist()
        rule.onNodeWithContentDescription(menu).performClick()
        rule.onNodeWithText(str(R.string.menu_sync_studio)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.action_copy)).assertIsDisplayed()
    }

    // ---- A3: lyrics editor -------------------------------------------------------------------

    private var editorOpen by mutableStateOf(true)
    private var dismissals = 0
    private val saves = mutableListOf<String>()

    private fun setEditor(): ComponentDialog {
        rule.setContent {
            LirixTheme {
                if (editorOpen) EditLyricsDialog(
                    trackTitle = "Песня", artist = "Артист", initialLyrics = "Исходный текст",
                    onDismissRequest = { dismissals++; editorOpen = false },
                    onSaveLyrics = { saves += it; editorOpen = false }
                )
            }
        }
        rule.onNodeWithText(str(R.string.edit_lyrics_done)).assertIsDisplayed()
        return requireNotNull(ShadowDialog.getLatestDialog() as? ComponentDialog) { "Editor dialog window not found" }
    }

    private fun pressBack(dialog: ComponentDialog) {
        rule.runOnUiThread { dialog.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun editorTouchTargets() {
        rule.onAllNodesWithText(str(R.string.edit_lyrics_done)).assertCountEqualsOne()
        rule.onNodeWithText(str(R.string.edit_lyrics_done)).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithContentDescription(str(R.string.edit_lyrics_close_cd)).assertTouchTarget()
        for (tool in listOf(R.string.edit_lyrics_tool_split_lines, R.string.edit_lyrics_tool_remove_chords, R.string.edit_lyrics_tool_paste)) {
            rule.onNodeWithText(str(tool)).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun cleanEditorClosesImmediatelyOnClose() {
        setEditor()
        editorTouchTargets()
        rule.onNodeWithContentDescription(str(R.string.edit_lyrics_close_cd)).performClick()
        rule.runOnIdle { assertEquals(1, dismissals); assertTrue(saves.isEmpty()) }
        rule.onNodeWithText(str(R.string.editor_unsaved_title)).assertDoesNotExist()
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun cleanEditorClosesImmediatelyOnBack() {
        val dialog = setEditor()
        pressBack(dialog)
        rule.runOnIdle { assertEquals(1, dismissals) }
        rule.onNodeWithText(str(R.string.editor_unsaved_title)).assertDoesNotExist()
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun unsavedEditsAskBeforeCloseAndBack() = unsavedEditorChecks()

    @Test @Config(qualifiers = RU_PORTRAIT, fontScale = 2.0f)
    fun unsavedEditsGuardWorksAtDoubleFont() = unsavedEditorChecks()

    @Test @Config(qualifiers = RU_LANDSCAPE)
    fun unsavedEditsGuardWorksInLandscape() = unsavedEditorChecks()

    @Test
    fun unsavedEditsGuardWorksInEnglish() = unsavedEditorChecks()

    private fun unsavedEditorChecks() {
        val dialog = setEditor()
        editorTouchTargets()
        rule.onNode(hasSetTextAction()).performTextReplacement("Новый черновик")

        // Close asks; "Keep editing" keeps the draft intact.
        rule.onNodeWithContentDescription(str(R.string.edit_lyrics_close_cd)).performClick()
        rule.onNodeWithText(str(R.string.editor_unsaved_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.editor_unsaved_lyrics_message)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.editor_keep_editing)).assertHeightIsAtLeast(48.dp).performClick()
        rule.onNodeWithText(str(R.string.editor_unsaved_title)).assertDoesNotExist()
        rule.onNode(hasSetTextAction()).assertTextContains("Новый черновик")
        rule.runOnIdle { assertEquals(0, dismissals) }

        // System Back asks too; "Discard" closes without saving.
        pressBack(dialog)
        rule.onNodeWithText(str(R.string.editor_unsaved_title)).assertIsDisplayed()
        rule.onNodeWithText(str(R.string.editor_discard_changes)).assertHeightIsAtLeast(48.dp).performClick()
        rule.runOnIdle {
            assertEquals(1, dismissals)
            assertTrue(saves.isEmpty())
            assertFalse(editorOpen)
        }
    }

    @Test @Config(qualifiers = RU_PORTRAIT)
    fun doneIsTheSingleCompletionActionAndSavesTheDraft() {
        setEditor()
        rule.onNode(hasSetTextAction()).performTextReplacement("  Сохранённый текст  ")
        rule.onNodeWithText(str(R.string.edit_lyrics_done)).performClick()
        rule.runOnIdle {
            assertEquals(listOf("Сохранённый текст"), saves)
            assertEquals(0, dismissals)
        }
        assertNotNull(saves.singleOrNull())
    }
}
