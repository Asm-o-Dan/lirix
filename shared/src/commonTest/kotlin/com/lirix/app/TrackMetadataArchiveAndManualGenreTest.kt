package com.lirix.app

import com.lirix.app.storage.LibraryArchives
import com.lirix.app.storage.LibrarySnapshot
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.TrackMetadataEntity
import com.lirix.app.storage.TrackMetadataStatus
import com.lirix.app.ui.components.TrackMetadataPresenter
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * LRX-04 Slice 1: manual track genre editing (AGENTS 7.1 precedence) and track metadata
 * export/import in [LibraryArchives] with full legacy v1/v2 checksum compatibility.
 */
class TrackMetadataArchiveAndManualGenreTest {
    private var previousLanguage = InterfaceLanguage.EN

    @Before fun saveLang() {
        previousLanguage = LirixStrings.currentLanguage
        LirixStrings.currentLanguage = InterfaceLanguage.RU
    }

    @After fun restoreLang() {
        LirixStrings.currentLanguage = previousLanguage
    }

    private fun track(key: String = "k") = TrackEntity(key, "Nightmare", "Deuce", sourcePackage = "player")

    private fun automaticFound(key: String = "k", genres: String = "Rock|Metal", fetchedAt: Long = 100L) = TrackMetadataEntity(
        trackKey = key,
        status = TrackMetadataStatus.FOUND.name,
        genres = genres,
        releaseYear = 2018,
        durationMs = 261_000L,
        isrc = "USDPK1700195",
        bpm = 165.0,
        musicalKey = 7,
        musicalMode = 1,
        energy = 0.92,
        valence = 0.25,
        tags = "nu metal",
        sources = "genre=itunes;features=reccobeats",
        fetchedAt = fetchedAt
    )

    @Test fun manualGenreParsingNormalizesDeduplicatesAndCapsValues() {
        assertEquals(
            listOf("Post-Punk", "Indie Rock", "Shoegaze", "New Wave", "Dream Pop"),
            TrackMetadataEntity.parseManualGenres("  Post-Punk, post-punk; Indie Rock | Shoegaze, New Wave, Dream Pop, Extra ")
        )
        assertEquals(listOf("Synthpop"), TrackMetadataEntity.parseManualGenres("Synth\u202Epop\u0000"))
        assertTrue(TrackMetadataEntity.parseManualGenres(" , ; | ").isEmpty())
        assertEquals(TrackMetadataEntity.MAX_GENRE_LENGTH, TrackMetadataEntity.parseManualGenres("a".repeat(120)).single().length)
    }

    @Test fun applyManualGenrePreservesAutomaticFieldsAndClearsCleanly() {
        val existing = automaticFound()
        val edited = TrackMetadataEntity.applyManualGenre(existing, "k", "Post-Punk, Indie", now = 200L)!!
        assertTrue(edited.hasManualGenre())
        assertTrue(edited.hasConfirmedAutomaticResult())
        assertEquals(TrackMetadataStatus.FOUND.name, edited.status)
        assertEquals(listOf("Post-Punk", "Indie"), edited.genreList())
        assertEquals(2018, edited.releaseYear)
        assertEquals(165.0, edited.bpm!!, 1e-9)
        assertEquals("user", edited.sourceMap()["genre"])
        assertEquals("reccobeats", edited.sourceMap()["features"])

        // Clearing manual genre keeps existing catalogue features.
        val clearedWithFeatures = TrackMetadataEntity.applyManualGenre(edited, "k", "  ", now = 300L)!!
        assertFalse(clearedWithFeatures.hasManualGenre())
        assertNull(clearedWithFeatures.genres)
        assertEquals(165.0, clearedWithFeatures.bpm!!, 1e-9)
        assertNull(clearedWithFeatures.sourceMap()["genre"])

        // Manual-only row cleared returns null so the row can be deleted.
        val manualOnly = TrackMetadataEntity.applyManualGenre(null, "m", "Ambient", now = 10L)!!
        assertTrue(manualOnly.hasManualGenre())
        assertFalse(manualOnly.hasConfirmedAutomaticResult())
        assertFalse(manualOnly.hasAutomaticLookupResult())
        assertNull(TrackMetadataEntity.applyManualGenre(manualOnly, "m", "", now = 20L))
    }

    @Test fun mergeWithAutomaticNeverOverwritesManualGenre() {
        val manualOnly = TrackMetadataEntity.applyManualGenre(null, "k", "Darkwave", now = 50L)!!
        val mergedFound = TrackMetadataEntity.mergeWithAutomatic(manualOnly, automaticFound(fetchedAt = 100L))
        assertTrue(mergedFound.hasManualGenre())
        assertEquals(listOf("Darkwave"), mergedFound.genreList())
        assertEquals(2018, mergedFound.releaseYear)
        assertEquals(165.0, mergedFound.bpm!!, 1e-9)
        assertEquals("user", mergedFound.sourceMap()["genre"])
        assertEquals("reccobeats", mergedFound.sourceMap()["features"])

        // NOT_FOUND / AMBIGUOUS must not downgrade a manual genre row.
        val notFound = TrackMetadataEntity("k", TrackMetadataStatus.NOT_FOUND.name, fetchedAt = 150L)
        val mergedMissing = TrackMetadataEntity.mergeWithAutomatic(manualOnly, notFound)
        assertEquals(TrackMetadataStatus.FOUND.name, mergedMissing.status)
        assertEquals(listOf("Darkwave"), mergedMissing.genreList())
        assertTrue(mergedMissing.hasManualGenre())
        assertTrue(mergedMissing.hasAutomaticLookupResult())
        assertFalse(mergedMissing.hasConfirmedAutomaticResult())
    }

