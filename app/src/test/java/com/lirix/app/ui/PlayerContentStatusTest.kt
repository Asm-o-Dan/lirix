package com.lirix.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerContentStatusTest {
    private fun status(timed: Boolean = false, plain: Boolean = false, searching: Boolean = false, offline: Boolean = false) =
        playerSourceStatus(timed, plain, searching, offline)

    @Test fun nothingIsPromisedWithoutWords() = assertNull(status())

    @Test fun timedWordsWinOverPlainOnes() {
        assertEquals(PlayerSourceStatus.SYNCED, status(timed = true, plain = true))
        assertEquals(PlayerSourceStatus.UNSYNCED, status(plain = true))
    }

    @Test fun aBackgroundSearchDoesNotHideTheWordsAlreadyShown() {
        assertEquals(PlayerSourceStatus.SEARCHING, status(searching = true))
        assertEquals(PlayerSourceStatus.UNSYNCED, status(plain = true, searching = true))
    }

    @Test fun offlineSaysWhetherASavedCopyIsShown() {
        assertEquals(PlayerSourceStatus.OFFLINE_CACHE, status(timed = true, offline = true))
        assertEquals(PlayerSourceStatus.OFFLINE, status(searching = true, offline = true))
    }
}
