package com.lirix.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.AmDmChordParser
import com.lirix.app.feature.lyrics.LookupPhase
import com.lirix.app.feature.lyrics.LrcSyncEngine
import com.lirix.app.feature.lyrics.romanization.ReadingResult
import com.lirix.app.feature.lyrics.romanization.RomanizationDisplayMode
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.automaticLookupAcceptedTrackField
import com.lirix.app.translations.AutomaticSongTranslations
import com.lirix.app.translations.SongTranslationProviders
import com.lirix.app.translations.TranslationPanel
import com.lirix.app.translations.TranslationRuntime
import com.lirix.app.ui.components.EmptyPlayerStateView
import com.lirix.app.ui.components.LookupRetryStatus
import com.lirix.app.ui.components.PlaybackClockContent
import com.lirix.app.ui.components.PlaybackUiClock
import com.lirix.app.ui.components.PlayerEmptyStateType
import com.lirix.app.ui.components.RomanizedKaraokeLine
import com.lirix.app.ui.components.karaokeActiveLineIndex
import com.lirix.app.ui.components.karaokeOccurrenceKey
import com.lirix.app.ui.player.ChordsTabContent
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily
import com.lirix.app.ui.theme.toSentenceCase

/**
 * Shared teleprompter content renderer across portrait and landscape decks.
 */
