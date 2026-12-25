package com.lirix.app.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirix.app.ingestion.SyncOffsetStore
import com.lirix.app.R
import com.lirix.app.classifier.SharedMediaPayload
import com.lirix.app.feature.lyrics.KaraokeLine
import com.lirix.app.feature.music.ParsedTrackInfo
import com.lirix.app.ingestion.MediaSessionCollector
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.blacklist.BlacklistSettingsScreen
import com.lirix.app.ui.components.HubNavigationBar
import com.lirix.app.ui.components.LirixIcons
import com.lirix.app.ui.components.MatteEasing
import com.lirix.app.ui.components.MiniPlayer
import com.lirix.app.ui.components.PlaybackUiClock
import com.lirix.app.ui.components.ShareLyricsAttachDialog
import com.lirix.app.ui.components.rememberReducedMotion
import com.lirix.app.ui.settings.SettingsContent
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.imeIsShown
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Places of the app. The hub has three of them in the bottom navigation; the player is a sheet over
 * the hub and keeps its entry for its saved state and for state saved by earlier versions.
 */
enum class AppTab(
    val route: String,
    @StringRes val titleRes: Int,
    val icon: ImageVector
) {
    NOW_PLAYING("now_playing", R.string.tab_now_playing, LirixIcons.Play),
    LIBRARY("library", R.string.tab_library, LirixIcons.Library),
    WRAPPED("wrapped", R.string.tab_wrapped, LirixIcons.Stats),
    SETTINGS("settings", R.string.tab_settings, LirixIcons.Settings);

    companion object {
        /** Bottom navigation, in order. */
        val hub = listOf(LIBRARY, WRAPPED, SETTINGS)
    }
}

/** Song, clock and timed lines shared by the mini-player, the turntable of «Итоги» and the player. */
@Stable
internal class HubPlayback(
    val current: CurrentTrack?,
    val clock: PlaybackUiClock,
    val durationMs: Long,
    val lyrics: LyricsCacheEntity?,
    val lines: List<KaraokeLine>,
    val recentTracks: List<TrackEntity>
)

