package com.lirix.app.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.collectAsState
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import com.lirix.app.R
import androidx.lifecycle.repeatOnLifecycle
import com.lirix.app.feature.lyrics.*
import com.lirix.app.ui.components.MatteSnackbarHost
import com.lirix.app.ui.components.PlaybackUiClock
import com.lirix.app.feature.lyrics.romanization.*
import com.lirix.app.ui.i18n.findHostActivity
import com.lirix.app.ui.components.PlaybackClockContent
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirix.app.ingestion.SyncOffsetStore
import com.lirix.app.feature.lyrics.LrcSyncEngine
import com.lirix.app.feature.music.ParsedTrackInfo
import com.lirix.app.ingestion.MediaSessionCollector
import com.lirix.app.ingestion.NotificationListener
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.connect.AndroidConnectManager
import com.lirix.app.service.FloatingLyricsService
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.automaticLookupAcceptedTrackField
import com.lirix.app.ui.components.EmptyPlayerStateView
import com.lirix.app.ui.components.*
import com.lirix.app.ui.components.PermissionRequestBanner
import com.lirix.app.ui.components.PlayerEmptyStateType
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.imeIsShown
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 4 modes of NowPlayingScreen deck (SPEC-UI-MOBILE-2.0 / ADR-023).
 */
enum class NowPlayingMode(@StringRes val labelRes: Int) {
    KARAOKE(R.string.karaoke_mode_karaoke),
    LYRICS(R.string.karaoke_mode_lyrics),
    CHORDS(R.string.karaoke_mode_chords),
    NOTES(R.string.karaoke_mode_notes)
}

typealias KaraokeLine = com.lirix.app.feature.lyrics.KaraokeLine

fun parseLrcLinesStrict(rawLrc: String): List<KaraokeLine> =
    LrcSyncEngine.parseLrcLinesStrict(rawLrc)

fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60
    val s = totalSec % 60
    return "%02d:%02d".format(m, s)
}

/**
 * Track and starting text captured when "Edit song lyrics" is tapped; the save always targets
 * [trackKey], even if playback has moved to another song meanwhile (AGENTS 7.2).
 */
internal data class EditLyricsTarget(
    val trackKey: String,
    val title: String,
    val artist: String,
    val initialLyrics: String,
    val initialSyncedLrc: String?,
    val initialUserNotes: String
) {
    companion object {
        /** The editor and its draft stay when the screen is turned. */
        val Saver: Saver<EditLyricsTarget?, Any> = listSaver<EditLyricsTarget?, String?>(
            save = { target -> target?.run { listOf(trackKey, title, artist, initialLyrics, initialUserNotes, initialSyncedLrc) }.orEmpty() },
            restore = { saved ->
                saved.takeIf { it.size == 6 }?.let { (key, title, artist, lyrics, notes) ->
                    EditLyricsTarget(key.orEmpty(), title.orEmpty(), artist.orEmpty(), lyrics.orEmpty(), saved[5], notes.orEmpty())
                }
            }
        )
    }
}

/**
 * "⋮ → Copy": puts [text] on the clipboard and confirms with a short Snackbar.
 * Returns null while there is nothing to copy, so the menu hides the command.
 */
@Composable
internal fun rememberCopyTextAction(text: String?, snackbarHostState: SnackbarHostState): (() -> Unit)? {
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val textToCopy = text?.takeIf { it.isNotBlank() } ?: return null
    return {
        clipboard.setText(AnnotatedString(textToCopy))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            snackbarHostState.showSnackbar(context.getString(R.string.snackbar_lyrics_copied), duration = SnackbarDuration.Short)
        }
    }
}

/**
 * Mobile Teleprompter Deck (SPEC-UI-MOBILE-2.0 / ADR-023).
 *
 * Requirements:
 * 1. Fixed heights for control zones + lyrics column on Modifier.weight(1f).
 * 2. Auto-collapse metadata into header on screens < 700dp (360x640), keeping prompter >= 300dp.
 * 3. Focus mode via Double-Tap on prompter (gives up to 72% height / 540dp to text).
 * 4. TalkBack customAction("Скрыть метаданные / Переключить фокус").
 * 5. Interactive seek on long press (blocked if canSeek == false).
 * 6. FLAG_KEEP_SCREEN_ON active on player screen in portrait & landscape; cleared after 5 min pause.
 * 7. Reduced motion: ANIMATOR_DURATION_SCALE == 0 disables springs and animations.
 * 8. Font scale stepper 'Аа' (80%..150%) + delay shift ±0.1s + 4 tabs.
 * 9. Landscape prompter: fixed 280dp left deck without scrolling; remaining width for lyrics.
 * 10. All 5 empty/error states implemented.
 */
