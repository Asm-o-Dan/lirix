package com.lirix.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.AmDmChordParser
import com.lirix.app.feature.lyrics.KaraokeLineAnchor
import com.lirix.app.feature.lyrics.KaraokeLineAnchorResolver
import com.lirix.app.feature.lyrics.KaraokeTranslationAligner
import com.lirix.app.feature.lyrics.LookupPhase
import com.lirix.app.feature.lyrics.LrcSyncEngine
import kotlin.math.roundToInt
import com.lirix.app.feature.lyrics.romanization.ReadingResult
import com.lirix.app.feature.lyrics.romanization.RomanizationDisplayMode
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.automaticLookupAcceptedTrackField
import com.lirix.app.translations.AutomaticSongTranslations
import com.lirix.app.translations.SongTranslation
import com.lirix.app.translations.SongTranslationProviders
import com.lirix.app.translations.TranslationPanel
import com.lirix.app.translations.TranslationReadingStyle
import com.lirix.app.translations.TranslationRuntime
import com.lirix.app.translations.rememberQuietMachineTranslation
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.components.EmptyPlayerStateView
import com.lirix.app.ui.components.LookupRetryStatus
import com.lirix.app.ui.components.MatteEasing
import com.lirix.app.ui.components.PlaybackClockContent
import com.lirix.app.ui.components.PlaybackUiClock
import com.lirix.app.ui.components.PlayerEmptyStateType
import com.lirix.app.ui.components.RomanizedKaraokeLine
import com.lirix.app.ui.components.WordHighlightSettings
import com.lirix.app.ui.components.fadingEdges
import com.lirix.app.ui.components.karaokeActiveLineIndex
import com.lirix.app.ui.player.ChordsTabContent
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily
import com.lirix.app.ui.theme.toSentenceCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    notesDirty: Boolean = false,
    onNotesFocusChange: (Boolean) -> Unit = {},
    totalTrackDuration: Long = 0L,
    automaticTranslations: AutomaticSongTranslations? = null,
    showTranslationSettings: Boolean = false,
    onDismissTranslationSettings: () -> Unit = {},
    romanizationMode: RomanizationDisplayMode = RomanizationDisplayMode.ORIGINAL_ONLY,
    readingResults: Map<String, ReadingResult> = emptyMap(),
    onToggleFocusMode: (() -> Unit)? = null,
    /** Saved translation of this song in the reader's language; shown under the active karaoke line. */
    translation: SongTranslation? = null,
    /** 0 — original, 1 — translation, 2 — both; null leaves the choice to the text pane itself. */
    translationView: Int? = null,
    onTranslationViewChange: (Int) -> Unit = {},
    /** Leads from the karaoke of an untimed song to its words. */
    onOpenText: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null
) {
    val validCache = if (lyricsCache?.trackKey == currentTrack.trackKey) lyricsCache else null
    val effectivePlain = validCache?.plainLyrics?.takeUnless { validCache?.provider == "note:user" }?.takeIf { it.isNotBlank() }
        ?: automaticLookupAcceptedTrackField(currentTrack.plainLyrics, currentTrack, validCache)
    val effectiveSynced = validCache?.syncedLyricsLrc?.takeUnless { validCache?.provider == "note:user" }?.takeIf { it.isNotBlank() }
        ?: automaticLookupAcceptedTrackField(currentTrack.syncedLyrics, currentTrack, validCache)

    var previousMode by remember(currentTrack.trackKey) { mutableStateOf(selectedMode) }
    var karaokeAnchor by remember(currentTrack.trackKey) { mutableStateOf<KaraokeLineAnchor?>(null) }
    var anchorRequestId by remember(currentTrack.trackKey) { mutableIntStateOf(0) }

    LaunchedEffect(selectedMode, currentTrack.trackKey) {
        val fromMode = previousMode
        previousMode = selectedMode
        when {
            fromMode == NowPlayingMode.KARAOKE &&
                (selectedMode == NowPlayingMode.LYRICS || selectedMode == NowPlayingMode.CHORDS) -> {
                val lrcLines = effectiveSynced?.takeIf { it.isNotBlank() }
                    ?.let(::parseLrcLinesStrict)
                    .orEmpty()
                if (lrcLines.isNotEmpty()) {
                    val activeIdx = karaokeActiveLineIndex(
                        times = lrcLines.map { it.timestampMs },
                        positionMs = playbackClock.positionMs()
                    )
                    KaraokeLineAnchor.fromLines(
                        lines = lrcLines.map { it.text },
                        activeIndex = activeIdx,
                        requestId = ++anchorRequestId
                    )?.let { karaokeAnchor = it }
                }
            }
            selectedMode == NowPlayingMode.KARAOKE -> {
                karaokeAnchor = null
            }
        }
    }

    val paneShift = with(LocalDensity.current) { 8.dp.roundToPx() }
    AnimatedContent(
        targetState = selectedMode,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            if (isReducedMotion) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(180)) + slideInVertically(tween(220, easing = MatteEasing)) { paneShift })
                .togetherWith(fadeOut(tween(110)))
                .using(null)
        },
        label = "PlayerReadingMode"
    ) { presentedMode ->
        if (presentedMode == NowPlayingMode.NOTES) {
            NotesPane(
                text = notesText,
                onTextChange = onNotesChange,
                dirty = notesDirty,
                onSave = onSaveNotes,
                onFocusChange = onNotesFocusChange,
                fontScale = fontScale
            )
            return@AnimatedContent
        }

        if (isLoadingLyrics && presentedMode != NowPlayingMode.CHORDS) {
            EmptyPlayerStateView(
                stateType = PlayerEmptyStateType.SEARCHING_LYRICS,
                trackTitle = currentTrack.title,
                trackArtist = currentTrack.artist,
                modifier = Modifier.fillMaxSize()
            )
            return@AnimatedContent
        }

        when (presentedMode) {
            NowPlayingMode.KARAOKE -> {
                val hasLrc = !effectiveSynced.isNullOrBlank()
                val hasPlain = !effectivePlain.isNullOrBlank()

                if (hasLrc) {
                    val timestamps = remember(effectiveSynced) {
                        parseLrcLinesStrict(effectiveSynced.orEmpty()).map { it.timestampMs }
                    }
                    val machine = automaticTranslations?.let { automatic ->
                        rememberQuietMachineTranslation(
                            TranslationRuntime.get(LocalContext.current), automatic, currentTrack.trackKey, currentTrack.title, currentTrack.artist,
                            original = effectivePlain ?: remember(effectiveSynced) { parseLrcLinesStrict(effectiveSynced.orEmpty()).joinToString("\n") { it.text } },
                            hasHumanDocument = translation != null, visible = translationView != 0
                        )
                    }
                    val shownTranslation = (translation ?: machine?.document).takeIf { translationView != 0 }
                    val translations = rememberKaraokeTranslations(effectiveSynced.orEmpty(), shownTranslation)
                    val context = LocalContext.current
                    val highlightWords by remember(context) { WordHighlightSettings.of(context) }.enabled.collectAsState()
                    val livePosition = remember(playbackClock) { { playbackClock.positionMs() } }
                    Column(Modifier.fillMaxSize()) {
                        if (onOpenText != null && machine?.needsReader == true) TextButton(onClick = onOpenText, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(LirixStrings.message("Чтобы перевести песню, Lirix нужно ваше решение"))
                        }
                        Box(Modifier.weight(1f)) {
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
                                    onDoubleTap = onToggleFocusMode,
                                    translations = translations,
                                    wordPositionMs = livePosition.takeIf { highlightWords },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                } else if (hasPlain && onOpenText != null) {
                    EmptyPlayerStateView(
                        stateType = PlayerEmptyStateType.NO_TIMINGS,
                        onOpenText = onOpenText,
                        onStartTapSync = onStartTapSync,
                        modifier = Modifier.fillMaxSize()
                    )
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
                        onOpenLibrary = onOpenLibrary,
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
                        onOpenLibrary = onOpenLibrary,
                        modifier = Modifier.fillMaxSize()
                    )
                    return@AnimatedContent
                }
                val context = LocalContext.current
                val database = remember(context) { AppDatabase.getInstance(context) }
                val provider = remember { SongTranslationProviders() }
                val machineFallback = remember(context) { TranslationRuntime.get(context) }
                Column(Modifier.fillMaxSize().fadingEdges(bottom = 0.08f)) {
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
                        viewMode = translationView,
                        onViewModeChange = onTranslationViewChange,
                        readingStyle = TranslationReadingStyle(LiterataFontFamily, GolosTextFontFamily, fontScale),
                        settingsExpanded = showTranslationSettings,
                        onDismissSettings = onDismissTranslationSettings,
                        machineFallback = machineFallback,
                        machineAttribution = { TranslationRuntime.Attribution(it) },
                        originalLineContent = if (romanizationMode == RomanizationDisplayMode.ORIGINAL_ONLY) null else { raw ->
                            RomanizedKaraokeLine(
                                raw,
                                romanizationMode,
                                reading = readingResults[raw],
                                fontFamily = LiterataFontFamily,
                                fontSize = (19 * fontScale).sp
                            )
                        },
                        scrollAnchor = karaokeAnchor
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
                        scrollAnchor = karaokeAnchor,
                        fontScale = fontScale,
                        lyricFontFamily = LiterataFontFamily,
                        showTranspose = false,
                        horizontalPadding = 0.dp,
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
                                scrollAnchor = karaokeAnchor,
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
                                onOpenLibrary = onOpenLibrary,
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
    scrollAnchor: KaraokeLineAnchor? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LirixThemeTokens.colors
    val scrollState = rememberScrollState()
    var containerRootY by remember { mutableFloatStateOf(Float.NaN) }
    var containerHeightPx by remember { mutableIntStateOf(0) }
    var anchorTargetContentY by remember(scrollAnchor?.requestId, lyricsText) { mutableStateOf<Float?>(null) }
    var lastAppliedAnchorId by remember(lyricsText) { mutableIntStateOf(-1) }

    LaunchedEffect(scrollAnchor, anchorTargetContentY, scrollState.maxValue, containerHeightPx) {
        val anchor = scrollAnchor ?: return@LaunchedEffect
        val targetY = anchorTargetContentY ?: return@LaunchedEffect
        if (anchor.requestId == lastAppliedAnchorId) return@LaunchedEffect
        if (targetY > containerHeightPx && scrollState.maxValue == 0) return@LaunchedEffect
        val desiredScrollPx = (targetY - containerHeightPx * 0.2f)
            .roundToInt()
            .coerceIn(0, scrollState.maxValue)
        lastAppliedAnchorId = anchor.requestId
        scrollState.animateScrollTo(desiredScrollPx)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords -> containerRootY = coords.positionInRoot().y }
            .onSizeChanged { containerHeightPx = it.height }
            .verticalScroll(scrollState)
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
        val sanitizedLines = remember(sanitizedLyrics) { sanitizedLyrics.lines() }
        val targetLineIdx = remember(scrollAnchor, sanitizedLines) {
            scrollAnchor?.let { KaraokeLineAnchorResolver.resolveLineIndex(it, sanitizedLines) }
        }
        if (romanizationMode == RomanizationDisplayMode.ORIGINAL_ONLY) {
            val formattedText = remember(sanitizedLines) {
                sanitizedLines.joinToString("\n") { it.toSentenceCase() }
            }
            var textRootY by remember(formattedText) { mutableFloatStateOf(Float.NaN) }
            var textLayout by remember(formattedText) { mutableStateOf<TextLayoutResult?>(null) }
            LaunchedEffect(targetLineIdx, textLayout, textRootY, containerRootY) {
                val idx = targetLineIdx ?: return@LaunchedEffect
                val layout = textLayout ?: return@LaunchedEffect
                if (textRootY.isNaN() || containerRootY.isNaN()) return@LaunchedEffect
                val charOffset = KaraokeLineAnchorResolver.lineStartCharOffset(formattedText, idx)
                    .coerceIn(0, formattedText.length)
                val visualLine = layout.getLineForOffset(charOffset)
                    .coerceIn(0, (layout.lineCount - 1).coerceAtLeast(0))
                anchorTargetContentY = (textRootY - containerRootY) + scrollState.value + layout.getLineTop(visualLine)
            }
            Text(
                text = formattedText,
                fontFamily = LiterataFontFamily,
                fontWeight = FontWeight.Normal,
                fontSize = (18 * fontScale).sp,
                lineHeight = (26 * fontScale).sp,
                color = tokens.textPrimary,
                onTextLayout = { textLayout = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords -> textRootY = coords.positionInRoot().y }
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sanitizedLines.forEachIndexed { idx, rawLine ->
                    val lineModifier = if (idx == targetLineIdx) {
                        Modifier.onGloballyPositioned { coords ->
                            if (!containerRootY.isNaN()) {
                                anchorTargetContentY = (coords.positionInRoot().y - containerRootY) + scrollState.value
                            }
                        }
                    } else Modifier
                    Box(lineModifier) {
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
}

/**
 * The saved translation spread over the karaoke lines, computed off the main thread. The result is
 * kept together with the lyrics it was made for, so it is never shown under another song's lines.
 */
@Composable
private fun rememberKaraokeTranslations(lrc: String, translation: SongTranslation?): List<String?> {
    val aligned by produceState<Pair<String, List<String?>>?>(null, lrc, translation) {
        value = if (translation == null) null else withContext(Dispatchers.Default) {
            lrc to KaraokeTranslationAligner.align(parseLrcLinesStrict(lrc).map { it.text }, translation)
        }
    }
    return aligned?.takeIf { it.first == lrc }?.second.orEmpty()
}