@Composable
private fun rememberHubPlayback(selected: TrackEntity?, initial: ParsedTrackInfo?): HubPlayback {
    val context = LocalContext.current
    val db = remember(context) { AppDatabase.getInstance(context) }
    val offsets = remember(context) { SyncOffsetStore(context) }
    val live by MediaSessionCollector.livePlaybackFlow.collectAsStateWithLifecycle()
    val recent by remember(db) { db.musicDao().observeRecentTracks() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val track = remember(live, selected, initial, recent) { resolveCurrentTrack(live, selected, initial, recent) }
    val key = track?.trackKey
    val lyrics by remember(db, key) { if (key == null) flowOf(null) else db.lyricsDao().observeLyrics(key) }
        .collectAsStateWithLifecycle(initialValue = null)
    val shownLyrics = lyrics?.takeIf { it.trackKey == key }
    val lines by produceState(emptyList<KaraokeLine>(), key, track?.syncedLyrics, shownLyrics) {
        value = withContext(Dispatchers.Default) {
            track?.let { librarySongLyrics(it, shownLyrics).synced }?.let(::parseLrcLinesStrict).orEmpty()
        }
    }
    // The player reports exactly this song: only then its position and duration belong to the plate.
    val snapshot = live?.takeIf { it.isAbout(track) }
    val clock = remember(snapshot, key) { PlaybackUiClock(snapshot, syncOffsetMs = offsets.getOffset(key.orEmpty())) }
    val current = remember(track, snapshot) { track?.let { CurrentTrack(it, isPlaying = snapshot?.isPlaying == true, isLive = snapshot != null) } }
    return remember(current, clock, shownLyrics, lines, recent) {
        HubPlayback(current, clock, snapshot?.durationMs ?: 0L, shownLyrics, lines, recent)
    }
}

/**
 * Root of the app: the hub (library, «Итоги», settings) with the mini-player and the bottom
 * navigation, the player as a sheet that rises out of the mini-player, and the full-screen tools
 * (Teach Mode, blacklist) above both. Draws edge to edge.
 */
@Composable
fun AppScaffold(
    initialLyricsTrack: ParsedTrackInfo? = null,
    onLyricsDialogConsumed: () -> Unit = {},
    /** The song was asked for just now (a tap on its notification), not merely remembered from before. */
    playerRequested: Boolean = false,
    onPlayerRequestConsumed: () -> Unit = {},
    initialSharedPayload: SharedMediaPayload? = null,
    onSharedPayloadConsumed: () -> Unit = {}
) {
    val reducedMotion = rememberReducedMotion()
    val sheet = rememberPlayerSheetState(animate = !reducedMotion)
    var hubTab by rememberSaveable { mutableStateOf(AppTab.LIBRARY) }
    // Everything the user opened stays open when the screen is turned.
    var viewingTrack by rememberSaveable(stateSaver = OpenedTrackSaver) { mutableStateOf<TrackEntity?>(null) }
    /** Player tab to open [viewingTrack] on (chords for a library chord match); consumed once. */
    var viewingMode by remember { mutableStateOf<NowPlayingMode?>(null) }
    var activeTeachTrack by rememberSaveable(stateSaver = OpenedTrackSaver) { mutableStateOf<TrackEntity?>(null) }
    var activeTeachUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var isTeachModeOpen by rememberSaveable { mutableStateOf(false) }
    var pendingSharedLyricsText by rememberSaveable(stateSaver = SharedLyricsSaver) { mutableStateOf<String?>(null) }
    var isBlacklistSettingsOpen by rememberSaveable { mutableStateOf(false) }

    // A lyrics intent from the status bar notification opens the player.
    LaunchedEffect(playerRequested) {
        if (!playerRequested) return@LaunchedEffect
        // The song of the notification, not the one opened from the library before it.
        viewingTrack = null
        sheet.open()
        onPlayerRequestConsumed()
    }

    // Handle shared payload from Android Share Intent
    LaunchedEffect(initialSharedPayload) {
        when (val payload = initialSharedPayload) {
            is SharedMediaPayload.WebUrl -> {
                activeTeachUrl = payload.url
                isTeachModeOpen = true
                onSharedPayloadConsumed()
            }
            is SharedMediaPayload.LyricsText -> {
                if (payload.text.isNotBlank()) {
                    pendingSharedLyricsText = payload.text
                }
                onSharedPayloadConsumed()
            }
            null -> Unit
        }
    }

    val colors = LirixThemeTokens.colors
    val stateHolder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val playback = rememberHubPlayback(viewingTrack, initialLyricsTrack)
    fun openTrack(track: TrackEntity, mode: NowPlayingMode? = null) {
        viewingTrack = track
        viewingMode = mode
        sheet.open()
    }

    // Warm up the default «Итоги» snapshot in the background after initial frame settles so
    // the very first transition to the Wrapped tab renders immediately without jank.
    val scaffoldContext = LocalContext.current
    LaunchedEffect(scaffoldContext) {
        kotlinx.coroutines.delay(600L)
        WrappedScreenSnapshotCache.prewarm(AppDatabase.getInstance(scaffoldContext))
    }

    Box(Modifier.fillMaxSize().background(colors.appBackground)) {
        RestingWhile(paused = sheet.coversHub) {
            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (sheet.coversHub) 0f else 1f }
                    .then(if (sheet.isOpen) Modifier.clearAndSetSemantics { } else Modifier)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .imePadding()
            ) {
                HubPanes(
                    tab = hubTab, onTab = { hubTab = it }, stateHolder = stateHolder, reducedMotion = reducedMotion,
                    swipeBlocked = sheet.isShown || isTeachModeOpen || isBlacklistSettingsOpen || pendingSharedLyricsText != null,
                    modifier = Modifier.weight(1f)
                ) { tab, onFilterBounds ->
                    when (tab) {
                        AppTab.LIBRARY, AppTab.NOW_PLAYING -> LibraryScreen(
                            onFilterBoundsChanged = onFilterBounds,
                            onTrackSelected = { openTrack(it) },
                            onOpenBlacklistSettings = { isBlacklistSettingsOpen = true },
                            // Only shows the found song's chords; the external player keeps playing what it plays.
                            onChordsMatchSelected = { openTrack(it, NowPlayingMode.CHORDS) },
                            onOpenSettings = { hubTab = AppTab.SETTINGS },
                            currentTrackKey = playback.current?.track?.trackKey,
                            knownTracks = playback.recentTracks
                        )
                        AppTab.WRAPPED -> WrappedScreen(
                            current = playback.current,
                            onTogglePlayback = { MediaSessionCollector.togglePlayPause() },
                            onOpenTrack = { openTrack(it) }
                        )
                        AppTab.SETTINGS -> SettingsContent(onBack = null)
                    }
                }
                // The keyboard needs the height more than the bars do.
                if (!imeIsShown()) {
                    playback.current?.let { current ->
                        MiniPlayer(
                            title = current.track.title,
                            artist = displayArtist(current.track.artist, stringResource(R.string.unknown_artist)),
                            artUri = current.track.albumArtUri,
                            isPlaying = current.isPlaying,
                            clock = playback.clock,
                            durationMs = playback.durationMs,
                            lines = playback.lines,
                            onOpen = { sheet.open() },
                            onTogglePlayback = { MediaSessionCollector.togglePlayPause() },
                            coverModifier = Modifier
                                .onGloballyPositioned { if (it.isAttached) sheet.miniCover = it.boundsInRoot() }
                                .graphicsLayer { alpha = if (sheet.coverIsFlying) 0f else 1f },
                            reducedMotion = reducedMotion
                        )
                    }
                    HubNavigationBar(hubTab, { hubTab = it })
                }
            }
        }

        PlayerSheet(sheet) { sleeve ->
            stateHolder.SaveableStateProvider(AppTab.NOW_PLAYING.route) {
                NowPlayingScreen(
                    initialTrack = initialLyricsTrack,
                    selectedTrack = viewingTrack,
                    onTrackConsumed = {
                        onLyricsDialogConsumed()
                        viewingTrack = null
                    },
                    onOpenTeachMode = { track ->
                        activeTeachTrack = track
                        activeTeachUrl = null
                        isTeachModeOpen = true
                    },
                    onOpenBlacklistSettings = { isBlacklistSettingsOpen = true },
                    onBack = { sheet.close() },
                    onOpenLibrary = {
                        hubTab = AppTab.LIBRARY
                        sheet.close()
                    },
                    initialMode = viewingMode,
                    onInitialModeConsumed = { viewingMode = null },
                    knownTracks = playback.recentTracks,
                    knownLyrics = playback.lyrics,
                    sleeveModifier = sleeve,
                    handleModifier = Modifier.sheetHandle(sheet)
                )
            }
        }
        FlyingCover(sheet, playback.current?.track?.albumArtUri)

        // Share Lyrics Attach Dialog overlay
        pendingSharedLyricsText?.let { lyricsText ->
            val context = LocalContext.current
            ShareLyricsAttachDialog(
                lyricsText = lyricsText,
                onDismissRequest = { pendingSharedLyricsText = null },
                onTrackSelected = { selectedTrack ->
                    // This dialog closes in the same frame and the screen may be turned: the text is saved anyway.
                    scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
                        withContext(NonCancellable) { attachSharedLyrics(AppDatabase.getInstance(context), selectedTrack, lyricsText) }
                    }
                    openTrack(selectedTrack)
                    pendingSharedLyricsText = null
                }
            )
        }

        FullScreenTool(isTeachModeOpen, reducedMotion) {
            val teachContext = LocalContext.current
            val teachLanguage = remember(isTeachModeOpen) {
                teachContext.getSharedPreferences("lirix_translations", android.content.Context.MODE_PRIVATE)
                    .getString("target_language", "ru") ?: "ru"
            }
            TeachModeScreen(
                initialUrl = activeTeachUrl,
                targetTrack = activeTeachTrack ?: viewingTrack,
                initialTargetLanguage = teachLanguage,
                onClose = {
                    isTeachModeOpen = false
                    activeTeachUrl = null
                },
                onRuleSaved = {
                    // Rule saved, keep open or close based on user preference
                },
                onLyricsAttached = { sheet.open() }
            )
        }

        FullScreenTool(isBlacklistSettingsOpen, reducedMotion) {
            BlacklistSettingsScreen(onBack = { isBlacklistSettingsOpen = false })
        }
    }
}

