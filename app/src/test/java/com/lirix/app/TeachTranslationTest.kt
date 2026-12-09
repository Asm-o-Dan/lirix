package com.lirix.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleFetchResult
import com.lirix.app.feature.lyrics.RuleFetcher
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.rules.RuleDraft
import com.lirix.app.rules.RuleValidator
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.translations.AutomaticSongTranslations
import com.lirix.app.translations.TranslationDocuments
import com.lirix.app.translations.TranslationSearchResult
import com.lirix.app.ui.AutoRuleFailure
import com.lirix.app.ui.AutoRuleRequest
import com.lirix.app.ui.AutoRuleResult
import com.lirix.app.ui.CustomRuleTranslationLookup
import com.lirix.app.ui.TargetContentType
import com.lirix.app.ui.TeachAutoRule
import com.lirix.app.ui.TeachModeBindingHelper
import com.lirix.app.ui.TeachRuleFactory
import com.lirix.app.ui.TeachTranslationParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ROADMAP A1 / SPEC-TEACH-TRANS-01: Translation binding in Teach Mode.
 * Exercises real Room (`song_translations`, `lyrics_cache`, `custom_lyrics_rules`),
 * `TeachTranslationParser`, `TeachModeBindingHelper`, `TeachAutoRule`, `CustomRuleLyricsProvider`
 * and `CustomRuleTranslationLookup`. Only network transport is faked.
 */
@RunWith(AndroidJUnit4::class)
class TeachTranslationTest {
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun russianSongToEnglishTranslationSavesToSongTranslationsWithoutTouchingLyrics() = runBlocking {
        val track = TrackEntity(
            trackKey = "kino_gruppa_krovi",
            title = "Группа крови",
            artist = "Кино",
            sourcePackage = "ru.yandex.music",
            plainLyrics = "Тёплое место, но улицы ждут\nОтпечатков наших ног"
        )
        val originalCache = LyricsCacheEntity(
            trackKey = track.trackKey,
            plainLyrics = track.plainLyrics,
            syncedLyricsLrc = "[00:10.00]Тёплое место, но улицы ждут",
            chordsAmDm = "Am Em\nТёплое место",
            userNotes = "Каподастр 2",
            provider = "USER:manual"
        )
        db.musicDao().insertOrUpdateTrack(track)
        db.lyricsDao().saveLyrics(originalCache)

        val saved = TeachModeBindingHelper.bindManualTranslationToTrack(
            db = db,
            targetTrack = track,
            selectedText = "A warm place, yet the streets await\nThe prints of our feet\nStar dust on boots",
            targetLanguage = "en",
            domain = "lyricstranslate.com",
            sourceUrl = "https://lyricstranslate.com/en/kino-gruppa-krovi-english.html",
            now = 1_750_000_000_000L
        )

        val rows = db.songTranslationDao().get(track.trackKey, "en")
        assertEquals(1, rows.size)
        assertEquals(saved.sourceUrl, rows.single().sourceUrl)
        val decoded = TranslationDocuments.decode(rows.single().documentJson)
        assertEquals("en", decoded.language)
        assertEquals("lyricstranslate.com", decoded.sourceName)
        assertEquals("https://lyricstranslate.com/en/kino-gruppa-krovi-english.html", decoded.sourceUrl)
        assertFalse(decoded.aligned)
        assertEquals(3, decoded.blocks.size)
        assertEquals("A warm place, yet the streets await", decoded.blocks[0].translated)
        assertEquals("", decoded.blocks[0].original)

        // Original lyrics, synced timing, chords and notes are strictly untouched (AGENTS 7.1).
        val cacheAfter = db.lyricsDao().getLyrics(track.trackKey)!!
        assertEquals(originalCache.plainLyrics, cacheAfter.plainLyrics)
        assertEquals(originalCache.syncedLyricsLrc, cacheAfter.syncedLyricsLrc)
        assertEquals(originalCache.chordsAmDm, cacheAfter.chordsAmDm)
        assertEquals(originalCache.userNotes, cacheAfter.userNotes)
        assertEquals(originalCache.provider, cacheAfter.provider)

        // Existing translation helper reads saved lines for shrink guard.
        val existingText = TeachModeBindingHelper.existingTranslationText(rows)
        assertTrue(existingText.contains("A warm place, yet the streets await"))
        assertEquals(3, TeachModeBindingHelper.nonBlankLines(existingText))
    }

