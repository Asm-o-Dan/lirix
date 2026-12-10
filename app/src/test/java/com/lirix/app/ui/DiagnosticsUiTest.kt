package com.lirix.app.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lirix.app.LirixApp
import com.lirix.app.diagnostics.DiagnosticLevel
import com.lirix.app.diagnostics.DiagnosticLog
import com.lirix.app.ui.settings.DiagnosticsDialog
import com.lirix.app.ui.settings.DiagnosticsReportExporter
import com.lirix.app.ui.theme.LirixTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import timber.log.Timber

/**
 * LRX-11 / ROADMAP B7:
 * Verifies Android local diagnostics capture (WARN/ERROR only, redacted), manual share flow,
 * clear action, touch targets >= 48 dp, and cache file export without automatic telemetry.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DiagnosticsUiTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        DiagnosticLog.clear()
    }

    @After
    fun tearDown() {
        DiagnosticLog.clear()
    }

    @Test
    fun timber_tree_captures_only_warn_and_error_with_redaction() {
        val tree = LirixApp.DiagnosticTimberTree()
        Timber.plant(tree)
        try {
            Timber.tag("Player").d("Debug track title=HiddenSong")
            Timber.tag("Player").i("Info track title=HiddenSong")
            assertEquals(0, DiagnosticLog.count())

            Timber.tag("Lyrics").w("Error fetching lyrics for Private Song Title")
            Timber.tag("Hub").e(
                RuntimeException("boom"),
                "Request failed https://api.example.org/v1?token=abcdef0123456789abcdef0123456789"
            )
        } finally {
            Timber.uproot(tree)
        }

        val entries = DiagnosticLog.snapshot()
        assertEquals(2, entries.size)
        assertEquals(DiagnosticLevel.WARN, entries[0].level)
        assertFalse(entries[0].message.contains("Private Song Title"))
        assertEquals(DiagnosticLevel.ERROR, entries[1].level)
        assertFalse(entries[1].message.contains("abcdef0123456789"))
        assertTrue(entries[1].message.contains("https://api.example.org/v1?[redacted]"))
    }

    @Test
    fun diagnostics_dialog_shares_redacted_report_and_clears_log() {
        DiagnosticLog.record(
            DiagnosticLevel.ERROR,
            "Network",
            "Error fetching lyrics for Very Private Song from https://lrclib.net/api/get?q=VeryPrivate"
        )
        var capturedReport: String? = null

        rule.setContent {
            LirixTheme {
                DiagnosticsDialog(
                    onDismiss = {},
                    onShare = { text ->
                        capturedReport = text
                        true
                    }
                )
            }
        }

        rule.onNodeWithTag("diagnostics-dialog").assertIsDisplayed()
        rule.onNodeWithTag("diagnostics-share").assertHeightIsAtLeast(48.dp).assertIsEnabled().performClick()

        val report = capturedReport
        assertNotNull("Manual share button must emit formatted report", report)
        assertTrue(report!!.contains("Lirix Diagnostic Report (local, no automatic telemetry)"))
        assertTrue(report.contains("Entries: 1 / 200"))
        assertFalse("Track title must never appear in report", report.contains("Very Private Song"))
        assertFalse("URL query must never appear in report", report.contains("VeryPrivate"))

        rule.onNodeWithTag("diagnostics-clear").performScrollTo().assertHeightIsAtLeast(48.dp).assertIsEnabled().performClick()
        assertEquals(0, DiagnosticLog.count())
        rule.onNodeWithTag("diagnostics-clear").assertIsNotEnabled()
    }

    @Test
    fun report_exporter_writes_sanitized_report_to_cache_diagnostics_dir() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val content = "Lirix Diagnostic Report (local, no automatic telemetry)\nEntries: 0 / 200\n"
        val file = DiagnosticsReportExporter.writeReportFile(context, content)
        assertTrue(file.isFile)
        assertEquals("diagnostics", file.parentFile?.name)
        assertEquals(DiagnosticsReportExporter.FILE_NAME, file.name)
        assertEquals(content, file.readText(Charsets.UTF_8))
    }
}
