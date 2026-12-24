package com.lirix.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.LookupPhase
import com.lirix.app.feature.lyrics.romanization.ReadingResult
import com.lirix.app.feature.lyrics.romanization.RomanizationDisplayMode
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.translations.AutomaticSongTranslations
import com.lirix.app.translations.SongTranslation
import com.lirix.app.ui.components.MatteSnackbarHost
import com.lirix.app.ui.components.MatteEasing
import com.lirix.app.ui.components.PlaybackClockContent
import com.lirix.app.ui.components.PlaybackUiClock
import com.lirix.app.ui.components.PlayerModeSelector
import com.lirix.app.ui.components.PlayerQuickControlsBar
import com.lirix.app.ui.components.PlayerScrubber
import com.lirix.app.ui.components.PlayerTopBar
import com.lirix.app.ui.components.PlayerTrackHeader
import com.lirix.app.ui.components.PlayerTransportRow
import com.lirix.app.ui.components.SCRUBBER_INTERVAL_MS
import com.lirix.app.ui.components.karaokeMediaSeekPosition
import com.lirix.app.ui.components.matteRaised
import com.lirix.app.ui.components.softLine
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.wrapped.rememberCoverPalette
import com.lirix.app.ui.wrapped.withCoverAccents

/**
 * Portrait player deck of the approved mockup (TASK-UI-MOB-02): source line, track header, lyrics,
 * thumb-zone steppers, scrubber, transport and mode tabs. Only the lyrics take the free height.
 */