    @Test
    fun twoSongsWithSameTitleKeepBindingsIsolatedByTrackKey() = runBlocking {
        val songA = TrackEntity(trackKey = "yesterday_beatles", title = "Yesterday", artist = "The Beatles", sourcePackage = "test")
        val songB = TrackEntity(trackKey = "yesterday_other", title = "Yesterday", artist = "Atmosphere", sourcePackage = "test")
        db.musicDao().insertOrUpdateTrack(songA)
        db.musicDao().insertOrUpdateTrack(songB)

        TeachModeBindingHelper.bindManualTranslationToTrack(
            db = db,
            targetTrack = songA,
            selectedText = "Вчера все мои беды казались так далеко",
            targetLanguage = "ru",
            domain = "amalgama-lab.com",
            sourceUrl = "https://www.amalgama-lab.com/songs/b/beatles/yesterday.html"
        )

        assertEquals(1, db.songTranslationDao().get(songA.trackKey, "ru").size)
        assertTrue(db.songTranslationDao().get(songB.trackKey, "ru").isEmpty())
    }

    @Test
    fun bilingualTabSeparatedPageSeparatesOriginalAndSetsAlignedTrue() {
        val bilingual = TeachTranslationParser.buildDocument(
            selectedText = "Белый снег, серый лёд\tWhite snow, grey ice\nНа растрескавшейся земле\tOn the cracked earth\n[Припев]\t[Chorus]",
            trackTitle = "Звезда по имени Солнце",
            trackArtist = "Кино",
            targetLanguage = "en",
            domain = "amalgama-lab.com",
            sourceUrl = "https://www.amalgama-lab.com/songs/k/kino/zvezda.html"
        )
        assertTrue(bilingual.aligned)
        assertEquals(3, bilingual.blocks.size)
        assertEquals("Белый снег, серый лёд", bilingual.blocks[0].original)
        assertEquals("White snow, grey ice", bilingual.blocks[0].translated)
        assertTrue(bilingual.blocks[2].section)

        // Non-tabular text stays unaligned standalone translation rather than guessing alignment.
        val standalone = TeachTranslationParser.buildDocument(
            selectedText = "White snow, grey ice\nOn the cracked earth",
            trackTitle = "Звезда по имени Солнце",
            trackArtist = "Кино",
            targetLanguage = "en",
            domain = "google.com",
            sourceUrl = "https://www.google.com/search?q=test"
        )
        assertFalse(standalone.aligned)
        assertEquals("", standalone.blocks[0].original)
        assertEquals("manual:teach:manual:en", standalone.sourceUrl)
        assertEquals("Teach Mode", standalone.sourceName)
    }

    @Test
    fun failedSiteRuleAfterManualSaveLeavesManualTranslationIntact() = runBlocking {
        val track = TrackEntity(trackKey = "offline_song", title = "Кукушка", artist = "Кино", sourcePackage = "test")
        db.musicDao().insertOrUpdateTrack(track)

        // Step 1: manual translation succeeds completely offline (AGENTS 7.3).
        TeachModeBindingHelper.bindManualTranslationToTrack(
            db = db,
            targetTrack = track,
            selectedText = "Songs not yet written, tell me cuckoo\nWill I live in the city or the outskirts",
            targetLanguage = "en",
            domain = "songs-translate.example",
            sourceUrl = "https://songs-translate.example/en/kukushka"
        )

        // Step 2: optional site-rule check hits a network failure.
        val request = AutoRuleRequest(
            domain = "songs-translate.example",
            contentSelector = ".translation-body",
            stripSelectors = emptyList(),
            contentType = TargetContentType.TRANSLATION,
            track = track,
            boundText = "Songs not yet written, tell me cuckoo\nWill I live in the city or the outskirts",
            visitedUrls = listOf("https://songs-translate.example/search?q=kino+kukushka"),
            linkSelectorByPage = emptyMap(),
            pageHtml = null,
            pageUrl = "https://songs-translate.example/en/kukushka",
            targetLanguage = "en"
        )
        val ruleResult = TeachAutoRule.synthesize(request, emptyList()) {
            RuleOutcome.NetworkFailure("https://songs-translate.example/search?q=kino+kukushka", null)
        }
        assertTrue(ruleResult is AutoRuleResult.NotActivated)
        assertEquals(AutoRuleFailure.FAILED, (ruleResult as AutoRuleResult.NotActivated).reason)

        // Manual translation remains stored and untouched.
        val savedRows = db.songTranslationDao().get(track.trackKey, "en")
        assertEquals(1, savedRows.size)
        assertTrue(TranslationDocuments.decode(savedRows.single().documentJson).blocks[0].translated.contains("cuckoo"))
    }

