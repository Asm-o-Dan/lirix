package com.lirix.app

import android.app.Application
import android.util.Log
import com.lirix.app.diagnostics.DiagnosticLevel
import com.lirix.app.diagnostics.DiagnosticLog
import com.lirix.app.ingestion.MediaSessionCollector
import com.lirix.app.storage.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Application entry point for Lirix.
 * Initializes logging, database pre-warming, and media session tracking.
 */
class LirixApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var mediaCollector: MediaSessionCollector

    override fun onCreate() {
        super.onCreate()

        // Structured logging + local privacy-redacted ring buffer (ROADMAP B7; no telemetry).
        Timber.plant(Timber.DebugTree(), DiagnosticTimberTree())
        Timber.i("Lirix application initialized.")

        // LRC Hub settings, before anything that looks up lyrics (off by default: no network until the user opts in).
        com.lirix.app.feature.lrchub.LrcHubSettings.of(this)

        // Pre-warm Room database connection
        appScope.launch {
            val db = AppDatabase.getInstance(this@LirixApp)
            val count = db.musicDao().getRecentTracks(1).size
            Timber.i("Room Database warmed up. Stored recent tracks: %d", count)
        }

        // Initialize MediaSession collector
        mediaCollector = MediaSessionCollector.getInstance(this)
        mediaCollector.startListening()

        // Site rules for script-built pages get a hidden, budgeted page renderer.
        com.lirix.app.ui.RuleWebViewRenderer.installForBackgroundRules(this)

        // Create lyrics notification channel
        com.lirix.app.feature.MusicLyricsNotificationManager.initChannel(this)
    }

    /** Captures WARN/ERROR Timber logs into the local redacted [DiagnosticLog] ring buffer. */
    internal class DiagnosticTimberTree : Timber.Tree() {
        override fun isLoggable(tag: String?, priority: Int): Boolean = priority >= Log.WARN

        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            if (priority < Log.WARN) return
            val level = if (priority >= Log.ERROR) DiagnosticLevel.ERROR else DiagnosticLevel.WARN
            DiagnosticLog.record(level, tag ?: "Lirix", message, t)
        }
    }
}