@Composable
internal fun NowPlayingPortraitDeck(
    currentTrack: TrackEntity,
    lyricsCache: LyricsCacheEntity?,
    sourceCaption: String,
    unknownArtistLabel: String,
    selectedMode: NowPlayingMode,
    onSelectMode: (NowPlayingMode) -> Unit,
    isCompactPortrait: Boolean,
    isFocusMode: Boolean,
    onToggleFocusMode: () -> Unit,
    isHideControlsForNotes: Boolean,
    isLoadingLyrics: Boolean,
    lookupPhase: LookupPhase,
    onRetryLookup: () -> Unit,
    playbackClock: PlaybackUiClock,
    isPlaying: Boolean,
    isRemotePlaying: Boolean,
    hasSyncedLyrics: Boolean,
    syncOffsetMs: Long,
    totalTrackDuration: Long,
    canSeek: Boolean,
    textScaleFactor: Float,
    onTextScaleChange: (Float) -> Unit,
    onSyncOffsetChange: (Long) -> Unit,
    onResetSyncOffset: () -> Unit,
    onOpenTranslations: () -> Unit,
    isReducedMotion: Boolean,
    transposeSemitones: Int,
    onTransposeChange: (Int) -> Unit,
    chordsScrollState: ScrollState,
    notesInputText: String,
    onNotesChange: (String) -> Unit,
    onSaveNotes: () -> Unit,
    notesDirty: Boolean,
    onNotesFocusChange: (Boolean) -> Unit,
    automaticTranslations: AutomaticSongTranslations?,
    showTranslationSettings: Boolean,
    onDismissTranslationSettings: () -> Unit,
    translation: SongTranslation?,
    translationView: Int,
    onTranslationViewChange: (Int) -> Unit,
    onToggleTranslation: () -> Unit,
    romanizationDisplayMode: RomanizationDisplayMode,
    readingResults: Map<String, ReadingResult>,
    favoriteSaving: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    onTrackInfo: () -> Unit,
    onStartTapSync: () -> Unit,
    onOpenTeachMode: () -> Unit,
    onOpenLibrary: (() -> Unit)? = null,
    onSeekMediaRaw: (Long) -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayback: () -> Unit,
    onNext: () -> Unit,
    onConnect: () -> Unit,
    onShare: () -> Unit,
    overflow: @Composable () -> Unit,
    sleeveModifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
    snackbar: SnackbarHostState? = null
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val shownArtist = displayArtist(currentTrack.artist, unknownArtistLabel)
    val duration = if (isReducedMotion) 0 else 260

    Box(Modifier.fillMaxSize().coverGlow(currentTrack.albumArtUri, isReducedMotion)) {
        Column(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
        // 1. ⌄ · source · ⋮
        Chrome(visible = !isFocusMode, duration = duration, fromTop = true) {
            PlayerTopBar(
                caption = if (isCompactPortrait) "${currentTrack.title} — $shownArtist" else sourceCaption,
                onCollapse = onBack,
                overflow = overflow,
                modifier = handleModifier
            )
        }

        // 2. Track header: gives way on short screens (<700dp), in Focus Mode and while notes are edited.
        Chrome(visible = !isCompactPortrait && !isFocusMode && !isHideControlsForNotes, duration = duration, fromTop = true) {
            PlayerTrackHeader(
                title = currentTrack.title,
                artistLine = playerArtistLine(shownArtist, currentTrack.title, currentTrack.album),
                artist = shownArtist,
                albumArtUri = currentTrack.albumArtUri,
                onTrackInfo = onTrackInfo,
                translationShown = translationView != 0,
                translationAvailable = translation != null,
                onToggleTranslation = onToggleTranslation,
                favorite = currentTrack.isFavorite,
                favoriteSaving = favoriteSaving,
                onToggleFavorite = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleFavorite()
                },
                modifier = handleModifier,
                sleeveModifier = sleeveModifier
            )
        }

        // 3. Lyrics. Double-tap toggles Focus Mode; TalkBack has it as a custom action.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(context.getString(R.string.action_toggle_focus)) {
                            onToggleFocusMode()
                            true
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleFocusMode()
                        }
                    )
                }
                .padding(horizontal = 18.dp)
        ) {
            RenderTeleprompterContent(
                selectedMode = selectedMode,
                lyricsCache = lyricsCache,
                currentTrack = currentTrack,
                isLoadingLyrics = isLoadingLyrics,
                lookupPhase = lookupPhase,
                onRetryLookup = onRetryLookup,
                playbackClock = playbackClock,
                isPlaying = isPlaying,
                syncOffsetMs = syncOffsetMs,
                canSeek = canSeek,
                fontScale = textScaleFactor,
                isLandscape = false,
                isReducedMotion = isReducedMotion,
                onSeekTo = { targetMs ->
                    onSeekMediaRaw(karaokeMediaSeekPosition(targetMs, syncOffsetMs, totalTrackDuration))
                },
                onStartTapSync = onStartTapSync,
                onOpenTeachMode = onOpenTeachMode,
                transposeSemitones = transposeSemitones,
                onTransposeChange = onTransposeChange,
                chordsScrollState = chordsScrollState,
                notesText = notesInputText,
                onNotesChange = onNotesChange,
                onSaveNotes = onSaveNotes,
                notesDirty = notesDirty,
                onNotesFocusChange = onNotesFocusChange,
                totalTrackDuration = totalTrackDuration,
                automaticTranslations = automaticTranslations,
                showTranslationSettings = showTranslationSettings,
                onDismissTranslationSettings = onDismissTranslationSettings,
                romanizationMode = romanizationDisplayMode,
                onToggleFocusMode = onToggleFocusMode,
                readingResults = readingResults,
                translation = translation,
                translationView = translationView,
                onTranslationViewChange = onTranslationViewChange,
                onOpenText = { onSelectMode(NowPlayingMode.LYRICS) },
                onOpenLibrary = onOpenLibrary
            )
            if (snackbar != null) MatteSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }

        // 4. Zero-shift thumb-zone quick bar: font size + the control of the current tab
        Chrome(visible = !isCompactPortrait && !isFocusMode && !isHideControlsForNotes, duration = duration, fromTop = false) {
            PlayerQuickControlsBar(
                selectedMode = selectedMode,
                fontScale = textScaleFactor,
                onFontScaleChange = onTextScaleChange,
                hasSyncedLyrics = hasSyncedLyrics,
                syncOffsetMs = syncOffsetMs,
                onSyncOffsetChange = onSyncOffsetChange,
                onResetSyncOffset = onResetSyncOffset,
                transposeSemitones = transposeSemitones,
                onTransposeChange = onTransposeChange,
                translationShown = translationView != 0,
                onToggleTranslation = onToggleTranslation,
                onOpenTranslations = onOpenTranslations,
                notesDirty = notesDirty,
                onSaveNotes = onSaveNotes
            )
        }

        // 5. Scrubber with the times under the groove
        Chrome(visible = !isFocusMode && !isHideControlsForNotes, duration = duration, fromTop = false) {
            PlaybackClockContent(playbackClock, intervalMs = SCRUBBER_INTERVAL_MS) { playbackPositionMs ->
                PlayerScrubber(
                    positionMs = karaokeMediaSeekPosition(playbackPositionMs, syncOffsetMs, totalTrackDuration),
                    durationMs = totalTrackDuration,
                    onSeek = onSeekMediaRaw,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }
        }

        // 6. Transport: in Focus Mode only ⏮ · ⏸ · ⏭ stay
        Chrome(visible = !isHideControlsForNotes, duration = duration, fromTop = false) {
            PlayerTransportRow(
                isPlaying = isPlaying,
                connected = isRemotePlaying,
                onConnect = onConnect,
                onPrevious = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onPrevious()
                },
                onTogglePlayback = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onTogglePlayback()
                },
                onNext = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onNext()
                },
                onShare = onShare,
                focusMode = isFocusMode,
                reducedMotion = isReducedMotion
            )
        }

        // 7. Mode tabs
        Chrome(visible = !isFocusMode && !isHideControlsForNotes, duration = duration, fromTop = false) {
            PlayerModeSelector(
                selected = selectedMode,
                onSelect = onSelectMode,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 4.dp)
            )
        }

        if (!isHideControlsForNotes) Spacer(Modifier.height(6.dp))
        }

        // Floats over the lyrics, so entering Focus Mode does not push the text down.
        val chipShift = with(LocalDensity.current) { 10.dp.roundToPx() }
        AnimatedVisibility(
            visible = isFocusMode,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
            enter = if (isReducedMotion) EnterTransition.None else fadeIn(tween(200)) + slideInVertically(tween(220, easing = MatteEasing)) { -chipShift },
            exit = if (isReducedMotion) ExitTransition.None else fadeOut(tween(140)) + slideOutVertically(tween(180)) { -chipShift }
        ) {
            FocusExitChip(onToggleFocusMode)
        }
    }
}