@Composable
fun NowPlayingScreen(
    initialTrack: ParsedTrackInfo? = null,
    selectedTrack: TrackEntity? = null,
    onTrackConsumed: () -> Unit = {},
    onOpenTeachMode: ((TrackEntity?) -> Unit)? = null,
    onOpenBlacklistSettings: () -> Unit = {},
    onBack: () -> Unit = {},
    onOpenLibrary: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /**
     * Tab to show once on arrival (a library track found by its chords opens on «Аккорды»);
     * [onInitialModeConsumed] is called after it is applied. Playback is never touched.
     */
    initialMode: NowPlayingMode? = null,
    onInitialModeConsumed: () -> Unit = {},
    /** What the mini-player already has: the first frame shows the song instead of an empty player. */
    knownTracks: List<TrackEntity> = emptyList(),
    knownLyrics: LyricsCacheEntity? = null,
    /** Reports where the header sleeve is, so the cover can fly there from the mini-player. */
    sleeveModifier: Modifier = Modifier,
    /** Put on the header: the sheet is pulled down by it. */
    handleModifier: Modifier = Modifier
) {
    val lirixColors = LirixThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.getInstance(context) }
    val snackbarHostState = remember { SnackbarHostState() }
    val haptic = LocalHapticFeedback.current

    val livePlayback by MediaSessionCollector.livePlaybackFlow.collectAsStateWithLifecycle()
    val syncOffsetStore = remember { SyncOffsetStore(context) }
    val recentTracks by remember(db) { db.musicDao().observeRecentTracks() }.collectAsStateWithLifecycle(initialValue = knownTracks)
    val currentTrack: TrackEntity? = remember(recentTracks, initialTrack, livePlayback, selectedTrack) {
        resolveCurrentTrack(livePlayback, selectedTrack, initialTrack, recentTracks)
    }

    LaunchedEffect(livePlayback?.isPlaying) {
        if (livePlayback?.isPlaying == true && selectedTrack != null) {
            onTrackConsumed()
        }
    }

    val translationProvider = remember { com.lirix.app.translations.SongTranslationProviders() }
    val translationPreferences = remember(context) {
        val storage = context.getSharedPreferences("lirix_translations", Context.MODE_PRIVATE)
        com.lirix.app.translations.MemoryTranslationLanguagePreferences(storage.getString("target_language", "ru") ?: "ru") {
            storage.edit().putString("target_language", it).apply()
        }
    }
    val automaticTranslations = remember(db) {
        com.lirix.app.translations.AutomaticSongTranslations(
            db.songTranslationDao(),
            translationProvider::find,
            preferences = translationPreferences,
            searchLanguage = { title, artist, language, refresh ->
                com.lirix.app.ui.CustomRuleTranslationLookup.find(db, title, artist, language)
                    ?: translationProvider.findLanguage(title, artist, language, refresh)
            }
        )
    }
    val translationLanguage by automaticTranslations.language.collectAsState()
    LaunchedEffect(translationLanguage, currentTrack?.trackKey, currentTrack?.title, currentTrack?.artist) {
        currentTrack?.let { automaticTranslations.resolve(it.trackKey, it.title, it.artist) }
    }
    // The saved translation in the reader's language; one document serves the karaoke and the text tab.
    val translation by remember(db, currentTrack?.trackKey, translationLanguage) {
        val key = currentTrack?.trackKey ?: return@remember flowOf(null)
        db.songTranslationDao().observe(key, translationLanguage).map { rows ->
            rows.firstOrNull()?.let { row ->
                runCatching { com.lirix.app.translations.TranslationDocuments.decode(row.documentJson) }.getOrNull()
            }
        }.catch { emit(null) }.flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(initialValue = null)
    var syncOffsetMs by remember(currentTrack?.trackKey) {
        mutableLongStateOf(syncOffsetStore.getOffset(currentTrack?.trackKey.orEmpty()))
    }

    var selectedMode by rememberSaveable { mutableStateOf(NowPlayingMode.KARAOKE) }
    fun selectMode(mode: NowPlayingMode) {
        if (selectedMode == mode) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        selectedMode = mode
    }
    LaunchedEffect(initialMode) {
        selectedMode = initialMode ?: return@LaunchedEffect
        onInitialModeConsumed()
    }

    var lyricsCache by remember(currentTrack?.trackKey) { mutableStateOf(knownLyrics?.takeIf { it.trackKey == currentTrack?.trackKey }) }
    val lookupTarget = if (selectedMode == NowPlayingMode.CHORDS) LookupTarget.CHORDS else LookupTarget.LYRICS
    val lookupCoordinator = remember(db) { AutomaticLookupCoordinator.get(db) }
    val lookupMonitor = remember(context.applicationContext) { LookupNetworkMonitor(context.applicationContext) }
    val lookupRecoveries = remember(currentTrack?.trackKey, lookupCoordinator) {
        LookupTarget.entries.associateWith { target ->
            ForegroundLookupRecovery(currentTrack?.trackKey.orEmpty(), target, lookupCoordinator, scope)
        }
    }
    val lookupRecovery = lookupRecoveries.getValue(lookupTarget)
    val recoveryPhase by lookupRecovery.phase.collectAsStateWithLifecycle()
    val lookupPhase = if (recoveryPhase == LookupPhase.Available &&
        !automaticLookupSatisfied(lookupTarget, currentTrack, lyricsCache)) LookupPhase.Incomplete else recoveryPhase
    val isLoadingLyrics = currentTrack != null && lookupPhase == LookupPhase.Loading &&
        !automaticLookupSatisfied(lookupTarget, currentTrack, lyricsCache)
    var isLoadingChords by remember { mutableStateOf(false) }

    // Draft and last persisted text belong to one track: both states are re-created per track key,
    // and the flush below keeps the *old* state objects, so a track switch can never write one
    // track's notes under another track's key (AGENTS 7.2).
    val notesInputState = remember(currentTrack?.trackKey) { mutableStateOf(currentTrack?.userNotes.orEmpty()) }
    var notesInputText by notesInputState
    val lastSavedNotesState = remember(currentTrack?.trackKey) { mutableStateOf(currentTrack?.userNotes.orEmpty()) }
    var lastSavedNotes by lastSavedNotesState
    // The row often arrives after the first frame (start, rotation). Until the user types, the
    // editor follows it: an empty editor over saved notes would replace them with the first letter.
    val notesTouchedState = remember(currentTrack?.trackKey) { mutableStateOf(false) }
    LaunchedEffect(currentTrack?.trackKey, currentTrack?.userNotes) {
        val saved = currentTrack?.userNotes.orEmpty()
        if (!notesTouchedState.value) {
            notesInputText = saved
            lastSavedNotes = saved
        }
    }
    val changeNotes: (String) -> Unit = {
        notesTouchedState.value = true
        notesInputText = it
    }

    var isAutoscrollRunning by rememberSaveable { mutableStateOf(false) }
    var autoscrollMultiplier by rememberSaveable { mutableFloatStateOf(1.0f) }
    var isTouchPaused by remember { mutableStateOf(false) }
    val chordsScrollState = rememberScrollState()
    var transposeSemitones by rememberSaveable(currentTrack?.trackKey) { mutableIntStateOf(0) }
    var chordTextZoom by rememberSaveable { mutableFloatStateOf(1.0f) }

    // Text Scale Stepper 'Аа' (0.8f to 1.5f)
    var textScaleFactor by rememberSaveable { mutableFloatStateOf(1.0f) }

    // Focus Mode (Double-Tap)
    var isFocusMode by rememberSaveable { mutableStateOf(false) }

    // Preferences for one-time hints
    val prefs = remember { context.getSharedPreferences("lirix_ui_prompter_prefs", Context.MODE_PRIVATE) }
    var hasShownFocusHint by remember { mutableStateOf(prefs.getBoolean("hint_focus_shown", false)) }
    var hasShownSeekHint by remember { mutableStateOf(prefs.getBoolean("hint_seek_shown", false)) }
    var keepScreenOnSetting by rememberSaveable { mutableStateOf(prefs.getBoolean("keep_screen_on", true)) }

    // «А/Я»: 0 — original only, 1 — translation only, 2 — both. The last visible choice comes back.
    var translationView by rememberSaveable { mutableIntStateOf(prefs.getInt("translation_view", 2)) }
    fun showTranslation(view: Int) {
        translationView = view
        prefs.edit().putInt("translation_view", view).apply {
            if (view != 0) putInt("translation_view_shown", view)
        }.apply()
    }

    val isReducedMotion = com.lirix.app.ui.components.rememberReducedMotion()

    // Playback state and seek availability
    var localPlaybackPositionMs by remember { mutableLongStateOf(0L) }
    var localIsPlaying by remember { mutableStateOf(false) }
    // A paused player still reports its own song while another one is open: its position is not ours.
    val shownPlayback = remember(livePlayback, currentTrack) { livePlayback?.takeIf { it.isAbout(currentTrack) } }
    val isPlaying = shownPlayback?.isPlaying ?: localIsPlaying
    var localPositionAnchorMs by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    val playbackClock = remember(shownPlayback, localPlaybackPositionMs, localPositionAnchorMs, localIsPlaying, syncOffsetMs) {
        PlaybackUiClock(shownPlayback, localPlaybackPositionMs, localPositionAnchorMs, localIsPlaying, syncOffsetMs)
    }
    val totalTrackDuration = shownPlayback?.durationMs ?: 0L
    val canSeek = totalTrackDuration > 0L || localIsPlaying

    val density = LocalDensity.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val isImeVisible = imeIsShown()
    var isNotesFocused by remember { mutableStateOf(false) }
    val isHideControlsForNotes = (selectedMode == NowPlayingMode.NOTES && (isImeVisible || isNotesFocused)) || isImeVisible
    val hasSyncedLyrics = (lyricsCache?.trackKey == currentTrack?.trackKey && !lyricsCache?.syncedLyricsLrc.isNullOrBlank()) || (!isLoadingLyrics && !currentTrack?.syncedLyrics.isNullOrBlank())
    val isKaraokeWithLyrics = selectedMode == NowPlayingMode.KARAOKE && hasSyncedLyrics

    val displayedTrackKey by rememberUpdatedState(currentTrack?.trackKey)
    val notesSaveMutex = remember { Mutex() }
    /**
     * Persists [snapshotText] for [targetKey]. Both are captured on the main thread before any
     * I/O; writes are serialized, and an in-flight write survives the screen leaving composition.
     */
    fun commitNotes(targetKey: String?, snapshotText: String) {
        if (targetKey == null) return
        if (displayedTrackKey == targetKey) lastSavedNotes = snapshotText
        scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
            withContext(NonCancellable) {
                notesSaveMutex.withLock {
                    try {
                        db.musicDao().updateUserNotes(targetKey, snapshotText)
                        db.lyricsDao().getLyrics(targetKey)?.let { cached ->
                            db.lyricsDao().saveLyrics(cached.copy(userNotes = snapshotText, updatedAt = System.currentTimeMillis()))
                        }
                    } catch (e: Exception) {
                        timber.log.Timber.w(e, "Saving notes failed")
                    }
                }
            }
        }
    }
    val saveNotes: () -> Unit = { commitNotes(currentTrack?.trackKey, notesInputText) }

    // Leaving the Notes tab, switching track or leaving the player flushes an unsaved draft.
    if (selectedMode == NowPlayingMode.NOTES) {
        val capturedNotesTrackKey = currentTrack?.trackKey
        val latestCommitNotes by rememberUpdatedState(::commitNotes)
        DisposableEffect(notesInputState, lastSavedNotesState) {
            onDispose {
                val latestNotesText = notesInputState.value
                val latestLastSavedNotes = lastSavedNotesState.value
                if (latestNotesText != latestLastSavedNotes) latestCommitNotes(capturedNotesTrackKey, latestNotesText)
            }
        }
    }

    // Keep screen on management (FLAG_KEEP_SCREEN_ON) with 5-minute pause timeout
    var pausedDurationMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) {
            pausedDurationMs = 0L
            while (isActive && pausedDurationMs < 300_000L) {
                delay(1000L)
                pausedDurationMs += 1000L
            }
        } else {
            pausedDurationMs = 0L
        }
    }

    val shouldKeepScreenOn = keepScreenOnSetting && (isPlaying || pausedDurationMs < 300_000L)
    DisposableEffect(shouldKeepScreenOn) {
        val window = context.findHostActivity()?.window
        if (shouldKeepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // First launch hints
    LaunchedEffect(currentTrack?.trackKey) {
        if (currentTrack != null) {
            if (!hasShownFocusHint) {
                delay(1000L)
                snackbarHostState.showSnackbar(
                    message = context.getString(R.string.hint_double_tap_focus),
                    duration = SnackbarDuration.Short
                )
                prefs.edit().putBoolean("hint_focus_shown", true).apply()
                hasShownFocusHint = true
            } else if (!hasShownSeekHint && canSeek) {
                delay(2000L)
                snackbarHostState.showSnackbar(
                    message = context.getString(R.string.hint_hold_line_to_seek),
                    duration = SnackbarDuration.Short
                )
                prefs.edit().putBoolean("hint_seek_shown", true).apply()
                hasShownSeekHint = true
            }
        }
    }

    var showShareDialog by remember { mutableStateOf(false) }
    var infoTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var tapSyncTarget by remember { mutableStateOf<TapSyncEditingTarget?>(null) }
    fun openTapSync() {
        currentTrack?.let { track ->
            tapSyncTarget = TapSyncEditingTarget(track.copy(sourcePackage = tapSyncSourcePackage(track, livePlayback)), lyricsCache?.plainLyrics ?: track.plainLyrics.orEmpty(),
                lyricsCache?.syncedLyricsLrc ?: track.syncedLyrics)
        }
    }
    var favoriteSaving by remember(currentTrack?.trackKey) { mutableStateOf(false) }
    // Captured when the editor opens: a track change while editing cannot redirect the save.
    var editLyricsTarget by rememberSaveable(stateSaver = EditLyricsTarget.Saver) { mutableStateOf<EditLyricsTarget?>(null) }
    var showTranslationSettings by remember { mutableStateOf(false) }
    var showCalibrationDialog by remember { mutableStateOf(false) }
    val readingPreferences = remember(context.applicationContext) { LyricsReadingPreferences(context) }
    var romanizationDisplayMode by remember { mutableStateOf(readingPreferences.mode()) }
    var lyricsReadingLanguage by remember(currentTrack?.trackKey) { mutableStateOf(readingPreferences.language(currentTrack?.trackKey)) }
    val readingCache = lyricsCache?.takeIf { it.trackKey == currentTrack?.trackKey }
    val readingResults = rememberDocumentReadings(currentTrack?.trackKey,
        readingCache?.syncedLyricsLrc ?: currentTrack?.syncedLyrics,
        readingCache?.plainLyrics ?: currentTrack?.plainLyrics,
        romanizationDisplayMode, lyricsReadingLanguage)
    var showRomanizationDialog by remember { mutableStateOf(false) }
    val connectManager = remember { AndroidConnectManager.getInstance(context) }
    var showConnectBottomSheet by remember { mutableStateOf(false) }
    val isLocalPlayback by connectManager.handoffStateMachine.isLocalPlayback.collectAsStateWithLifecycle()
    val isRemotePlaying = !isLocalPlayback
    val isOverlayRunning by FloatingLyricsService.isRunning.collectAsStateWithLifecycle()
    var showOverlayPermissionDialog by remember { mutableStateOf(false) }

    var isNotificationPermissionGranted by remember {
        mutableStateOf(NotificationListener.isPermissionGranted(context))
    }

    // Subscribe by identity; shared automatic jobs may finish under their own key after this UI leaves.
    val lookupLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lookupRecoveries) { onDispose { lookupRecoveries.values.forEach { it.dispose() } } }
    LaunchedEffect(currentTrack?.trackKey, lookupRecovery, lookupLifecycleOwner, selectedMode) {
        val track = currentTrack ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (db.musicDao().getTrackByKey(track.trackKey) == null) db.musicDao().insertOrUpdateTrack(track)
        }
        if (selectedMode == NowPlayingMode.NOTES) return@LaunchedEffect
        lookupLifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            lookupMonitor.observe().collect { lookupRecovery.onNetwork(it) }
        }
    }
    LaunchedEffect(currentTrack?.trackKey, lookupRecovery) {
        val track = currentTrack ?: return@LaunchedEffect
        db.lyricsDao().observeLyrics(track.trackKey).collect { cached ->
            // LaunchedEffect cancellation + keyed state prevents an old track publication.
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            lyricsCache = cached
            if (automaticLookupSatisfied(lookupTarget, track, cached)) lookupRecovery.contentAvailable()
        }
    }

    // Orientation and Screen arithmetic
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val screenHeightDp = configuration.screenHeightDp
    val isCompactPortrait = !isLandscape && screenHeightDp < 700

    val sourceLabel = remember(currentTrack?.sourcePackage, context) {
        when {
            currentTrack?.sourcePackage?.contains("yandex") == true -> context.getString(R.string.source_yandex)
            currentTrack?.sourcePackage?.contains("spotify") == true -> "Spotify"
            currentTrack?.sourcePackage?.contains("vk") == true -> context.getString(R.string.source_vk)
            currentTrack?.sourcePackage?.let { "gram" in it && "instagram" !in it } == true -> "Telegram"
            else -> context.getString(R.string.source_generic)
        }
    }

    // Switching the tab closes the sheet, except when the switch was made to open it.
    var showTranslationSettingsAfterSwitch by remember { mutableStateOf(false) }
    LaunchedEffect(selectedMode, currentTrack?.trackKey, isLandscape) {
        showTranslationSettings = showTranslationSettingsAfterSwitch && selectedMode == NowPlayingMode.LYRICS
        showTranslationSettingsAfterSwitch = false
    }
    // Same lyrics the teleprompter presents; decides which actions the text area already shows.
    val presentedCache = lyricsCache?.takeIf { it.trackKey == currentTrack?.trackKey }
    val presentedLyricsCache = presentedCache?.takeUnless { it.provider == "note:user" }
    val presentedPlain = presentedLyricsCache?.plainLyrics?.takeIf { it.isNotBlank() }
        ?: automaticLookupAcceptedTrackField(currentTrack?.plainLyrics, currentTrack, presentedCache)
    val presentedSynced = presentedLyricsCache?.syncedLyricsLrc?.takeIf { it.isNotBlank() }
        ?: automaticLookupAcceptedTrackField(currentTrack?.syncedLyrics, currentTrack, presentedCache)
    val presentedHasTimedLines = remember(presentedSynced) { presentedSynced != null && parseLrcLinesStrict(presentedSynced).isNotEmpty() }
    val inlineLyricsActions = karaokeInlineLyricsActions(selectedMode, isLoadingLyrics, presentedSynced, presentedPlain, presentedHasTimedLines)
    fun openEditLyrics() {
        currentTrack?.let { track ->
            editLyricsTarget = EditLyricsTarget(
                trackKey = track.trackKey, title = track.title, artist = track.artist,
                initialLyrics = presentedPlain.orEmpty(),
                initialSyncedLrc = presentedSynced ?: track.syncedLyrics,
                initialUserNotes = track.userNotes
            )
        }
    }
    val unknownArtistLabel = stringResource(R.string.unknown_artist)
    val networkState by remember(lookupMonitor) { lookupMonitor.observe() }
        .collectAsStateWithLifecycle(initialValue = LookupNetworkSnapshot(usable = true, generation = 0))
    val sourceStatus = playerSourceStatus(presentedHasTimedLines, !presentedPlain.isNullOrBlank() || !presentedSynced.isNullOrBlank(),
        searching = isLoadingLyrics, offline = !networkState.usable)
    val sourceName = stringResource(R.string.player_in_source, sourceLabel)
    LaunchedEffect(snackbarHostState) {
        MediaSessionCollector.skipRefusals.collect {
            snackbarHostState.showSnackbar(context.getString(R.string.player_skip_refused), duration = SnackbarDuration.Short)
        }
    }
    val sourceCaption = when {
        sourceStatus == null -> sourceName
        sourceStatus.standalone -> stringResource(sourceStatus.labelRes)
        else -> "$sourceName · ${stringResource(sourceStatus.labelRes)}"
    }
    val toggleTranslation: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val show = translationView == 0
        showTranslation(if (show) prefs.getInt("translation_view_shown", 2) else 0)
        if (show && translation == null && !com.lirix.app.translations.TranslationRuntime.get(context).enabled.value) scope.launch {
            // Nothing to show yet: say so and lead to the place where a translation can be chosen.
            val result = snackbarHostState.showSnackbar(
                context.getString(R.string.player_translation_missing),
                actionLabel = context.getString(R.string.player_translation_missing_action),
                duration = SnackbarDuration.Short
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                if (selectedMode == NowPlayingMode.LYRICS) showTranslationSettings = true
                else {
                    showTranslationSettingsAfterSwitch = true
                    selectedMode = NowPlayingMode.LYRICS
                }
            }
        }
    }
    // "Wrong lyrics / wrong chords": the track is captured at the tap, so a track change during
    // the search cannot redirect the result (AGENTS 7.2).
    var isRejectingContent by remember { mutableStateOf(false) }
    val rejectContent: (Boolean) -> Unit = { chords ->
        val track = currentTrack
        if (track != null && !isRejectingContent) {
            isRejectingContent = true
            scope.launch {
                val rejector = ContentRejector.forDb(db) { LookupNetworkMonitor.usable(context) }
                val outcome = try {
                    rejector.reject(track.trackKey, chords)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    isRejectingContent = false
                    throw e
                } catch (e: Exception) {
                    timber.log.Timber.w(e, "Content rejection failed")
                    null
                }
                isRejectingContent = false
                val (rejected, message) = when (outcome) {
                    is RejectionOutcome.Replaced -> outcome.rejected to
                        (if (chords) R.string.wrong_chords_replaced else R.string.wrong_lyrics_replaced)
                    is RejectionOutcome.NoMoreSources -> outcome.rejected to
                        (if (chords) R.string.wrong_chords_none else R.string.wrong_lyrics_none)
                    else -> null to R.string.wrong_content_unavailable
                }
                val result = snackbarHostState.showSnackbar(
                    message = context.getString(message),
                    actionLabel = rejected?.let { context.getString(R.string.action_undo) },
                    duration = if (rejected != null) SnackbarDuration.Long else SnackbarDuration.Short
                )
                if (rejected != null && result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                    val restored = try { rejector.undo(rejected) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { timber.log.Timber.w(e, "Rejection undo failed"); false }
                    if (!restored) snackbarHostState.showSnackbar(context.getString(R.string.wrong_content_undo_failed))
                }
            }
        }
    }
    val shownCache = lyricsCache?.takeIf { it.trackKey == currentTrack?.trackKey }
    // LRC Hub (spec lrc_hub_v1.md): like / report only while the shown words are community LRC and
    // the hub is on. The track and the entry are captured at the tap (AGENTS 7.2).
    val lrcHub = remember(context.applicationContext) { com.lirix.app.feature.lrchub.LrcHubSettings.of(context) }
    val lrcHubActions = remember(lrcHub) { com.lirix.app.feature.lrchub.LrcHubActions(lrcHub) }
    val lrcHubEnabled by lrcHub.enabled.collectAsState()
    val lrcHubUrl by lrcHub.baseUrl.collectAsState()
    val lrcHubLiked by lrcHub.likedIds.collectAsState()
    val lrcHubOrigin = if (lrcHubEnabled) com.lirix.app.lrchub.LrcHubUrlPolicy.normalize(lrcHubUrl) else null
    var lrcHubBusy by remember { mutableStateOf(false) }
    var lrcHubReportTarget by remember { mutableStateOf<com.lirix.app.feature.lrchub.CommunityLrcTarget?>(null) }
    val communityEntryId = lrcHubOrigin?.let { com.lirix.app.feature.lrchub.lrcHubEntryIdOf(shownCache) }
    val likeCommunityLrc: (() -> Unit)? = communityEntryId?.takeIf { !lrcHubBusy }?.let { entryId -> {
        val like = entryId !in lrcHubLiked
        lrcHubBusy = true
        scope.launch {
            val result = try { lrcHubActions.setLiked(entryId, like) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { com.lirix.app.lrchub.LrcHubResult.Failed(com.lirix.app.lrchub.LrcHubError.Network) }
                finally { lrcHubBusy = false }
            snackbarHostState.showSnackbar(when (result) {
                is com.lirix.app.lrchub.LrcHubResult.Ok ->
                    context.getString(if (result.value.liked) R.string.lrc_hub_liked else R.string.lrc_hub_unliked)
                is com.lirix.app.lrchub.LrcHubResult.Failed -> com.lirix.app.ui.settings.lrcHubErrorText(context.resources, result.error)
            })
        }
    } }
    val reportCommunityLrc: (() -> Unit)? = communityEntryId?.takeIf { !lrcHubBusy }?.let { entryId -> {
        currentTrack?.let { track ->
            lrcHubReportTarget = com.lirix.app.feature.lrchub.CommunityLrcTarget(track.trackKey, track.title, track.artist, entryId)
        }
    } }
    val copyableText = remember(selectedMode, presentedPlain, presentedSynced, shownCache?.chordsAmDm) {
        playerCopyableText(selectedMode, presentedPlain, presentedSynced, shownCache?.chordsAmDm)
    }
    val copyText = rememberCopyTextAction(copyableText, snackbarHostState)
    val overflow: @Composable () -> Unit = {
        PlayerContextOverflow(
                onWrongLyrics = { rejectContent(false) }.takeIf { !isRejectingContent && com.lirix.app.storage.ContentRejection.lyricsSource(shownCache) != null },
                onWrongChords = { rejectContent(true) }.takeIf { !isRejectingContent && com.lirix.app.storage.ContentRejection.chordsSource(shownCache) != null },
                mode = selectedMode, trackKey = currentTrack?.trackKey, landscape = isLandscape,
                inlineEditVisible = inlineLyricsActions.edit,
                inlineStudioVisible = inlineLyricsActions.studio,
                onTrackInfo = currentTrack?.let { track -> { infoTrack = track } },
                isOverlayActive = isOverlayRunning,
                onEditLyrics = { openEditLyrics() },
                onSync = { openTapSync() },
                onTranslations = { showTranslationSettings = true },
                onRomanization = { showRomanizationDialog = true },
                onSaveNotes = saveNotes,
                onToggleOverlay = {
                    if (!FloatingLyricsService.isPermissionGranted(context)) {
                        showOverlayPermissionDialog = true
                    } else {
                        val willEnable = !isOverlayRunning
                        FloatingLyricsService.toggle(context)
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = if (willEnable) context.getString(R.string.overlay_enabled) else context.getString(R.string.overlay_disabled),
                                duration = SnackbarDuration.Short
                            )
                        }
                    }
                },
                onCalibrate = { showCalibrationDialog = true },
                onTeach = onOpenTeachMode?.let { callback -> { callback(currentTrack) } },
                onCopy = copyText,
                onLikeCommunityLrc = likeCommunityLrc,
                communityLrcLiked = communityEntryId != null && communityEntryId in lrcHubLiked,
                onReportCommunityLrc = reportCommunityLrc
            )
    }

    // System Back handles exiting notes edit mode, exiting focus mode, or navigating back
    BackHandler {
        if (selectedMode == NowPlayingMode.NOTES && (isNotesFocused || isImeVisible)) {
            keyboardController?.hide()
            focusManager.clearFocus()
            isNotesFocused = false
            commitNotes(currentTrack?.trackKey, notesInputText)
        } else if (selectedMode == NowPlayingMode.NOTES && notesInputText != lastSavedNotes) {
            commitNotes(currentTrack?.trackKey, notesInputText)
            onBack()
        } else if (isFocusMode) {
            isFocusMode = false
        } else {
            onBack()
        }
    }

    if (!isNotificationPermissionGranted) {
        PermissionRequestBanner(
            onPermissionGranted = { isNotificationPermissionGranted = true }
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(lirixColors.appBackground)
    ) {
        if (currentTrack == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                // Верхняя панель управления в пустом состоянии
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Lirix",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = lirixColors.textPrimary
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {

                        overflow()
                    }
                }

                EmptyPlayerStateView(
                    stateType = PlayerEmptyStateType.NO_ACTIVE_PLAYER,
                    modifier = Modifier.weight(1f),
                    onConnectClick = { showConnectBottomSheet = true }
                )
            }
        } else if (isLandscape) {
            // =========================================================================
            // TASK-UI-MOB-03: Ландшафтный пульт 800x360 для пюпитра
            // =========================================================================
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                com.lirix.app.ui.components.LandscapePlayerPanel(
                    modifier = Modifier.width(280.dp),
                    onTrackInfo = { infoTrack = currentTrack },
                    title = currentTrack.title, artist = displayArtist(currentTrack.artist, unknownArtistLabel), albumArtUri = currentTrack.albumArtUri,
                    sourceLabel = sourceLabel, isPlaying = isPlaying, isRemotePlaying = isRemotePlaying,
                    selectedMode = selectedMode, onSelectMode = ::selectMode, onBack = onBack,
                    onConnect = { showConnectBottomSheet = true },
                    onPrevious = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        MediaSessionCollector.skipToPrevious()
                    },
                    onTogglePlaying = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        localPlaybackPositionMs = playbackClock.rawPositionMs()
                        localPositionAnchorMs = android.os.SystemClock.elapsedRealtime()
                        localIsPlaying = !isPlaying
                        MediaSessionCollector.togglePlayPause()
                    },
                    onNext = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        MediaSessionCollector.skipToNext()
                    },
                    onShare = { showShareDialog = true }, overflow = overflow,
                    seek = {
                        PlaybackClockContent(playbackClock) { playbackPositionMs ->
                            com.lirix.app.ui.components.LandscapePlayerSeekBar(
                                positionMs = karaokeMediaSeekPosition(playbackPositionMs, syncOffsetMs, totalTrackDuration),
                                durationMs = totalTrackDuration,
                                onSeek = { target ->
                                    localPlaybackPositionMs = target
                                localPositionAnchorMs = android.os.SystemClock.elapsedRealtime()
                                    MediaSessionCollector.seekTo(target)
                                })
                        }
                    })

                // Правая колонка суфлёра (520dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    RenderTeleprompterContent(
                        selectedMode = selectedMode,
                        lyricsCache = lyricsCache,
                        currentTrack = currentTrack,
                        isLoadingLyrics = isLoadingLyrics,
                        lookupPhase = lookupPhase, onRetryLookup = lookupRecovery::retry,
                        playbackClock = playbackClock,
                        isPlaying = isPlaying,
                        syncOffsetMs = syncOffsetMs,
                        canSeek = canSeek,
                        fontScale = textScaleFactor,
                        isLandscape = true,
                        isReducedMotion = isReducedMotion,
                        onSeekTo = { targetMs ->
                            val rawTarget = karaokeMediaSeekPosition(targetMs, syncOffsetMs, totalTrackDuration)
                            localPlaybackPositionMs = rawTarget
                            localPositionAnchorMs = android.os.SystemClock.elapsedRealtime()
                            MediaSessionCollector.seekTo(rawTarget)
                        },
                        onStartTapSync = { openTapSync() },
                        onOpenTeachMode = { onOpenTeachMode?.invoke(currentTrack) },
                        transposeSemitones = transposeSemitones,
                        onTransposeChange = { transposeSemitones = it },
                        chordsScrollState = chordsScrollState,
                        notesText = notesInputText,
                        onNotesChange = changeNotes,
                        onSaveNotes = saveNotes,
                        notesDirty = notesInputText != lastSavedNotes,
                        onNotesFocusChange = { isNotesFocused = it },
                        totalTrackDuration = totalTrackDuration,
                        automaticTranslations = automaticTranslations,
                        showTranslationSettings = showTranslationSettings,
                        onDismissTranslationSettings = { showTranslationSettings = false },
                        romanizationMode = romanizationDisplayMode,
                        readingResults = readingResults,
                        translation = translation,
                        translationView = translationView,
                        onTranslationViewChange = ::showTranslation,
                        onOpenText = { selectMode(NowPlayingMode.LYRICS) },
                        onOpenLibrary = onOpenLibrary
                    )
                }
            }
        } else {
            NowPlayingPortraitDeck(
                currentTrack = currentTrack,
                lyricsCache = lyricsCache,
                sourceCaption = sourceCaption,
                unknownArtistLabel = unknownArtistLabel,
                selectedMode = selectedMode,
                onSelectMode = ::selectMode,
                isCompactPortrait = isCompactPortrait,
                isFocusMode = isFocusMode,
                onToggleFocusMode = { isFocusMode = !isFocusMode },
                isHideControlsForNotes = isHideControlsForNotes,
                isLoadingLyrics = isLoadingLyrics,
                lookupPhase = lookupPhase,
                onRetryLookup = lookupRecovery::retry,
                playbackClock = playbackClock,
                isPlaying = isPlaying,
                isRemotePlaying = isRemotePlaying,
                hasSyncedLyrics = hasSyncedLyrics,
                syncOffsetMs = syncOffsetMs,
                totalTrackDuration = totalTrackDuration,
                canSeek = canSeek,
                textScaleFactor = textScaleFactor,
                onTextScaleChange = { textScaleFactor = it },
                onSyncOffsetChange = { newOffset ->
                    syncOffsetMs = syncOffsetStore.setOffsetAndGet(currentTrack.trackKey, newOffset)
                },
                onResetSyncOffset = {
                    syncOffsetMs = syncOffsetStore.setOffsetAndGet(currentTrack.trackKey, 0L)
                },
                onOpenTranslations = { showTranslationSettings = true },
                isReducedMotion = isReducedMotion,
                transposeSemitones = transposeSemitones,
                onTransposeChange = { transposeSemitones = it },
                chordsScrollState = chordsScrollState,
                notesInputText = notesInputText,
                onNotesChange = changeNotes,
                onSaveNotes = saveNotes,
                notesDirty = notesInputText != lastSavedNotes,
                onNotesFocusChange = { isNotesFocused = it },
                automaticTranslations = automaticTranslations,
                showTranslationSettings = showTranslationSettings,
                onDismissTranslationSettings = { showTranslationSettings = false },
                translation = translation,
                translationView = translationView,
                onTranslationViewChange = ::showTranslation,
                onToggleTranslation = toggleTranslation,
                romanizationDisplayMode = romanizationDisplayMode,
                readingResults = readingResults,
                favoriteSaving = favoriteSaving,
                onToggleFavorite = {
                    favoriteSaving = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { db.musicDao().toggleFavorite(currentTrack) }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            snackbarHostState.showSnackbar(context.getString(R.string.favorite_save_failed_error))
                        } finally {
                            favoriteSaving = false
                        }
                    }
                },
                onBack = onBack,
                onTrackInfo = { infoTrack = currentTrack },
                onStartTapSync = { openTapSync() },
                onOpenLibrary = onOpenLibrary,
                onOpenTeachMode = { onOpenTeachMode?.invoke(currentTrack) },
                onSeekMediaRaw = { target ->
                    localPlaybackPositionMs = target
                    localPositionAnchorMs = android.os.SystemClock.elapsedRealtime()
                    MediaSessionCollector.seekTo(target)
                },
                onPrevious = { MediaSessionCollector.skipToPrevious() },
                onTogglePlayback = {
                    val newPlaying = !isPlaying
                    localPlaybackPositionMs = playbackClock.rawPositionMs()
                    localPositionAnchorMs = android.os.SystemClock.elapsedRealtime()
                    localIsPlaying = newPlaying
                    MediaSessionCollector.togglePlayPause()
                },
                onNext = { MediaSessionCollector.skipToNext() },
                onConnect = { showConnectBottomSheet = true },
                onShare = { showShareDialog = true },
                overflow = overflow,
                sleeveModifier = sleeveModifier,
                handleModifier = handleModifier,
                snackbar = snackbarHostState
            )
        }

        // In portrait the messages stand over the lyrics (see the deck), so they never cover the transport.
        if (currentTrack == null || isLandscape) MatteSnackbarHost(
            snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 70.dp)
        )

        NowPlayingDialogs(
            db = db,
            snackbarHostState = snackbarHostState,
            currentTrack = currentTrack,
            displayedTrackKey = displayedTrackKey,
            lyricsCache = lyricsCache,
            onLyricsCacheUpdated = { lyricsCache = it },
            onSelectKaraokeMode = { selectedMode = NowPlayingMode.KARAOKE },
            infoTrack = infoTrack,
            onDismissInfo = { infoTrack = null },
            translationLanguage = translationLanguage,
            showOverlayPermissionDialog = showOverlayPermissionDialog,
            onDismissOverlayPermission = { showOverlayPermissionDialog = false },
            showCalibrationDialog = showCalibrationDialog,
            onDismissCalibration = { showCalibrationDialog = false },
            syncOffsetMs = syncOffsetMs,
            onSyncOffsetChange = { newOffset ->
                val track = currentTrack ?: return@NowPlayingDialogs
                syncOffsetMs = syncOffsetStore.setOffsetAndGet(track.trackKey, newOffset)
            },
            onResetSyncOffset = {
                val track = currentTrack ?: return@NowPlayingDialogs
                syncOffsetMs = syncOffsetStore.setOffsetAndGet(track.trackKey, 0L)
            },
            textScaleFactor = textScaleFactor,
            onTextScaleChange = { textScaleFactor = it },
            hasSyncedLyrics = hasSyncedLyrics,
            tapSyncTarget = tapSyncTarget,
            onTapSyncTargetChange = { tapSyncTarget = it },
            lrcHubOrigin = lrcHubOrigin,
            lrcHubActions = lrcHubActions,
            lrcHubReportTarget = lrcHubReportTarget,
            onDismissLrcHubReport = { lrcHubReportTarget = null },
            onLrcHubBusyChange = { lrcHubBusy = it },
            editLyricsTarget = editLyricsTarget,
            onDismissEditLyrics = { editLyricsTarget = null },
            showShareDialog = showShareDialog,
            shareQuoteFirst = selectedMode == NowPlayingMode.KARAOKE || selectedMode == NowPlayingMode.LYRICS,
            trackDurationMs = totalTrackDuration,
            onDismissShare = { showShareDialog = false },
            playbackClock = playbackClock,
            showConnectBottomSheet = showConnectBottomSheet,
            onDismissConnect = { showConnectBottomSheet = false },
            connectManager = connectManager,
            showRomanizationDialog = showRomanizationDialog,
            onDismissRomanization = { showRomanizationDialog = false },
            romanizationDisplayMode = romanizationDisplayMode,
            onRomanizationModeSelected = { romanizationDisplayMode = it; readingPreferences.saveMode(it) },
            lyricsReadingLanguage = lyricsReadingLanguage,
            onLyricsReadingLanguageSelected = { lyricsReadingLanguage = it; readingPreferences.saveLanguage(currentTrack?.trackKey, it) }
        )
    }
}

