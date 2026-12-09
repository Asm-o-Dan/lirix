package com.lirix.app.desktop

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.lirix.app.desktop.metadata.DesktopTrackMetadataCoordinator
import com.lirix.app.desktop.metadata.DesktopTrackMetadataSettings
import com.lirix.app.metadata.AudioFeatures
import com.lirix.app.metadata.MetadataOutcome
import com.lirix.app.metadata.ResolvedMetadata
import com.lirix.app.metadata.TrackQuery
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LibraryArchives
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.TrackMetadataEntity
import com.lirix.app.storage.TrackMetadataStatus
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * LRX-04 Slice 2: Desktop opt-in track metadata settings, coordinator, manual genre precedence
 * (AGENTS 7.1, 7.2) and archive round-trip against a real Desktop Room v16 database.
 */
class DesktopTrackMetadataTest {
    private lateinit var tempDir: File
    private lateinit var db: AppDatabase
    private var previousLanguage = InterfaceLanguage.EN

    private var enabled = true
    private var lastFmKey = ""
    private var now = 1_000_000L
    private val asked = mutableListOf<Pair<TrackQuery, String?>>()
    private var answer: suspend (TrackQuery) -> MetadataOutcome = { MetadataOutcome.NotFound }

    private val found = MetadataOutcome.Found(
        ResolvedMetadata(
            genres = listOf("Rock", "Metal"),
            releaseYear = 2018,
            durationMs = 261_000L,
            isrc = "USDPK1700195",
            features = AudioFeatures(bpm = 165.887, musicalKey = 7, musicalMode = 1, energy = 0.948, valence = 0.145),
            tags = listOf("nu metal"),
            sources = mapOf("genre" to "itunes+deezer", "features" to "reccobeats")
        )
    )

    @Before
    fun setUp() {
        previousLanguage = LirixStrings.currentLanguage
        tempDir = Files.createTempDirectory("lirix-desktop-metadata-").toFile()
        db = openDb("primary.db")
    }

    @After
    fun tearDown() {
        LirixStrings.currentLanguage = previousLanguage
        db.close()
        tempDir.deleteRecursively()
    }

    private fun openDb(name: String): AppDatabase =
        Room.databaseBuilder<AppDatabase>(name = File(tempDir, name).absolutePath)
            .setDriver(BundledSQLiteDriver())
            .build()

    private fun track(key: String = "k", title: String = "Nightmare", artist: String = "Deuce") =
        TrackEntity(key, title, artist, sourcePackage = "spotify.exe")

    private fun coordinator(maxPerHour: Int = 30, listenDelayMs: Long = 20_000L) = DesktopTrackMetadataCoordinator(
        dao = db.trackMetadataDao(),
        enabled = { enabled },
        lastFmKey = { lastFmKey },
        resolve = { query, key -> asked += query to key; answer(query) },
        clock = { now },
        listenDelayMs = listenDelayMs,
        maxPerHour = maxPerHour
    )

    @Test
    fun settingsDefaultToOffValidateLastFmKeyAndPersistAcrossInstances() {
        val prefs = MemoryPreferences()
        val settings = DesktopTrackMetadataSettings(prefs)
        assertFalse(settings.enabled.value)
        assertEquals("", settings.lastFmKey.value)

        assertThrows(IllegalArgumentException::class.java) { settings.setLastFmKey("key&artist=x") }
        assertThrows(IllegalArgumentException::class.java) { settings.setLastFmKey("short123") }

        settings.setEnabled(true)
        settings.setLastFmKey("  0123456789ABCDEF0123456789abcdef  ")
        val reopened = DesktopTrackMetadataSettings(prefs)
        assertTrue(reopened.enabled.value)
        assertEquals("0123456789ABCDEF0123456789abcdef", reopened.lastFmKey.value)

        reopened.setLastFmKey("")
        assertEquals("", DesktopTrackMetadataSettings(prefs).lastFmKey.value)
    }

