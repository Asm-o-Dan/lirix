package com.lirix.app.lrchub

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LrcHubFingerprintTest {
    @Test fun goldenVectorsNormaliseAndHashLikeTheWorker() {
        assertTrue(LrcHubGolden.fingerprints.size >= 15)
        for (v in LrcHubGolden.fingerprints) {
            assertEquals(v.normArtist, LrcHubFingerprint.normalizeTrackField(v.artist), "artist of $v")
            assertEquals(v.normTitle, LrcHubFingerprint.normalizeTrackField(v.title), "title of $v")
            assertEquals(v.trackFp, LrcHubFingerprint.computeTrackFingerprint(v.artist, v.title), "fp of $v")
        }
    }

    @Test fun editionNoiseIsRemovedButMeaningfulVersionsStay() {
        val n = LrcHubFingerprint::normalizeTrackField
        assertEquals("song live", n("Song (Live) [Remastered]"))
        assertEquals("song", n("Song (Official Video HD)"))
        assertEquals("song remix", n("Song (Remix)"))
        assertEquals("song acoustic", n("Song - Acoustic"))
        assertEquals("song", n("Song - 2015 Digital Remaster"))
        assertEquals("song", n("Song – Single Version"))
        assertEquals("defeated feathers", n("Defeated Feathers"))
        assertEquals("song title tab", n("Song\u00a0Title\tTab"))
        assertEquals("", n("!!!"))
    }

    @Test fun differentRecordingsGetDifferentFingerprintsAndCaseDoesNot() {
        val studio = LrcHubFingerprint.computeTrackFingerprint("Земфира", "Ромашки")
        assertEquals(studio, LrcHubFingerprint.computeTrackFingerprint("ЗЕМФИРА", "  ромашки (Remastered) "))
        assertTrue(studio != LrcHubFingerprint.computeTrackFingerprint("Земфира", "Ромашки (Live)"))
        // The separator keeps "ab"+"c" and "a"+"bc" apart.
        assertTrue(LrcHubFingerprint.computeTrackFingerprint("ab", "c") != LrcHubFingerprint.computeTrackFingerprint("a", "bc"))
    }

    @Test fun anUnidentifiableTrackIsRecognised() {
        assertFalse(LrcHubFingerprint.canIdentify("Artist", "???"))
        assertFalse(LrcHubFingerprint.canIdentify("", "Song"))
        assertTrue(LrcHubFingerprint.canIdentify("Кино", "Звезда"))
    }
}
