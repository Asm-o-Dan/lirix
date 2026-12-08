package com.lirix.app

import com.lirix.app.storage.*
import com.lirix.app.translations.*
import com.lirix.app.ui.components.TrackMetadataFact
import com.lirix.app.ui.components.TrackMetadataPresenter
import com.lirix.app.ui.components.trackInfoDisplayUrl
import com.lirix.app.ui.components.trackInfoHost
import com.lirix.app.ui.components.trackInfoPublicUrl
import com.lirix.app.ui.components.trackInfoSources
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import org.junit.Before
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class TrackInfoPresentationTest {
    private var previousLanguage = InterfaceLanguage.EN

    @Before fun selectRussian() {
        previousLanguage = LirixStrings.currentLanguage
        LirixStrings.currentLanguage = InterfaceLanguage.RU
    }

    @After fun restoreLanguage() { LirixStrings.currentLanguage = previousLanguage }

    @Test fun manualSourceIsLocalizedInEnglish() {
        LirixStrings.currentLanguage = InterfaceLanguage.EN
        val cache = LyricsCacheEntity(trackKey = "track", plainLyrics = "Edited fixture", syncedLyricsLrc = null,
            chordsAmDm = null, userNotes = null, provider = "USER:EDIT")
        val row = trackInfoSources(cache, emptyList()).single()
        assertEquals("Lyrics", row.kind)
        assertEquals("Saved by you", row.source)
    }

    @Test fun hybridCacheKeepsLyricsAndChordAuthorsAndLinksSeparate() {
        val attribution = LyricsAttribution(
            lyrics = LyricsSourceAttribution("builtin:kugou", "https://lyrics.kugou.com/search?keyword=fixture"),
            chords = LyricsSourceAttribution("builtin:akkords-pro", "https://akkords.pro/songs/fixture/song/", "Fixture Arranger")
        )
        val cache = LyricsCacheEntity(trackKey = "track", plainLyrics = "Fixture words", chordsAmDm = "Am\nFixture words",
            syncedLyricsLrc = null, userNotes = null, provider = "builtin:kugou", sourceAttributionJson = attribution.encode())
        val rows = trackInfoSources(cache, emptyList())
        assertEquals(listOf("Текст", "Аккорды"), rows.map { it.kind })
        assertEquals(listOf("KuGou", "Akkords.pro"), rows.map { it.source })
        assertNull(rows[0].author)
        assertEquals("Fixture Arranger", rows[1].author)
        assertEquals(attribution.chords!!.sourceUrl, rows[1].url)
    }

    @Test fun translationAttributionUsesDocumentAuthorWithoutMixingOriginalSource() {
        val translation = SongTranslation("https://lyrsense.com/fixture/song", "Fixture", "Artist", "Перевод",
            "Fixture Translator", listOf(TranslationBlock("Fixture words", "Тестовый перевод")), sourceName = "Lyrsense")
        val row = SongTranslationEntity("track", "ru", translation.sourceUrl, TranslationDocuments.encode(translation), 1L)
        val info = trackInfoSources(null, listOf(row)).single()
        assertEquals("Перевод · Русский", info.kind)
        assertEquals("Lyrsense", info.source)
        assertEquals("Fixture Translator", info.author)
        assertEquals(translation.sourceUrl, info.url)
    }

    @Test fun legacyChordEnrichmentNeverInheritsTheTimedLyricsProvider() {
        val cache = LyricsCacheEntity(trackKey = "track", plainLyrics = "Fixture", syncedLyricsLrc = null,
            chordsAmDm = "Am\nFixture", userNotes = null, provider = "builtin:kugou",
            sourceAttributionJson = LyricsAttribution(lyrics = LyricsSourceAttribution("builtin:kugou",
                "https://lyrics.kugou.com/search?keyword=fixture")).encode())
        val info = trackInfoSources(cache, emptyList())
        assertEquals("KuGou", info[0].source)
        assertEquals("Источник не сохранён", info[1].source)
        assertNull(info[1].author)
        assertNull(info[1].url)
    }

    @Test fun legacyManualAndMalformedCacheDoNotInventAuthorsOrUrls() {
        val cache = LyricsCacheEntity(trackKey = "track", plainLyrics = "Edited fixture", syncedLyricsLrc = null,
            chordsAmDm = null, userNotes = null, provider = "USER:EDIT", sourceAttributionJson = "malformed")
        val row = trackInfoSources(cache, emptyList()).single()
        assertEquals("Сохранено вами", row.source)
        assertNull(row.author)
        assertNull(row.url)
        assertTrue(trackInfoSources(null, emptyList()).isEmpty())
    }

    @Test fun sourceLinksCannotLaunchScriptOrExposeAccesskeys() {
        listOf("javascript:alert(1)", "http://source.example/song", "https://user@source.example/song",
            "https://source.example/song?accesskey=private", "https://source.example/song?token=private").forEach {
            assertNull(trackInfoPublicUrl(it))
        }
        assertEquals("https://lyrsense.com/fixture/song", trackInfoPublicUrl("https://lyrsense.com/fixture/song"))
    }
    @Test fun lrcHubEntryIsNamedAsTheHubWithItsAnonymousKeyInBothLanguages() {
        val hubId = "community:lrc-hub:0123456789abcdef0123456789abcdef"
        val cache = LyricsCacheEntity(trackKey = "track", plainLyrics = "Fixture words", syncedLyricsLrc = "[00:01.00]Fixture words",
            chordsAmDm = null, userNotes = null, provider = hubId,
            sourceAttributionJson = LyricsAttribution(lyrics = LyricsSourceAttribution(hubId, "https://hub.example.org", "key:a1b2c3d4")).encode())
        val russian = trackInfoSources(cache, emptyList()).single()
        assertEquals("Текст", russian.kind)
        assertEquals("Хаб LRC", russian.source)
        assertEquals("ID ключа a1b2c3d4", russian.author)
        assertEquals("https://hub.example.org", russian.url)
        assertFalse("the raw source id never reaches the sheet", russian.source.contains("community:"))

        LirixStrings.currentLanguage = InterfaceLanguage.EN
        val english = trackInfoSources(cache, emptyList()).single()
        assertEquals("LRC hub", english.source)
        assertEquals("Key ID a1b2c3d4", english.author)
    }

    @Test fun lrcHubLegacyProviderNameWithoutAttributionIsStillTheHub() {
        val cache = LyricsCacheEntity(trackKey = "track", plainLyrics = "Fixture", syncedLyricsLrc = null,
            chordsAmDm = null, userNotes = null, provider = "LRC Hub")
        val row = trackInfoSources(cache, emptyList()).single()
        assertEquals("Хаб LRC", row.source)
        assertNull(row.author)
        assertNull(row.url)
    }

    @Test fun keyPrefixedAuthorsOutsideTheHubAreLeftAsWritten() {
        val cache = LyricsCacheEntity(trackKey = "track", plainLyrics = "Fixture", syncedLyricsLrc = null, chordsAmDm = null,
            userNotes = null, provider = "builtin:lrclib",
            sourceAttributionJson = LyricsAttribution(lyrics = LyricsSourceAttribution("builtin:lrclib", null, "key:someone")).encode())
        assertEquals("key:someone", trackInfoSources(cache, emptyList()).single().author)
    }

    @Test fun sourceLinksAreShownAsHostAndPathWithoutSchemeQueryOrWww() {
        val long = "https://www.amalgama-lab.com/songs/s/slipknot/nero_forte.html"
        assertEquals("amalgama-lab.com", trackInfoHost(long))
        assertEquals("amalgama-lab.com/songs/s/slipknot/nero_forte.html", trackInfoDisplayUrl(long))
        assertEquals("hub.example.org", trackInfoDisplayUrl("https://hub.example.org/"))
        assertEquals("lyrics.kugou.com/search", trackInfoDisplayUrl("https://lyrics.kugou.com/search?keyword=fixture#top"))
        assertEquals("source.example", trackInfoHost("https://Source.Example:443/song"))
        // Links the sheet refuses to open are not shown either.
        assertNull(trackInfoDisplayUrl("javascript:alert(1)"))
        assertNull(trackInfoHost("https://source.example/song?token=private"))
        assertNull(trackInfoDisplayUrl(null))
    }

    @Test fun metadataLedgerSplitsEveryFactIntoLabelAndValueInTheSameOrder() {
        val entity = TrackMetadataEntity(trackKey = "k", status = TrackMetadataStatus.FOUND.name, genres = "Rock|Metal", releaseYear = 2019,
            durationMs = 315_400, bpm = 130.6, musicalKey = 0, musicalMode = 0, tags = "nu metal", sources = "genre=deezer", fetchedAt = 5)
        val view = TrackMetadataPresenter.view(entity, enabled = true)
        assertEquals(listOf(
            TrackMetadataFact("Жанр", "Rock, Metal", "Жанр: Rock, Metal"),
            TrackMetadataFact("Год выпуска", "2019", "Год выпуска: 2019"),
            TrackMetadataFact("Длительность", "5:15", "Длительность: 5:15"),
            TrackMetadataFact("Темп", "131 уд/мин", "Темп: 131 уд/мин"),
            TrackMetadataFact("Тональность", "C минор", "Тональность: C минор"),
            TrackMetadataFact("Теги слушателей", "nu metal", "Теги слушателей: nu metal")
        ), view.rows)
        assertEquals("the plain lines stay the spoken phrases", view.rows.map { it.line }, view.facts)

        LirixStrings.currentLanguage = InterfaceLanguage.EN
        val english = TrackMetadataPresenter.view(entity, enabled = true).rows
        assertEquals(listOf("Genre", "Released", "Duration", "Tempo", "Key", "Listener tags"), english.map { it.label })
        assertEquals("131 bpm", english[3].value)
        assertEquals("Tempo: 131 bpm", english[3].line)
    }

    @Test fun metadataWithoutAStoredRowHasNoLedgerRows() {
        assertTrue(TrackMetadataPresenter.view(null, enabled = true).rows.isEmpty())
        assertTrue(TrackMetadataPresenter.view(TrackMetadataEntity("k", TrackMetadataStatus.NOT_FOUND.name, fetchedAt = 1), true).rows.isEmpty())
    }
}
