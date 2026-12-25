package com.lirix.app.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Unit tests for [DiagnosticBuffer] and [DiagnosticRedactor] (LRX-11 / ROADMAP B7).
 * Verifies bounded ring-buffer eviction and strict privacy redaction of lyrics, track names,
 * URL queries, credentials, tokens, emails, and user filesystem paths.
 */
class DiagnosticLogTest {

    @Test
    fun ring_buffer_evicts_oldest_entries_at_capacity_and_tracks_count() {
        var now = 1_700_000_000_000L
        val buffer = DiagnosticBuffer(maxEntries = 3, clock = { now.also { now += 1_000L } })

        assertEquals(0, buffer.count())
        assertEquals(0, buffer.countFlow.value)

        for (i in 1..5) {
            buffer.record(DiagnosticLevel.ERROR, "Sync", "HTTP timeout attempt #$i")
        }

        val items = buffer.snapshot()
        assertEquals(3, items.size)
        assertEquals(3, buffer.countFlow.value)
        assertEquals(listOf("HTTP timeout attempt #3", "HTTP timeout attempt #4", "HTTP timeout attempt #5"), items.map { it.message })

        buffer.clear()
        assertEquals(0, buffer.count())
        assertEquals(0, buffer.countFlow.value)
        assertTrue(buffer.snapshot().isEmpty())
    }

    @Test
    fun note_keeps_only_the_latest_lines_about_a_subject_and_is_redacted() {
        val buffer = DiagnosticBuffer(maxEntries = 3, clock = { 1_700_000_000_000L })
        buffer.note("Buttons", listOf("Next in player 1.0", "Command: no reaction"))
        buffer.note("Buttons", listOf("Previous in player 1.0", "title='Yesterday' ignored"))
        assertEquals(1, buffer.countFlow.value)
        val report = buffer.formatReport(DiagnosticEnvironment("Android", "1", "15", "ru"))
        assertTrue("Previous in player 1.0" in report)
        assertFalse("Next in player 1.0" in report, "Only the last press is kept")
        assertFalse("Yesterday" in report)
        buffer.record(DiagnosticLevel.WARN, "Tag", "Something")
        assertEquals(2, buffer.countFlow.value)
        repeat(20) { buffer.note("Subject $it", listOf("line")) }
        assertEquals(8, buffer.notes().size)
        buffer.clear()
        assertEquals(0, buffer.countFlow.value)
        assertTrue(buffer.notes().isEmpty())
    }

    @Test
    fun redactor_strips_lyrics_lrc_lines_multiline_text_and_track_names() {
        val samples = listOf(
            "[00:12.34]Secret chorus line one" to listOf("Secret", "chorus"),
            "First verse line\nSecond verse line with private lyrics" to listOf("Second", "private lyrics"),
            "Error fetching lyrics for Bohemian Rhapsody" to listOf("Bohemian", "Rhapsody"),
            "AmDm chords rejected: content does not match song 'Echo Lane' - 'Rain'" to listOf("Echo Lane", "Rain"),
            "Lookup failed title='Yesterday' artist=\"The Beatles\" lyrics=Suddenly" to listOf("Yesterday", "Beatles", "Suddenly"),
            "Rule failed for «Тайная песня»" to listOf("Тайная", "песня")
        )

        for ((raw, forbidden) in samples) {
            val redacted = DiagnosticRedactor.redact(raw)
            for (word in forbidden) {
                assertFalse(redacted.contains(word, ignoreCase = true), "Expected '$word' redacted from: $redacted")
            }
        }
    }

    @Test
    fun redactor_strips_url_queries_credentials_tokens_emails_and_local_paths() {
        val raw = buildString {
            append("Request failed https://user:superpass@lrclib.net/api/get?artist_name=Echo&track_name=Rain ")
            append("and https://ws.audioscrobbler.com/2.0/?api_key=0123456789abcdef0123456789abcdef ")
            append("Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.secret ")
            append("token=ghp_1234567890abcdef1234567890 ")
            append("at C:\\Users\\Daniil\\Documents\\track.lrc ")
            append("or /Users/alice/.lirix/cache.db ")
            append("or /storage/emulated/0/Music/private.mp3 ")
            append("contact alice@example.com")
        }

        val redacted = DiagnosticRedactor.redact(raw, maxLength = 500)

        // Safe diagnostic hostnames survive
        assertTrue(redacted.contains("https://[redacted]@lrclib.net/api/get?[redacted]"), redacted)
        assertTrue(redacted.contains("https://ws.audioscrobbler.com/2.0/?[redacted]"), redacted)

        // Sensitive fields are completely absent
        val forbidden = listOf(
            "superpass", "artist_name", "Echo", "track_name", "Rain",
            "0123456789abcdef", "eyJhbGci", "ghp_", "Daniil", "track.lrc",
            "alice", "cache.db", "private.mp3", "alice@example.com"
        )
        for (secret in forbidden) {
            assertFalse(redacted.contains(secret, ignoreCase = true), "Secret '$secret' leaked into: $redacted")
        }
    }

    @Test
    fun throwable_summary_redacts_message_and_bounds_stack_trace() {
        val ex = IllegalStateException("Failed reading C:\\Users\\Bob\\lyrics.txt for 'Secret Artist' - 'Secret Song'")
        val (summary, trace) = DiagnosticRedactor.summarizeThrowable(ex)

        assertTrue(summary.startsWith("java.lang.IllegalStateException:"), summary)
        assertFalse(summary.contains("Bob"), summary)
        assertFalse(summary.contains("Secret Artist"), summary)
        assertFalse(summary.contains("Secret Song"), summary)
        assertTrue(trace != null && trace.contains("DiagnosticLogTest"))
    }

    @Test
    fun format_report_produces_clean_empty_and_populated_reports_without_leaks() {
        val env = DiagnosticEnvironment(
            platform = "Desktop",
            appVersion = "1.4.0",
            osVersion = "Windows 11",
            locale = "ru-RU"
        )
        val buffer = DiagnosticBuffer(maxEntries = 10, clock = { 1_765_000_000_000L })

        val emptyReport = buffer.formatReport(env, generatedAtMs = 1_765_000_000_000L)
        assertTrue(emptyReport.contains("Lirix Diagnostic Report (local, no automatic telemetry)"))
        assertTrue(emptyReport.contains("Entries: 0 / 10"))
        assertTrue(emptyReport.contains("No warnings or errors recorded in this session."))

        buffer.record(
            DiagnosticLevel.ERROR,
            "DesktopLyricsService",
            "Error fetching lyrics for My Secret Track",
            RuntimeException("HTTP 502 from https://lrclib.net/api/get?track_name=MySecret")
        )
        val populated = buffer.formatReport(env, generatedAtMs = 1_765_000_005_000L)
        assertTrue(populated.contains("Entries: 1 / 10"))
        assertTrue(populated.contains("[ERROR] [DesktopLyricsService]"))
        assertTrue(populated.contains("https://lrclib.net/api/get?[redacted]"))
        assertFalse(populated.contains("My Secret Track"))
        assertFalse(populated.contains("MySecret"))
    }
}