    @Test
    fun coordinatorSkipsWithoutConsentOrEligibleTrackMetadata() = runBlocking<Unit> {
        enabled = false
        assertNull(coordinator().lookup(track(), 261_000L))
        assertTrue(asked.isEmpty())
        assertNull(db.trackMetadataDao().get("k"))

        enabled = true
        val c = coordinator()
        listOf(
            track(title = "09", artist = "Unknown Artist"),
            track(title = "  ", artist = "Deuce"),
            track(title = "Nightmare", artist = "")
        ).forEach { assertNull(c.lookup(it, 0L)) }
        assertTrue(asked.isEmpty())
    }

    @Test
    fun coordinatorRespectsHourlyBudgetSevenDayRetryAndMidFlightConsentWithdrawal() = runBlocking<Unit> {
        val c = coordinator(maxPerHour = 2)
        assertEquals(TrackMetadataStatus.NOT_FOUND.name, c.lookup(track("a", "Song A", "Band"), 0L)!!.status)
        assertEquals(TrackMetadataStatus.NOT_FOUND.name, c.lookup(track("b", "Song B", "Band"), 0L)!!.status)
        assertNull("3rd lookup within the hour must be throttled", c.lookup(track("c", "Song C", "Band"), 0L))
        assertEquals(2, asked.size)

        // Within 7 days, NOT_FOUND is not re-asked even after hourly budget resets.
        now += 60 * 60_000L
        assertNull(c.lookup(track("a", "Song A", "Band"), 0L))
        assertEquals(2, asked.size)

        // After 7 days, NOT_FOUND is retried.
        now += 7L * 24 * 60 * 60 * 1000
        answer = { found }
        assertEquals(TrackMetadataStatus.FOUND.name, c.lookup(track("a", "Song A", "Band"), 261_000L)!!.status)

        // Consent withdrawn while lookup is in flight discards the result.
        answer = { enabled = false; found }
        assertNull(c.lookup(track("d", "Song D", "Band"), 261_000L))
        assertNull(db.trackMetadataDao().get("d"))
    }

    @Test
    fun manualGenreTakesPrecedenceOverAutomaticLookupInFlightRaceAndCacheClear() = runBlocking<Unit> {
        val c = coordinator()
        val savedManual = c.saveManualGenre("k", "Post-Punk, Indie")!!
        assertTrue(savedManual.hasManualGenre())
        assertEquals(listOf("Post-Punk", "Indie"), savedManual.genreList())

        // Automatic lookup merges catalogue features while strictly keeping manual genre (AGENTS 7.1).
        answer = { found }
        val merged = c.lookup(track("k"), 261_000L)!!
        assertTrue(merged.hasManualGenre())
        assertEquals(listOf("Post-Punk", "Indie"), merged.genreList())
        assertEquals(2018, merged.releaseYear)
        assertEquals(165.887, merged.bpm!!, 1e-9)
        assertEquals("user", merged.sourceMap()["genre"])
        assertEquals("reccobeats", merged.sourceMap()["features"])

        // In-flight race: user sets manual genre on track "race" while automatic lookup is in flight.
        answer = {
            c.saveManualGenre("race", "Shoegaze")
            found
        }
        val raced = c.lookup(track("race", "Song R", "Band R"), 261_000L)!!
        assertTrue(raced.hasManualGenre())
        assertEquals(listOf("Shoegaze"), raced.genreList())
        assertEquals(2018, raced.releaseYear)

        // NOT_FOUND never downgrades a manual genre row.
        c.saveManualGenre("missing", "Ambient")
        answer = { MetadataOutcome.NotFound }
        val keptAfterNotFound = c.lookup(track("missing", "Song M", "Band M"), 0L)!!
        assertEquals(TrackMetadataStatus.FOUND.name, keptAfterNotFound.status)
        assertEquals(listOf("Ambient"), keptAfterNotFound.genreList())

        // Auto-only row + clearing downloaded cache removes cache-only rows and preserves manual genres.
        db.trackMetadataDao().save(
            TrackMetadataEntity("autoOnly", TrackMetadataStatus.FOUND.name, genres = "Pop", sources = "genre=itunes", fetchedAt = now)
        )
        val clearedCount = c.clearDownloadedCache()
        assertTrue("Expected at least 3 rows cleaned (autoOnly + k + race), got $clearedCount", clearedCount >= 3)
        assertNull(db.trackMetadataDao().get("autoOnly"))
        val keptK = db.trackMetadataDao().get("k")!!
        assertTrue(keptK.hasManualGenre())
        assertEquals(listOf("Post-Punk", "Indie"), keptK.genreList())
        assertNull(keptK.bpm)
        assertNull(keptK.releaseYear)
        assertEquals("genre=user", keptK.sources)
    }

