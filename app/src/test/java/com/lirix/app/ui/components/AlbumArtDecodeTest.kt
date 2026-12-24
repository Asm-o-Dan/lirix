package com.lirix.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/** A cover is read at the size it is shown at, never smaller. */
class AlbumArtDecodeTest {
    @Test fun aRowGetsASmallPictureAndALargeSlotALargeOne() {
        assertEquals(192, albumArtStep(130))
        assertEquals(192, albumArtStep(192))
        assertEquals(512, albumArtStep(193))
        assertEquals(1280, albumArtStep(1000))
        assertEquals(1280, albumArtStep(4000))
    }

    @Test fun samplingNeverGoesBelowTheTarget() {
        assertEquals(1, albumArtSampleSize(300, 300, 192))
        assertEquals(2, albumArtSampleSize(640, 640, 192))
        assertEquals(4, albumArtSampleSize(1000, 1000, 192))
        // The shorter side decides: the picture is cropped to a square.
        assertEquals(1, albumArtSampleSize(2000, 300, 192))
        assertEquals(1, albumArtSampleSize(100, 100, 1280))
    }
}