/** Words fit easily; a whole book would not fit into the saved state, and Android crashes on that. */
private val SharedLyricsSaver = Saver<String?, String>(save = { it?.takeIf { text -> text.length <= 50_000 } }, restore = { it })

/** Text sent from another app is a choice of the user: no source replaces it, chords and notes stay. */
internal suspend fun attachSharedLyrics(db: AppDatabase, track: TrackEntity, text: String) {
    try {
        TeachModeBindingHelper.bindManualContentToTrack(db, track, text, TargetContentType.LYRICS, domain = "")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "Saving the shared lyrics failed")
    }
}

/** A tool that covers everything, status bar area included. */
@Composable
private fun FullScreenTool(visible: Boolean, reducedMotion: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(if (reducedMotion) 0 else 240)) + slideInVertically(tween(if (reducedMotion) 0 else 240)) { it / 24 },
        exit = fadeOut(tween(if (reducedMotion) 0 else 180))
    ) {
        Box(Modifier.fillMaxSize().background(LirixThemeTokens.colors.appBackground).windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
    }
}

/**
 * The three places of the hub. They change with a short sideways step; a horizontal swipe goes to
 * the neighbour unless a child (a slider, a chart, the filters) or the system edge owns the gesture.
 */
@Composable
private fun HubPanes(
    tab: AppTab,
    onTab: (AppTab) -> Unit,
    stateHolder: SaveableStateHolder,
    reducedMotion: Boolean,
    swipeBlocked: Boolean,
    modifier: Modifier = Modifier,
    pane: @Composable (AppTab, onFilterBounds: (Rect?) -> Unit) -> Unit
) {
    var filterBounds by remember { mutableStateOf<Rect?>(null) }
    var contentBounds by remember { mutableStateOf<Rect?>(null) }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val view = LocalView.current
    val leftSystemEdge = WindowInsets.systemGestures.getLeft(density, layoutDirection).toFloat()
    val rightSystemEdge = WindowInsets.systemGestures.getRight(density, layoutDirection).toFloat()
    val minimumEdge = with(density) { 24.dp.toPx() }
    val minimumDistance = with(density) { 56.dp.toPx() }
    val step = with(density) { 17.dp.roundToPx() }
    val currentOnTab by rememberUpdatedState(onTab)
    Box(
        modifier
            .fillMaxWidth()
            // The bars below already stand on the navigation inset.
            .consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .onGloballyPositioned { contentBounds = it.boundsInWindow() }
            .pointerInput(tab, swipeBlocked, leftSystemEdge, rightSystemEdge, layoutDirection) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val bounds = contentBounds
                    val absolute = if (bounds != null) Offset(bounds.left + down.position.x, bounds.top + down.position.y) else null
                    val inFilter = tab == AppTab.LIBRARY && absolute != null && filterBounds?.contains(absolute) == true
                    val allowed = mayStartTabSwipe(swipeBlocked, absolute?.x, view.width.toFloat(),
                        maxOf(leftSystemEdge, minimumEdge), maxOf(rightSystemEdge, minimumEdge), inFilter)
                    val gate = TabSwipeGesture(viewConfiguration.touchSlop, minimumDistance, allowed)
                    var dragging = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        if (event.changes.count { it.pressed } > 1) break
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (dragging) {
                                change.consume()
                                gate.destination(AppTab.hub.indexOf(tab), AppTab.hub.size, layoutDirection == LayoutDirection.Rtl)
                                    ?.let { currentOnTab(AppTab.hub[it]) }
                            }
                            break
                        }
                        val delta = change.position - change.previousPosition
                        if (delta.x != 0f || delta.y != 0f) {
                            dragging = gate.move(delta.x, delta.y, change.isConsumed)
                            if (dragging) change.consume()
                        }
                    }
                }
            }
    ) {
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                else {
                    val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(tween(230, easing = MatteEasing)) { direction * step } + fadeIn(tween(180)))
                        .togetherWith(slideOutHorizontally(tween(230, easing = MatteEasing)) { -direction * step } + fadeOut(tween(130)))
                        .using(null)
                }
            },
            label = "HubPane"
        ) { target ->
            stateHolder.SaveableStateProvider(target.route) { pane(target) { filterBounds = it } }
        }
    }
}
