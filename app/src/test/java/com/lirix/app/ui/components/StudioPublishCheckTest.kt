package com.lirix.app.ui.components

import com.lirix.app.feature.lyrics.KaraokeStudioEngine
import com.lirix.app.lrchub.LrcHubValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * SPEC-LRC-HUB-01: what the Studio offers to publish is its own export in the hub's canonical
 * form, and an LRC the hub would refuse never reaches the confirmation. Plain JVM; the dialog
 * itself is covered by `LrcHubUiTest`.
 */
class StudioPublishCheckTest {
    private fun lrc(lines: Int, stepSec: Int = 4) = (0 until lines).joinToString("\n") { i ->
        String.format(java.util.Locale.ROOT, "[00:%02d.00]Звезда строка %d", 5 + i * stepSec, i)
    }

    private fun session(lrc: String?, plain: String = LrcHubValidator.syncedToPlain(lrc.orEmpty()), durationMs: Long = 60_000) =
        KaraokeStudioEngine.createSession("hub-studio", plain, lrc, durationMs)

    private fun timesMs(lrc: String): List<Long> = lrc.lines().mapNotNull { line ->
        Regex("""^\[(\d{2}):(\d{2})\.(\d{2,3})]""").find(line)?.groupValues?.let { (_, m, s, f) ->
            m.toLong() * 60_000 + s.toLong() * 1_000 + (if (f.length == 2) f.toLong() * 10 else f.toLong())
        }
    }

    @Test fun studioExportIsPublishedInTheHubsCanonicalFormWithTheSameTimingsAndWords() {
        val source = lrc(6)
        val draft = (studioPublishCheck(session(source)) as StudioPublishCheck.Ready).draft
        assertEquals(draft.lrc, (LrcHubValidator.validate(draft.lrc) as LrcHubValidator.Check.Valid).canonical)
        assertEquals(LrcHubValidator.syncedToPlain(source), LrcHubValidator.syncedToPlain(draft.lrc))
        assertEquals(timesMs(source), timesMs(draft.lrc))
        assertEquals(6, draft.lineCount)
        assertEquals(60_000L, draft.durationMs)
    }

    @Test fun lrcTheHubWouldRefuseNeverReachesTheConfirmation() {
        assertEquals(StudioPublishCheck.Rejected(LrcHubValidator.Reason.TOO_FEW_LINES.name), studioPublishCheck(session(lrc(3))))
    }

    @Test fun nothingIsOfferedWhileTheStudioCannotExport() {
        assertNull("unsynced lines", studioPublishCheck(session(lrc = null, plain = "a\nb\nc\nd\ne\nf")))
    }
}
