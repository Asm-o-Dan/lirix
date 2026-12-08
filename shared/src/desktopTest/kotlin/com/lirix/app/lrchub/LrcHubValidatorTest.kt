package com.lirix.app.lrchub

import com.lirix.app.lrchub.LrcHubValidator.Check
import com.lirix.app.lrchub.LrcHubValidator.Reason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The same cases as lrc-hub/test/validation.test.ts: client and server must agree. */
class LrcHubValidatorTest {
    private fun lrc(tag: String, lines: Int = 6, startSec: Int = 5) = (0 until lines).joinToString("\n") { i ->
        val total = startSec + i * 4
        String.format(java.util.Locale.ROOT, "[%02d:%02d.00]%s line %d", total / 60, total % 60, tag, i + 1)
    }

    private fun reason(text: String, durationMs: Long = 0) = assertIs<Check.Invalid>(LrcHubValidator.validate(text, durationMs)).reason

    @Test fun goldenLrcCanonicalisesLikeTheWorker() {
        val check = assertIs<Check.Valid>(LrcHubValidator.validate(LrcHubGolden.lrc("raw")))
        assertEquals(LrcHubGolden.lrc("canonical"), check.canonical)
        assertEquals(10, check.timedLines)
        assertEquals(62_125L, check.lastTimestampMs)
        assertEquals(LrcHubGolden.lrc("contentSha256"), LrcHubCrypto.sha256Hex(check.canonical.toByteArray()))
        assertEquals(LrcHubGolden.lrc("plain"), LrcHubValidator.syncedToPlain(LrcHubGolden.lrc("raw")))
    }

    @Test fun structureRules() {
        assertEquals(Reason.TOO_FEW_LINES, reason(lrc("x", 4)))
        assertEquals(Reason.TOO_FEW_LINES, reason(lrc("x", 4) + "\n[00:40.00]\n[00:44.00]   "))
        assertEquals(Check.Invalid(Reason.DECREASING_TIMESTAMPS, 3),
            LrcHubValidator.validate(listOf("[00:10.00]a", "[00:12.00]b", "[00:11.99]c", "[00:14.00]d", "[00:15.00]e", "[00:16.00]f").joinToString("\n")))
        assertEquals(Reason.BAD_TIMESTAMP, reason(lrc("x", 5) + "\n[01:60.00]late"))
        assertEquals(Reason.BAD_TIMESTAMP, reason(lrc("x", 5) + "\n[1:02.00]short"))
        assertEquals(Reason.BAD_TIMESTAMP, reason(lrc("x", 5) + "\n[01:02:00]colon"))
        assertEquals(Reason.MULTIPLE_TIMESTAMPS, reason(lrc("x", 5) + "\n[01:02.00][01:30.00]twice"))
        assertEquals(Reason.UNTIMED_LINE, reason(lrc("x", 5) + "\nuntimed words"))
        assertEquals(Reason.MARKUP, reason(lrc("x", 5) + "\n[00:59.00]<b>bold</b>"))
        assertIs<Check.Valid>(LrcHubValidator.validate("[ar:Someone]\n\n" + lrc("x", 5) + "\n[00:59.00]I <3 you"))
        val ms = assertIs<Check.Valid>(LrcHubValidator.validate(listOf("[00:01.005]a", "[00:01.005]b", "[00:01.01]c", "[00:02.999]d", "[59:59.99]e").joinToString("\n")))
        assertEquals(59 * 60_000L + 59_990, ms.lastTimestampMs)
    }

    @Test fun hiddenCharactersAreRefusedButScriptJoinersAreNot() {
        for (bad in listOf("\u202e", "\u2066", "\u2069", "\u200f", "\u061c", "\u0000", "\u0007", "\u0085", "\ufeff", "\u200b", "\u2028", "\ufffd", "\ud800")) {
            assertEquals(Reason.FORBIDDEN_CHARACTER, reason(lrc("x", 5) + "\n[00:59.00]evil${bad}text"), "U+%04x".format(bad[0].code))
        }
        assertIs<Check.Valid>(LrcHubValidator.validate(lrc("x", 5).replace("\n", "\r\n") + "\r\n[00:59.00]tab\there \u200c\u200d"))
    }

    @Test fun sizeAndDurationLimits() {
        val long = "я".repeat(500)
        assertEquals(Reason.LINE_TOO_LONG, reason(lrc("x", 5) + "\n[00:59.00]${long}x"))
        assertIs<Check.Valid>(LrcHubValidator.validate(lrc("x", 5) + "\n[00:59.00]$long"))
        val big = (0 until 130).joinToString("\n") { i -> String.format(java.util.Locale.ROOT, "[%02d:%02d.00]%s", i / 60, i % 60, "ж".repeat(255)) }
        assertEquals(Reason.TOO_LARGE, reason(big))
        assertEquals(Reason.TOO_MANY_LINES, reason(lrc("x", 501, 0)))
        assertEquals(Reason.BEYOND_DURATION, reason(lrc("x", 6), 10_000))
        assertIs<Check.Valid>(LrcHubValidator.validate(lrc("x", 6), 15_000))
        assertTrue(LrcHubValidator.isDurationMs(0) && LrcHubValidator.isDurationMs(10_000) && LrcHubValidator.isDurationMs(3_600_000))
        assertTrue(!LrcHubValidator.isDurationMs(9_999) && !LrcHubValidator.isDurationMs(3_600_001))
        assertEquals(0L, LrcHubValidator.wireDuration(5_000))
        assertEquals(0L, LrcHubValidator.wireDuration(4_000_000))
        assertEquals(215_000L, LrcHubValidator.wireDuration(215_000))
    }
}