/** A block of controls that folds away towards the screen edge it sits at. */
@Composable
private fun ColumnScope.Chrome(visible: Boolean, duration: Int, fromTop: Boolean, content: @Composable () -> Unit) {
    val edge = if (fromTop) Alignment.Bottom else Alignment.Top
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(duration, easing = MatteEasing), expandFrom = edge) + fadeIn(tween(duration)),
        exit = shrinkVertically(tween(duration, easing = MatteEasing), shrinkTowards = edge) + fadeOut(tween(duration * 2 / 3))
    ) { content() }
}

@Composable
private fun FocusExitChip(onClick: () -> Unit) {
    val colors = LirixThemeTokens.colors
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("player-focus-exit"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .matteRaised(colors, CircleShape, 4.dp)
                .border(1.dp, colors.softLine, CircleShape)
                .padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Text(
                stringResource(R.string.player_focus_exit),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = colors.textSecondary,
                maxLines = 1
            )
        }
    }
}

/**
 * The soft light the cover throws on the matte background, behind the status bar too. Its colour is
 * the cover's own (the theme accent without a cover) and changes gently with the song.
 */
@Composable
private fun Modifier.coverGlow(artUri: String?, reducedMotion: Boolean): Modifier {
    val colors = LirixThemeTokens.colors
    val cover = rememberCoverPalette(artUri)
    val target = remember(colors, cover) { colors.withCoverAccents(cover).accentPrimary }
    val glow: State<Color> = animateColorAsState(target, tween(if (reducedMotion) 0 else 600), label = "CoverGlow")
    val strength = if (colors.isDark) 0.15f else 0.08f
    return drawBehind {
        // An ellipse of 70 % × 22 % of the screen around the sleeve.
        val radius = size.width * 0.7f
        val center = Offset(size.width * 0.22f, size.height * 0.09f)
        scale(scaleX = 1f, scaleY = size.height * 0.22f / radius, pivot = center) {
            drawCircle(
                Brush.radialGradient(
                    0f to glow.value.copy(alpha = strength),
                    0.5f to glow.value.copy(alpha = strength * 0.45f),
                    1f to Color.Transparent,
                    center = center, radius = radius
                ),
                radius, center
            )
        }
    }
}