    @Test
    fun translationRuleIsIsolatedFromLyricsCascadeAndUsedForMatchingLanguageOnly() = runBlocking {
        val translationRule = TeachRuleFactory.buildRule(
            id = "rule_trans_en",
            domain = "songs-translate.example",
            contentSelector = ".translation",
            stripSelectors = emptyList(),
            contentType = TargetContentType.TRANSLATION,
            searchTemplate = "https://songs-translate.example/search?q={query}",
            resultSelector = "a.song",
            activate = true,
            targetLanguage = "en"
        )
        db.lyricsDao().saveRule(translationRule)

        // RuleValidator accepts TRANSLATION rules.
        val violations = RuleValidator.validate(
            RuleDraft(
                domain = "songs-translate.example",
                name = "songs-translate.example",
                mode = "TRANSLATION",
                contentSelector = ".translation",
                searchUrlTemplate = "https://songs-translate.example/search?q={query}"
            )
        )
        assertTrue("Expected no violations, got $violations", violations.isEmpty())

        // Plain lyrics cascade must NEVER execute a TRANSLATION rule (0 network calls).
        var lyricsFetcherCalls = 0
        val lyricsProvider = CustomRuleLyricsProvider(
            translationRule,
            RuleFetcher { url, _ -> lyricsFetcherCalls++; RuleFetchResult.Failure(url) }
        )
        val track = TrackEntity(trackKey = "k_trans", title = "Перемен", artist = "Кино", sourcePackage = "test")
        assertFalse(lyricsProvider.getLyrics(track).hasLyrics)
        assertEquals(0, lyricsFetcherCalls)

        // Translation lookup matches targetLanguage = "en" and skips "es".
        val fakeSuccess = RuleOutcome.Success(
            text = "Our hearts demand changes\nOur eyes demand changes",
            songUrl = "https://songs-translate.example/en/peremen",
            searchUrl = "https://songs-translate.example/search?q=peremen",
            query = "Кино Перемен",
            confidence = 0.95f,
            mode = "TRANSLATION",
            usedWebView = false
        )
        val enResult = CustomRuleTranslationLookup.find(db, track.title, track.artist, "en") { _, _ -> fakeSuccess }
        assertNotNull(enResult)
        assertTrue(enResult is TranslationSearchResult.Found)
        val doc = (enResult as TranslationSearchResult.Found).document
        assertEquals("en", doc.language)
        assertEquals("songs-translate.example", doc.sourceName)
        assertEquals("Our hearts demand changes", doc.blocks[0].translated)

        val esResult = CustomRuleTranslationLookup.find(db, track.title, track.artist, "es") { _, _ -> fakeSuccess }
        assertNull(esResult)

        // Manual translation in song_translations takes priority over automatic rule lookup (AGENTS 7.1).
        db.musicDao().insertOrUpdateTrack(track)
        TeachModeBindingHelper.bindManualTranslationToTrack(
            db = db,
            targetTrack = track,
            selectedText = "My own manual English translation",
            targetLanguage = "en",
            domain = "manual",
            sourceUrl = null
        )
        var autoCalls = 0
        val auto = AutomaticSongTranslations(
            dao = db.songTranslationDao(),
            search = { _, _, _ -> autoCalls++; TranslationSearchResult.Missing },
            searchLanguage = { title, artist, lang, _ ->
                autoCalls++
                CustomRuleTranslationLookup.find(db, title, artist, lang) { _, _ -> fakeSuccess }
                    ?: TranslationSearchResult.Missing
            }
        )
        auto.resolve(track.trackKey, track.title, track.artist, language = "en")
        assertEquals(0, autoCalls)
        val kept = db.songTranslationDao().get(track.trackKey, "en").single()
        assertEquals("My own manual English translation", TranslationDocuments.decode(kept.documentJson).blocks[0].translated)
    }

    @Test
    fun buildSearchQueryIncludesLanguageForTranslationOnly() {
        val track = TrackEntity(trackKey = "q1", title = "Звезда", artist = "Кино", sourcePackage = "test")
        assertEquals(
            "Кино Звезда перевод English",
            TeachModeBindingHelper.buildSearchQuery(track, TargetContentType.TRANSLATION, "en", "текст песни", "перевод")
        )
        assertEquals(
            "Кино Звезда текст песни",
            TeachModeBindingHelper.buildSearchQuery(track, TargetContentType.LYRICS, "en", "текст песни", "перевод")
        )
    }
}
