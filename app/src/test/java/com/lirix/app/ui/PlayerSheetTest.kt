package com.lirix.app.ui

import com.lirix.app.ingestion.LivePlaybackSnapshot
import com.lirix.app.storage.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the player sheet goes when it is let go, and which song the hub and the player agree on. */
class PlayerSheetTest {
    @Test fun aFlingDecidesByItsDirection() {
        assertTrue(sheetOpensOnRelease(progress = 0.1f, velocity = 2f))
        assertFalse(sheetOpensOnRelease(progress = 0.95f, velocity = -2f))
    }

    @Test fun aSlowReleaseGoesToTheNearerEnd() {
        assertTrue(sheetOpensOnRelease(progress = 0.8f, velocity = -0.3f))
        assertFalse(sheetOpensOnRelease(progress = 0.4f, velocity = 0.3f))
    }

    private fun track(key: String) = TrackEntity(trackKey = key, title = key, artist = "Artist", sourcePackage = "test")

    @Test fun aSongOpenedFromTheLibraryWinsOverAPausedOne() {
        val paused = LivePlaybackSnapshot("test", "Paused", "Artist", isPlaying = false, basePositionMs = 0L, lastPositionUpdateTimeMs = 0L)
        val recent = listOf(track("last"), track("opened").copy(plainLyrics = "words"))
        assertEquals("words", resolveCurrentTrack(paused, track("opened"), null, recent)?.plainLyrics)
        assertEquals("Paused", resolveCurrentTrack(paused, null, null, recent)?.title)
        // Music that really plays is always what is shown.
        assertEquals("Paused", resolveCurrentTrack(paused.copy(isPlaying = true), track("opened"), null, recent)?.title)
    }

    @Test fun withoutAPlayerTheLastHeardSongIsShown() {
        assertEquals("last", resolveCurrentTrack(null, null, null, listOf(track("last"), track("older")))?.trackKey)
        assertNull(resolveCurrentTrack(null, null, null, emptyList()))
    }
}