    @Test
    fun onPlaybackChangedCancelsOnPauseOrSwitchAndSavesUnderTargetTrackKey() = runBlocking<Unit> {
        answer = { found }
        val c = coordinator(listenDelayMs = 80L)

        // Start Track A, pause before delay expires -> no lookup.
        c.onPlaybackChanged(this, track("a", "Song A", "Band A"), isPlaying = true, durationMs = 200_000L)
        delay(20L)
        c.onPlaybackChanged(this, track("a", "Song A", "Band A"), isPlaying = false, durationMs = 200_000L)
        delay(120L)
        assertTrue("Paused track must not trigger lookup", asked.isEmpty())
        assertNull(db.trackMetadataDao().get("a"))

        // Start Track A, quickly switch to Track B -> only Track B is queried and saved (AGENTS 7.2).
        c.onPlaybackChanged(this, track("a", "Song A", "Band A"), isPlaying = true, durationMs = 200_000L)
        delay(20L)
        c.onPlaybackChanged(this, track("b", "Song B", "Band B"), isPlaying = true, durationMs = 261_000L)
        delay(200L)
        assertEquals(1, asked.size)
        assertEquals("Song B", asked.single().first.title)
        assertNull(db.trackMetadataDao().get("a"))
        assertEquals(TrackMetadataStatus.FOUND.name, db.trackMetadataDao().get("b")?.status)
    }

    @Test
    fun desktopArchiveExportAndImportPreservesManualGenreAndCatalogMetadata() = runBlocking<Unit> {
        val db2 = openDb("secondary.db")
        try {
            val t = track("k")
            db.musicDao().insertOrUpdateTrack(t)
            coordinator().saveManualGenre(t.trackKey, "Dream Pop")

            db2.musicDao().insertOrUpdateTrack(t)
            db2.trackMetadataDao().save(
                TrackMetadataEntity(
                    trackKey = t.trackKey,
                    status = TrackMetadataStatus.FOUND.name,
                    genres = "Pop",
                    releaseYear = 2021,
                    bpm = 122.0,
                    sources = "genre=itunes;features=reccobeats",
                    fetchedAt = now + 500L
                )
            )

            val encoded = LibraryArchives.encode(LibraryArchives.snapshot(db), "desktop")
            LibraryArchives.merge(db2, LibraryArchives.decode(encoded).data)

            val merged = db2.trackMetadataDao().get(t.trackKey)!!
            assertTrue(merged.hasManualGenre())
            assertEquals(listOf("Dream Pop"), merged.genreList())
            assertEquals(2021, merged.releaseYear)
            assertEquals(122.0, merged.bpm!!, 1e-9)
        } finally {
            db2.close()
        }
    }

    @Test
    fun desktopMetadataSettingsStringsTranslateToEnglish() {
        LirixStrings.currentLanguage = InterfaceLanguage.EN
        val keys = listOf(
            "Данные о треках",
            "Загружать данные о треках из каталогов",
            "Ключ API Last.fm (необязательно)",
            "Сохранить ключ",
            "Очистить загруженные данные",
            "Загруженные данные очищены (ручные жанры сохранены)"
        )
        keys.forEach { ru ->
            val en = LirixStrings.message(ru)
            assertNotEquals("Missing English translation for '$ru'", ru, en)
            assertTrue(en.isNotBlank())
        }
    }
}