@Composable
internal fun RenderTeleprompterContent(
    selectedMode: NowPlayingMode,
    lyricsCache: LyricsCacheEntity?,
    currentTrack: TrackEntity,
    isLoadingLyrics: Boolean,
    lookupPhase: LookupPhase = LookupPhase.Incomplete,
    onRetryLookup: (() -> Unit)? = null,
    playbackClock: PlaybackUiClock,
    isPlaying: Boolean,
    syncOffsetMs: Long,
    canSeek: Boolean,
    fontScale: Float,
    isLandscape: Boolean,
    isReducedMotion: Boolean,
    onSeekTo: (Long) -> Unit,
    onStartTapSync: () -> Unit,
    onOpenTeachMode: () -> Unit,
    transposeSemitones: Int,
    onTransposeChange: (Int) -> Unit,
    chordsScrollState: ScrollState,
    notesText: String,
    onNotesChange: (String) -> Unit,
    onSaveNotes: () -> Unit = {},
    onNotesFocusChange: (Boolean) -> Unit = {},
    totalTrackDuration: Long = 0L,
    automaticTranslations: AutomaticSongTranslations? = null,
    showTranslationSettings: Boolean = false,
    onDismissTranslationSettings: () -> Unit = {},
    romanizationMode: RomanizationDisplayMode = RomanizationDisplayMode.ORIGINAL_ONLY,
    readingResults: Map<String, ReadingResult> = emptyMap()
) {
    Crossfade(
        targetState = selectedMode,
        animationSpec = tween(if (isReducedMotion) 0 else 280),
        modifier = Modifier.fillMaxSize(),
        label = "PlayerReadingMode"
    ) { presentedMode ->
        val tokens = LirixThemeTokens.colors

        if (presentedMode == NowPlayingMode.NOTES) {
            val keyboardController = LocalSoftwareKeyboardController.current
            val focusManager = LocalFocusManager.current
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .padding(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.notes_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = tokens.textSecondary
                    )
                    // The only completion action of the notes editor (the field hint is not a second one).
                    TextButton(
                        onClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            onNotesFocusChange(false)
                            onSaveNotes()
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = stringResource(R.string.action_done),
                            tint = tokens.accentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_done),
                            color = tokens.accentPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
                OutlinedTextField(
                    value = notesText,
                    onValueChange = onNotesChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .onFocusChanged { focusState ->
                            onNotesFocusChange(focusState.isFocused)
                        },
                    placeholder = {
                        Text(stringResource(R.string.notes_examples_hint))
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = tokens.surfacePrimary,
                        unfocusedContainerColor = tokens.surfacePrimary,
                        focusedTextColor = tokens.textPrimary,
                        unfocusedTextColor = tokens.textPrimary,
                        focusedBorderColor = tokens.accentPrimary,
                        unfocusedBorderColor = tokens.borderSubtle
                    )
                )
            }
            return@Crossfade
        }

        if (isLoadingLyrics && presentedMode != NowPlayingMode.CHORDS) {
            EmptyPlayerStateView(
                stateType = PlayerEmptyStateType.SEARCHING_LYRICS,
                trackTitle = currentTrack.title,
                trackArtist = currentTrack.artist,
                modifier = Modifier.fillMaxSize()
            )
            return@Crossfade
        }

        val validCache = if (lyricsCache?.trackKey == currentTrack.trackKey) lyricsCache else null
        val effectivePlain = validCache?.plainLyrics?.takeUnless { validCache?.provider == "note:user" }?.takeIf { it.isNotBlank() }
            ?: automaticLookupAcceptedTrackField(currentTrack.plainLyrics, currentTrack, validCache)
        val effectiveSynced = validCache?.syncedLyricsLrc?.takeUnless { validCache?.provider == "note:user" }?.takeIf { it.isNotBlank() }
            ?: automaticLookupAcceptedTrackField(currentTrack.syncedLyrics, currentTrack, validCache)

        when (presentedMode) {
            NowPlayingMode.KARAOKE -> {
                val hasLrc = !effectiveSynced.isNullOrBlank()
                val hasPlain = !effectivePlain.isNullOrBlank()

                if (hasLrc) {
                    val timestamps = remember(effectiveSynced) {
                        parseLrcLinesStrict(effectiveSynced.orEmpty()).map { it.timestampMs }
                    }
                    PlaybackClockContent(playbackClock, lyricTimestamps = timestamps) { playbackPositionMs ->
                        HighFidelityKaraokePlayer(
                            lrcText = effectiveSynced,
                            plainText = effectivePlain,
                            playbackPositionMs = playbackPositionMs,
                            isPlaying = isPlaying,
                            onSeekTo = onSeekTo,
                            onStartTapSync = onStartTapSync,
                            fontScale = fontScale,
                            isLandscape = isLandscape,
                            canSeek = canSeek,
                            isReducedMotion = isReducedMotion,
                            romanizationMode = romanizationMode,
                            readingResults = readingResults,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else if (hasPlain) {
                    PlainLyricsReadingView(
                        lyricsText = effectivePlain.orEmpty(),
                        onStartTapSync = onStartTapSync,
                        fontScale = fontScale,
                        romanizationMode = romanizationMode,
                        readingResults = readingResults,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    EmptyPlayerStateView(
                        stateType = PlayerEmptyStateType.LYRICS_NOT_FOUND,
                        lookupPhase = lookupPhase,
                        onRetry = onRetryLookup,
                        trackTitle = currentTrack.title,
                        trackArtist = currentTrack.artist,
                        onSearchManual = onOpenTeachMode,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            NowPlayingMode.LYRICS -> {
                if (effectivePlain.isNullOrBlank() && effectiveSynced.isNullOrBlank()) {
                    EmptyPlayerStateView(
                        stateType = PlayerEmptyStateType.LYRICS_NOT_FOUND,
                        lookupPhase = lookupPhase,
                        onRetry = onRetryLookup,
                        trackTitle = currentTrack.title,
                        trackArtist = currentTrack.artist,
                        onSearchManual = onOpenTeachMode,
                        modifier = Modifier.fillMaxSize()
                    )
                    return@Crossfade
                }
                val context = LocalContext.current
                val database = remember(context) { AppDatabase.getInstance(context) }
                val provider = remember { SongTranslationProviders() }
                val machineFallback = remember(context) { TranslationRuntime.create(context) }
                Column(Modifier.fillMaxSize()) {
                    TranslationPanel(
                        currentTrack.trackKey,
                        "${currentTrack.artist} — ${currentTrack.title}",
                        effectivePlain ?: effectiveSynced?.let { LrcSyncEngine.parseLrcLinesStrict(it).joinToString("\n") { line -> line.text } }.orEmpty(),
                        database.songTranslationDao(),
                        provider::load,
                        Modifier.weight(1f),
                        automaticTranslations,
                        currentTrack.title,
                        currentTrack.artist,
                        compact = true,
                        settingsExpanded = showTranslationSettings,
                        onDismissSettings = onDismissTranslationSettings,
                        machineFallback = machineFallback,
                        machineAttribution = { TranslationRuntime.Attribution() },
                        originalLineContent = if (romanizationMode == RomanizationDisplayMode.ORIGINAL_ONLY) null else { raw ->
                            RomanizedKaraokeLine(
                                raw,
                                romanizationMode,
                                reading = readingResults[raw],
                                fontFamily = LiterataFontFamily,
                                fontSize = (18 * fontScale).sp
                            )
                        }
                    )
                }
            }

            NowPlayingMode.CHORDS -> {
                val chords = validCache?.chordsAmDm?.takeIf { it.isNotBlank() }
                    ?: AmDmChordParser.detectAndFormatInlineChords(effectivePlain.orEmpty())
                if (!chords.isNullOrBlank()) {
                    ChordsTabContent(
                        chordsText = chords,
                        durationMs = totalTrackDuration,
                        initialTransposeSemitones = transposeSemitones,
                        onTransposeChange = onTransposeChange,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val retainedWords = effectivePlain?.takeIf { it.isNotBlank() }
                        ?: effectiveSynced?.let { LrcSyncEngine.parseLrcLinesStrict(it).joinToString("\n") { line -> line.text } }
                    Column(Modifier.fillMaxSize()) {
                        if (!retainedWords.isNullOrBlank()) {
                            LookupRetryStatus(lookupPhase, onRetryLookup, searchingChords = true)
                            PlainLyricsReadingView(
                                lyricsText = retainedWords,
                                onStartTapSync = onStartTapSync,
                                showUnsyncedBadge = false,
                                fontScale = fontScale,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            EmptyPlayerStateView(
                                stateType = if (lookupPhase == LookupPhase.Loading) PlayerEmptyStateType.SEARCHING_LYRICS else PlayerEmptyStateType.LYRICS_NOT_FOUND,
                                trackTitle = currentTrack.title,
                                trackArtist = currentTrack.artist,
                                lookupPhase = lookupPhase,
                                onRetry = onRetryLookup,
                                onSearchManual = onOpenTeachMode,
                                searchingChords = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            NowPlayingMode.NOTES -> { /* Handled above */ }
        }
    }
}

/**
 * 120Hz Teleprompter Karaoke Player conforming to SPEC-UI-MOBILE-2.0.
 *
 * Characteristics:
 * - Golden ratio vertical anchor (~40% height)
 * - 3dp left accent bar on active block
 * - Literata Serif font with Sentence case
 * - Long-press for seekTo (blocked if canSeek == false)
 * - Instant transition on reduced motion
 */
@Composable
fun HighFidelityKaraokePlayer(
    lrcText: String?,
    plainText: String?,
    playbackPositionMs: Long,
    isPlaying: Boolean,
    onSeekTo: (Long) -> Unit,
    onStartTapSync: (() -> Unit)? = null,
    fontScale: Float = 1.0f,
    isLandscape: Boolean = false,
    canSeek: Boolean = true,
    isReducedMotion: Boolean = false,
    romanizationMode: RomanizationDisplayMode = RomanizationDisplayMode.ORIGINAL_ONLY,
    readingResults: Map<String, ReadingResult> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val tokens = LirixThemeTokens.colors
    val lines = remember(lrcText) {
        if (!lrcText.isNullOrBlank()) parseLrcLinesStrict(lrcText) else emptyList()
    }

    if (lines.isEmpty()) {
        if (!plainText.isNullOrBlank()) {
            PlainLyricsReadingView(
                lyricsText = plainText,
                onStartTapSync = onStartTapSync,
                fontScale = fontScale,
                romanizationMode = romanizationMode,
                readingResults = readingResults,
                modifier = modifier
            )
        }
        return
    }

    val activeIndex = remember(lines, playbackPositionMs) {
        karaokeActiveLineIndex(lines.map { it.timestampMs }, playbackPositionMs)
    }

    val lazyListState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current

    // Auto-scroll anchor (~40% of viewport height)
    LaunchedEffect(activeIndex, isPlaying) {
        if (lines.isNotEmpty() && activeIndex in lines.indices) {
            if (isReducedMotion) {
                lazyListState.scrollToItem(index = activeIndex)
            } else {
                lazyListState.animateScrollToItem(
                    index = activeIndex,
                    scrollOffset = 0
                )
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // Golden ratio ~40% anchor
        // A tall wrapped row must be able to reach the viewport top and scroll fully past it.
        val topPadding = (maxHeight * 0.15f).coerceAtMost(48.dp)
        val bottomPadding = maxHeight.coerceAtLeast(48.dp)

        val baseFontSize = if (isLandscape) 28.sp else 24.sp
        val activeFontSize = (baseFontSize.value * fontScale).sp

        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(lines, key = { index, line -> karaokeOccurrenceKey(index, line.timestampMs) }) { index, line ->
                val distance = kotlin.math.abs(index - activeIndex)
                val isActive = index == activeIndex

                val lineAlpha by animateFloatAsState(
                    targetValue = when (distance) {
                        0 -> 1.0f
                        1 -> 0.55f
                        else -> 0.30f
                    },
                    animationSpec = if (isReducedMotion) tween(0) else tween(220, easing = FastOutSlowInEasing),
                    label = "alpha"
                )

                // Stable wrapping and height prevent active-row changes from moving the scroll anchor.
                val fontSize = activeFontSize

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(line.timestampMs, canSeek) {
                            detectTapGestures(
                                onLongPress = {
                                    if (canSeek) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onSeekTo(line.timestampMs)
                                    }
                                }
                            )
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 3dp left accent bar for active line
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(if (isActive) 28.dp else 0.dp)
                            .background(
                                color = if (isActive) tokens.accentPrimary else Color.Transparent,
                                shape = RoundedCornerShape(1.5.dp)
                            )
                    )

                    Spacer(modifier = Modifier.width(9.dp))

                    RomanizedKaraokeLine(
                        originalText = line.text,
                        reading = readingResults[line.text],
                        displayMode = romanizationMode,
                        fontFamily = LiterataFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = fontSize,
                        lineHeight = (fontSize.value * 1.35f).sp,
                        textColor = tokens.textPrimary,
                        alpha = lineAlpha,
                        rubyColor = tokens.accentPrimary.copy(alpha = 0.9f * lineAlpha),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * Plain lyrics reader with Literata font and sentence case formatting.
 *
 * Untimed lyrics (ROADMAP A3) get one calm header: the "without timing" badge and, when
 * [onStartTapSync] is available, a single prominent "Sync" button. Edit and Copy live in the
 * player's "⋮" menu. The header wraps instead of clipping at 200 % font scale on narrow phones.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlainLyricsReadingView(
    lyricsText: String,
    onStartTapSync: (() -> Unit)? = null,
    showUnsyncedBadge: Boolean = true,
    fontScale: Float = 1.0f,
    romanizationMode: RomanizationDisplayMode = RomanizationDisplayMode.ORIGINAL_ONLY,
    readingResults: Map<String, ReadingResult> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val tokens = LirixThemeTokens.colors

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        if (showUnsyncedBadge) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().testTag("player-untimed-header"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = tokens.surfaceElevated,
                    shape = RoundedCornerShape(tokens.pillCornerRadius),
                    border = BorderStroke(1.dp, tokens.borderSubtle),
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Text(
                        text = stringResource(R.string.lyrics_unsynced_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                if (onStartTapSync != null) {
                    val studioDescription = stringResource(R.string.player_open_sync_studio)
                    Button(
                        onClick = onStartTapSync,
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accentPrimary, contentColor = tokens.appBackground),
                        shape = RoundedCornerShape(tokens.pillCornerRadius),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .heightIn(min = 48.dp)
                            .testTag("player-sync-cta")
                            .semantics { contentDescription = studioDescription }
                    ) {
                        Text(stringResource(R.string.action_sync), textAlign = TextAlign.Center)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        val sanitizedLyrics = remember(lyricsText) { LrcSyncEngine.sanitizePlainText(lyricsText) }
        if (romanizationMode == RomanizationDisplayMode.ORIGINAL_ONLY) {
            Text(
                text = sanitizedLyrics.lines().joinToString("\n") { it.toSentenceCase() },
                fontFamily = LiterataFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = (18 * fontScale).sp,
                lineHeight = (26 * fontScale).sp,
                color = tokens.textPrimary,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sanitizedLyrics.lines().forEach { rawLine ->
                    RomanizedKaraokeLine(
                        originalText = rawLine,
                        reading = readingResults[rawLine],
                        displayMode = romanizationMode,
                        fontFamily = LiterataFontFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = (18 * fontScale).sp,
                        lineHeight = (26 * fontScale).sp,
                        textColor = tokens.textPrimary,
                        rubyColor = tokens.accentPrimary.copy(alpha = 0.85f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
