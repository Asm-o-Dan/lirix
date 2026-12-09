package com.lirix.app.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.lirix.app.storage.LyricsAttribution
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.LyricsDao
import com.lirix.app.storage.LyricsSourceAttribution
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.TrackMetadataEntity
import com.lirix.app.storage.TrackMetadataStatus
import com.lirix.app.translations.SongTranslation
import com.lirix.app.translations.SongTranslationDao
import com.lirix.app.translations.SongTranslationEntity
import com.lirix.app.translations.TranslationBlock
import com.lirix.app.translations.TranslationDocuments
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LirixTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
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
import java.lang.reflect.Proxy

/**
 * «Инфо о треке» as an editorial sheet (shared by Android and Desktop) on real rendered Compose:
 * the heading, per-source ledgers, a link row instead of a wrapped raw URL, the catalogue data
 * and one filled close action. The database is the only fake: two DAO reads answered in memory.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "ru-w360dp-h780dp-xhdpi")
class TrackInfoSheetUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var previousLanguage = InterfaceLanguage.EN

    @Before fun russian() { previousLanguage = LirixStrings.currentLanguage; LirixStrings.currentLanguage = InterfaceLanguage.RU }
    @After fun restore() { LirixStrings.currentLanguage = previousLanguage }

    private val track = TrackEntity(trackKey = "nero", title = "Nero Forte", artist = "Slipknot", album = "We Are Not Your Kind", sourcePackage = "fixture")
    private val translationUrl = "https://www.amalgama-lab.com/songs/s/slipknot/nero_forte.html"
    private val cache = LyricsCacheEntity(trackKey = "nero", plainLyrics = "Fixture words", syncedLyricsLrc = null, chordsAmDm = null,
        userNotes = null, provider = "builtin:lrclib",
        sourceAttributionJson = LyricsAttribution(lyrics = LyricsSourceAttribution("builtin:lrclib")).encode())
    private val translation = SongTranslation(translationUrl, "Nero Forte", "Slipknot", "Перевод", "VeeWai",
        listOf(TranslationBlock("Fixture words", "Тестовые слова")), sourceName = "Amalgama")
    private val metadata = TrackMetadataEntity(trackKey = "nero", status = TrackMetadataStatus.FOUND.name, genres = "Rock",
        releaseYear = 2019, durationMs = 315_000, bpm = 131.2, musicalKey = 0, musicalMode = 0, energy = 0.72, valence = 0.31,
        sources = "genre=deezer;features=reccobeats", fetchedAt = 1)

    /** In-memory answers for the two reads the sheet makes; any other DAO call fails the test. */
    private inline fun <reified T> dao(crossinline answer: (String) -> Flow<*>?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
            when (method.name) {
                // Compose compares effect keys: identity semantics, like a real DAO instance.
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Fake${T::class.java.simpleName}"
                else -> answer(method.name) ?: throw AssertionError("Track info must not call ${method.name}")
            }
        } as T

    private fun lyrics(entity: LyricsCacheEntity?): LyricsDao = dao { if (it == "observeLyrics") flowOf(entity) else null }
    private fun translations(rows: List<SongTranslationEntity>): SongTranslationDao = dao { if (it == "observe") flowOf(rows) else null }
    private fun translationRow() = SongTranslationEntity("nero", "ru", translationUrl, TranslationDocuments.encode(translation), 1L)

    private fun heading(text: String) = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading) and hasText(text))

    @Test fun sheetShowsTheTrackAsHeadingAndEverySourceAsALedgerWithALinkRow() {
        val opened = mutableListOf<String>()
        var open by mutableStateOf(true)
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler { override fun openUri(uri: String) { opened += uri } }) {
                LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                    if (open) TrackInfoDialog(track, lyrics(cache), translations(listOf(translationRow())), onDismiss = { open = false })
                }
            }
        }
        heading("ИНФО О ТРЕКЕ").assertExists()
        heading("Nero Forte").assertExists()
        rule.onNodeWithText("Slipknot · We Are Not Your Kind").assertExists()
        heading("ТЕКСТ").assertExists()
        heading("ПЕРЕВОД · РУССКИЙ").assertExists()
        // Ledger rows are read as one phrase each.
        rule.onNode(hasContentDescription("Источник: LRCLIB")).assertExists()
        rule.onNode(hasContentDescription("Источник: Amalgama")).assertExists()
        rule.onNode(hasContentDescription("Автор: VeeWai")).assertExists()
        // The address is one clean line inside the link; the raw URL is never printed.
        rule.onNodeWithText(translationUrl).assertDoesNotExist()
        val link = rule.onNodeWithTag("track-info-link").performScrollTo()
        link.assertHeightIsAtLeast(48.dp)
            .assert(hasContentDescription("Открыть источник: amalgama-lab.com"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button))
        link.performClick()
        assertEquals(listOf(translationUrl), opened)

        rule.onNodeWithTag("track-info-close").assertHeightIsAtLeast(48.dp).performClick()
        rule.waitForIdle()
        assertTrue(!open)
        rule.onNodeWithTag("track-info").assertDoesNotExist()
    }

    @Test fun storedCatalogueDataIsALedgerWithMetersAndItsProvenance() {
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                TrackInfoDialog(track, lyrics(cache), translations(emptyList()), metadata = flowOf(metadata), metadataEnabled = true, onDismiss = {})
            }
        }
        heading("ДАННЫЕ О ТРЕКЕ").performScrollTo()
        listOf("Жанр: Rock", "Год выпуска: 2019", "Длительность: 5:15", "Темп: 131 уд/мин", "Тональность: C минор").forEach {
            rule.onNode(hasContentDescription(it)).assertExists()
        }
        rule.onNode(hasContentDescription("Энергия: 72/100")).performScrollTo().assertExists()
        rule.onNode(hasContentDescription("Позитивность: 31/100")).assertExists()
        rule.onNodeWithText("Данные каталогов: Deezer, ReccoBeats. Оценки звучания рассчитаны автоматически и могут ошибаться.").assertExists()
        // Missing values are not shown as zero.
        rule.onNode(hasContentDescription("Танцевальность", substring = true)).assertDoesNotExist()
    }

    @Test fun nothingSavedIsExplainedInsteadOfAnEmptySheet() {
        rule.setContent {
            LirixTheme(AppThemeType.GRAPHITE_CHALK) { TrackInfoDialog(track, lyrics(null), translations(emptyList()), onDismiss = {}) }
        }
        rule.onNodeWithText("Сведения об источниках пока не сохранены").assertExists()
        rule.onNodeWithTag("track-info-link").assertDoesNotExist()
        rule.onNodeWithTag("track-info-close").assertHeightIsAtLeast(48.dp)
    }

    // ---- Album cover slot ------------------------------------------------------------------------

    private val coverTag = "fixture-cover"
    private val cover: @androidx.compose.runtime.Composable () -> Unit = {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Color(0xFF3A5F8F)).testTag(coverTag))
    }

    @Test fun albumCoverIsShownLargeAboveTheHeadingWhenGivenAndOmittedWithout() {
        var withCover by mutableStateOf(true)
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TrackInfoDialog(track, lyrics(cache), translations(emptyList()), artwork = if (withCover) cover else null, onDismiss = {})
            }
        }
        val frame = rule.onNodeWithTag("track-info-artwork").assertIsDisplayed()
            .assertHeightIsAtLeast(150.dp).assertWidthIsAtLeast(150.dp)
        // The caller's picture fills the frame, and the frame sits above the kicker and the title.
        val frameBounds = frame.getUnclippedBoundsInRoot()
        val pictureBounds = rule.onNodeWithTag(coverTag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(frameBounds.width.value, pictureBounds.width.value, 1f)
        assertEquals(frameBounds.height.value, pictureBounds.height.value, 1f)
        assertTrue(frameBounds.bottom <= heading("ИНФО О ТРЕКЕ").getUnclippedBoundsInRoot().top)
        assertTrue(frameBounds.bottom <= heading("Nero Forte").getUnclippedBoundsInRoot().top)
        rule.onNodeWithTag("track-info-close").assertIsDisplayed()

        rule.runOnIdle { withCover = false }
        rule.onNodeWithTag("track-info-artwork").assertDoesNotExist()
        rule.onNodeWithTag(coverTag, useUnmergedTree = true).assertDoesNotExist()
        heading("Nero Forte").assertExists()
    }

    /** Short landscape window at 200 % font: the cover scrolls with the body, «Закрыть» stays fully in the sheet. */
    @Config(qualifiers = "ru-w780dp-h360dp-land-xhdpi", fontScale = 2.0f)
    @Test fun albumCoverNeverPushesCloseOutOfAShortSheetAtDoubleFont() {
        var closed = 0
        rule.setContent {
            LirixTheme(AppThemeType.PAPER_INK) {
                TrackInfoDialog(track, lyrics(cache), translations(listOf(translationRow())), metadata = flowOf(metadata),
                    metadataEnabled = true, artwork = cover, onDismiss = { closed++ })
            }
        }
        val sheet = rule.onNodeWithTag("track-info").getUnclippedBoundsInRoot()
        val close = rule.onNodeWithTag("track-info-close").assertIsDisplayed().assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        assertTrue("Sheet taller than the 360 dp window: $sheet", sheet.height.value <= 360f)
        assertTrue("Close leaves the sheet: close=$close sheet=$sheet", close.top >= sheet.top && close.bottom <= sheet.bottom + 0.5.dp)
        // The cover is reachable by scrolling, together with the heading and the sources.
        rule.onNodeWithTag("track-info-artwork").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(150.dp)
        heading("ДАННЫЕ О ТРЕКЕ").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("track-info-close").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(1, closed) }
    }

    @Config(qualifiers = "en-w360dp-h780dp-xhdpi")
    @Test fun lrcHubSourceReadsAsTheHubAndItsKeyInEnglish() {
        LirixStrings.currentLanguage = InterfaceLanguage.EN
        val hubId = "community:lrc-hub:0123456789abcdef0123456789abcdef"
        val hubCache = cache.copy(provider = hubId, syncedLyricsLrc = "[00:01.00]Fixture words",
            sourceAttributionJson = LyricsAttribution(lyrics = LyricsSourceAttribution(hubId, "https://hub.example.org", "key:a1b2c3d4")).encode())
        rule.setContent {
            LirixTheme(AppThemeType.SPOTIFY_MOOD) { TrackInfoDialog(track, lyrics(hubCache), translations(emptyList()), onDismiss = {}) }
        }
        heading("ABOUT TRACK").assertExists()
        rule.onNode(hasContentDescription("Source: LRC hub")).assertExists()
        rule.onNode(hasContentDescription("Author: Key ID a1b2c3d4")).assertExists()
        rule.onNodeWithText(hubId, substring = true).assertDoesNotExist()
        rule.onNodeWithTag("track-info-link").assert(hasContentDescription("Open source: hub.example.org"))
        rule.onNodeWithText("Close").assertExists()
    }

    @Test fun manualGenreCanBeEditedInlineInTrackInfoSheet() {
        var currentMeta by mutableStateOf<TrackMetadataEntity?>(metadata)
        var lastSavedRaw: String? = null
        rule.setContent {
            LirixTheme(AppThemeType.OBSIDIAN_PULSE) {
                TrackInfoDialog(
                    track = track,
                    lyricsDao = lyrics(cache),
                    translationsDao = translations(emptyList()),
                    metadata = flowOf(currentMeta),
                    metadataEnabled = true,
                    onSaveManualGenre = { raw ->
                        lastSavedRaw = raw
                        currentMeta = TrackMetadataEntity.applyManualGenre(currentMeta, track.trackKey, raw, now = 42L)
                    },
                    onDismiss = {}
                )
            }
        }
        rule.onNodeWithTag("track-info-edit-genre").performScrollTo().assertHeightIsAtLeast(48.dp)
            .assert(hasText("Изменить жанр")).performClick()
        rule.onNodeWithTag("track-info-genre-input").performScrollTo().performTextClearance()
        rule.onNodeWithTag("track-info-genre-input").performTextInput("Post-Punk, Indie")
        rule.onNodeWithTag("track-info-genre-save").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()

        assertEquals("Post-Punk, Indie", lastSavedRaw)
        rule.onNode(hasContentDescription("Жанр: Post-Punk, Indie")).assertExists()
        rule.onNodeWithText("Жанр указан вами", substring = true).performScrollTo().assertExists()
    }
}