    @Test fun stripAutomaticCatalogDataKeepsManualGenresAndRemovesCacheOnlyRows() {
        assertNull(TrackMetadataEntity.stripAutomaticCatalogData(automaticFound()))

        val combined = TrackMetadataEntity.applyManualGenre(automaticFound(), "k", "Post-Punk", now = 200L)!!
        val stripped = TrackMetadataEntity.stripAutomaticCatalogData(combined)!!
        assertTrue(stripped.hasManualGenre())
        assertEquals(listOf("Post-Punk"), stripped.genreList())
        assertNull(stripped.bpm)
        assertNull(stripped.releaseYear)
        assertNull(stripped.energy)
        assertEquals("genre=user", stripped.sources)
    }

    @Test fun archivesRoundTripTrackMetadataAndStayCompatibleWithLegacyEmptyArchives() {
        val legacyEncoded = LibraryArchives.encode(LibrarySnapshot(tracks = listOf(track())), "test")
        assertFalse("Legacy archive without metadata must omit trackMetadata for checksum compatibility", legacyEncoded.contains("trackMetadata"))
        assertTrue(LibraryArchives.decode(legacyEncoded).data.trackMetadata.isEmpty())

        val manual = TrackMetadataEntity.applyManualGenre(automaticFound(), "k", "Post-Punk", now = 500L)!!
        val withMeta = LibraryArchives.encode(LibrarySnapshot(tracks = listOf(track()), trackMetadata = listOf(manual)), "test")
        assertTrue(withMeta.contains("trackMetadata"))
        val decoded = LibraryArchives.decode(withMeta)
        assertEquals(listOf(manual), decoded.data.trackMetadata)
    }

    @Test fun archiveMergeEnforcesManualGenrePrecedenceAndFillsMissingAutomaticFields() {
        val localManual = TrackMetadataEntity.applyManualGenre(null, "k1", "Post-Punk", now = 100L)!!
        val incomingAuto = automaticFound("k1", genres = "Rock", fetchedAt = 999L)

        val localAuto = automaticFound("k2", genres = "Pop", fetchedAt = 999L)
        val incomingManual = TrackMetadataEntity.applyManualGenre(null, "k2", "Synthwave", now = 100L)!!

        val localOlderManual = TrackMetadataEntity.applyManualGenre(null, "k3", "Old Genre", now = 100L)!!
        val incomingNewerManual = TrackMetadataEntity.applyManualGenre(null, "k3", "New Genre", now = 200L)!!

        val localFound = automaticFound("k4", genres = "Jazz", fetchedAt = 100L)
        val incomingNotFound = TrackMetadataEntity("k4", TrackMetadataStatus.NOT_FOUND.name, fetchedAt = 500L)

        val plan = LibraryArchives.plan(
            local = LibrarySnapshot(trackMetadata = listOf(localManual, localAuto, localOlderManual, localFound)),
            incoming = LibrarySnapshot(trackMetadata = listOf(incomingAuto, incomingManual, incomingNewerManual, incomingNotFound))
        )
        val byKey = plan.data.trackMetadata.associateBy { it.trackKey }

        // k1: local manual genre beats newer incoming automatic genre, while adopting incoming bpm/year.
        assertEquals(listOf("Post-Punk"), byKey["k1"]!!.genreList())
        assertTrue(byKey["k1"]!!.hasManualGenre())
        assertEquals(165.0, byKey["k1"]!!.bpm!!, 1e-9)

        // k2: incoming manual genre beats newer local automatic genre, keeping local bpm/year.
        assertEquals(listOf("Synthwave"), byKey["k2"]!!.genreList())
        assertTrue(byKey["k2"]!!.hasManualGenre())
        assertEquals(165.0, byKey["k2"]!!.bpm!!, 1e-9)

        // k3: both manual -> newer edit wins.
        assertEquals(listOf("New Genre"), byKey["k3"]!!.genreList())

        // k4: confirmed FOUND beats newer NOT_FOUND.
        assertEquals(TrackMetadataStatus.FOUND.name, byKey["k4"]!!.status)
        assertEquals(listOf("Jazz"), byKey["k4"]!!.genreList())
    }

    @Test fun archiveValidationRejectsMalformedTrackMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            LibraryArchives.encode(
                LibrarySnapshot(trackMetadata = listOf(TrackMetadataEntity("", TrackMetadataStatus.FOUND.name, fetchedAt = 1L))),
                "test"
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            LibraryArchives.encode(
                LibrarySnapshot(trackMetadata = listOf(TrackMetadataEntity("k", "BOGUS_STATUS", fetchedAt = 1L))),
                "test"
            )
        }
    }

    @Test fun presenterShowsManualGenreProvenanceInRussianAndEnglish() {
        val manualOnly = TrackMetadataEntity.applyManualGenre(null, "k", "Post-Punk", now = 10L)!!
        assertEquals("Жанр указан вами", TrackMetadataPresenter.view(manualOnly, enabled = false).note)
        val combined = TrackMetadataEntity.applyManualGenre(automaticFound(), "k", "Post-Punk", now = 20L)!!
        assertNotNull(TrackMetadataPresenter.view(combined, enabled = true).note)
        assertTrue(TrackMetadataPresenter.view(combined, enabled = true).note!!.startsWith("Жанр указан вами · Данные каталогов: ReccoBeats."))

        LirixStrings.currentLanguage = InterfaceLanguage.EN
        assertEquals("Genre set by you", TrackMetadataPresenter.view(manualOnly, enabled = false).note)
        assertTrue(TrackMetadataPresenter.view(combined, enabled = true).note!!.startsWith("Genre set by you · Catalogue data: ReccoBeats."))
    }
}
