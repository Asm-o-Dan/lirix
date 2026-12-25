package com.lirix.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.lirix.app.classifier.ShareIntentClassifier
import com.lirix.app.classifier.SharedMediaPayload
import com.lirix.app.feature.MusicLyricsNotificationManager
import com.lirix.app.feature.ParsedTrackInfo
import com.lirix.app.storage.ThemePreferencesRepository
import com.lirix.app.ui.AppScaffold
import com.lirix.app.ui.LirixTheme
import com.lirix.app.ui.theme.SystemBarsFor
import com.lirix.app.ui.i18n.LocalizedAppContent
import timber.log.Timber

/**
 * Main host activity for the Jetpack Compose EventEngine application.
 */
class MainActivity : ComponentActivity() {

    private var initialLyricsTrack by mutableStateOf<ParsedTrackInfo?>(null)
    /** The notification was tapped and the player has not been opened for it yet. */
    private var playerRequested by mutableStateOf(false)
    private var sharedPayload by mutableStateOf<SharedMediaPayload?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Timber.i("POST_NOTIFICATIONS granted")
        } else {
            Timber.w("POST_NOTIFICATIONS denied by user")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Request POST_NOTIFICATIONS on Android 13+ (Poco M7)
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        // A turned screen or a start from Recents brings the old intent again: it has been answered already.
        if (savedInstanceState != null) {
            initialLyricsTrack = savedInstanceState.getStringArray(STATE_LYRICS_TRACK)
                ?.takeIf { it.size == 3 }?.let { (title, artist, album) -> ParsedTrackInfo(title = title, artist = artist, album = album) }
        } else if (intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            handleIntent(intent)
        }
        com.lirix.app.update.UpdateActivity.checkOnLaunch(this)

        setContent {
            LocalizedAppContent {
            val themeRepo = remember { ThemePreferencesRepository.getInstance(applicationContext) }
            val currentTheme by themeRepo.selectedTheme.collectAsState()
            SystemBarsFor(currentTheme)
            LirixTheme(themeType = currentTheme) {
                AppScaffold(
                    initialLyricsTrack = initialLyricsTrack,
                    onLyricsDialogConsumed = { initialLyricsTrack = null },
                    playerRequested = playerRequested,
                    onPlayerRequestConsumed = { playerRequested = false },
                    initialSharedPayload = sharedPayload,
                    onSharedPayloadConsumed = { sharedPayload = null }
                )
            }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        initialLyricsTrack?.let { outState.putStringArray(STATE_LYRICS_TRACK, arrayOf(it.title, it.artist, it.album.orEmpty())) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == MusicLyricsNotificationManager.ACTION_VIEW_LYRICS) {
            val title = intent.getStringExtra(MusicLyricsNotificationManager.EXTRA_TRACK_TITLE).orEmpty()
            val artist = intent.getStringExtra(MusicLyricsNotificationManager.EXTRA_TRACK_ARTIST).orEmpty()
            val album = intent.getStringExtra(MusicLyricsNotificationManager.EXTRA_TRACK_ALBUM).orEmpty()
            if (title.isNotBlank()) {
                initialLyricsTrack = ParsedTrackInfo(title = title, artist = artist, album = album)
                playerRequested = true
                Timber.i("Received ACTION_VIEW_LYRICS for: %s - %s", artist, title)
            }
        } else if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val rawText = intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            if (!rawText.isNullOrBlank()) {
                sharedPayload = ShareIntentClassifier.classifySharedText(rawText)
                // The kind only: what a person shares does not belong in a log.
                Timber.i("Received ACTION_SEND payload: %s", sharedPayload?.javaClass?.simpleName)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Handle only locale/layoutDirection in place, keeping open editors and current media state.
        com.lirix.app.ui.i18n.LanguageManager.refresh(this)
    }

    override fun onResume() {
        super.onResume()
        if (com.lirix.app.ingestion.NotificationListener.isPermissionGranted(this)) {
            try {
                android.service.notification.NotificationListenerService.requestRebind(
                    android.content.ComponentName(this, com.lirix.app.ingestion.NotificationListener::class.java)
                )
            } catch (e: Exception) {
                // Log or ignore if already bound
            }
        }
    }

    private companion object {
        const val STATE_LYRICS_TRACK = "lyrics_track"
    }
}
