package com.lirix.app.desktop

import com.lirix.app.diagnostics.DiagnosticEnvironment
import com.lirix.app.diagnostics.DiagnosticLevel
import com.lirix.app.diagnostics.DiagnosticLog
import com.lirix.app.platform.logDebug
import com.lirix.app.platform.logError
import com.lirix.app.platform.logInfo
import com.lirix.app.platform.logWarn
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * LRX-11 / ROADMAP B7:
 * Verifies Desktop `LirixLog` hooks into the shared local [DiagnosticLog] ring buffer for WARN/ERROR
 * only, strips track titles/lyrics/paths/queries, and provides RU/EN UI strings.
 */
class DesktopDiagnosticsTest {
    private var previousLanguage = InterfaceLanguage.RU

    @Before
    fun setUp() {
        previousLanguage = LirixStrings.currentLanguage
        DiagnosticLog.clear()
    }

    @After
    fun tearDown() {
        LirixStrings.currentLanguage = previousLanguage
        DiagnosticLog.clear()
    }

    @Test
    fun desktop_logger_records_only_warn_and_error_with_redaction() {
        logDebug("DesktopLyricsService", "Debug message for Secret Song")
        logInfo("DesktopLyricsService", "LrcLib match found using 'Echo Lane' - 'Rain'")
        assertEquals(0, DiagnosticLog.count())

        logWarn("DesktopLyricsService", "AmDm chords rejected: content does not match song 'Echo Lane' - 'Rain' (https://amdm.ru/search/?q=Echo+Lane)")
        logError(
            "DesktopLyricsService",
            "Error fetching lyrics for Hidden Title at C:\\Users\\Daniil\\AppData\\Local\\Lirix\\cache.txt",
            IllegalStateException("HTTP 503 with api_key=0123456789abcdef0123456789abcdef")
        )

        val snapshot = DiagnosticLog.snapshot()
        assertEquals(2, snapshot.size)
        assertEquals(DiagnosticLevel.WARN, snapshot[0].level)
        assertEquals(DiagnosticLevel.ERROR, snapshot[1].level)

        val report = DiagnosticLog.formatReport(
            DiagnosticEnvironment(
                platform = "Desktop",
                appVersion = "1.4.0",
                osVersion = "Windows 11",
                locale = "en-US"
            )
        )
        assertTrue(report.contains("Platform: Desktop"))
        assertTrue(report.contains("Entries: 2 / 200"))
        assertFalse("Artist must not leak", report.contains("Echo Lane"))
        assertFalse("Title must not leak", report.contains("Hidden Title"))
        assertFalse("Windows username must not leak", report.contains("Daniil"))
        assertFalse("API key must not leak", report.contains("0123456789abcdef"))

        LirixStrings.currentLanguage = InterfaceLanguage.EN
        assertEquals("Diagnostics", LirixStrings.message("Диагностика"))
        assertEquals("Save report", LirixStrings.message("Сохранить отчёт"))
        assertEquals("Clear log", LirixStrings.message("Очистить журнал"))
    }
}
