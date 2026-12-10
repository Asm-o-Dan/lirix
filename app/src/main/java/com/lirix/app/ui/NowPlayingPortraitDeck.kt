package com.lirix.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.AmDmChordParser
import com.lirix.app.feature.lyrics.LookupPhase
import com.lirix.app.feature.lyrics.romanization.ReadingResult
import com.lirix.app.feature.lyrics.romanization.RomanizationDisplayMode
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.automaticLookupAcceptedTrackField
import com.lirix.app.translations.AutomaticSongTranslations
import com.lirix.app.ui.components.AlbumArtImage
import com.lirix.app.ui.components.PlaybackClockContent
import com.lirix.app.ui.components.PlaybackUiClock
import com.lirix.app.ui.components.PlayerModeSelector
import com.lirix.app.ui.components.PlayerTransportRow
import com.lirix.app.ui.components.formatLyricsDelay
import com.lirix.app.ui.components.karaokeMediaSeekPosition
import com.lirix.app.ui.components.lyricsDelayMs
import com.lirix.app.ui.components.playbackSeekSemantics
import com.lirix.app.ui.theme.FontFeature
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * Portrait player deck (TASK-UI-MOB-02) extracted from [NowPlayingScreen].
 */
@Composable
internal fun NowPlayingPortraitDeck(
    currentTrack: TrackEntity,
    lyricsCache: LyricsCacheEntity?,
    sourceLabel: String,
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
    isReducedMotion: Boolean,
    transposeSemitones: Int,
    onTransposeChange: (Int) -> Unit,
    chordsScrollState: ScrollState,
    notesInputText: String,
    onNotesChange: (String) -> Unit,
    onSaveNotes: () -> Unit,
    onNotesFocusChange: (Boolean) -> Unit,
    automaticTranslations: AutomaticSongTranslations?,
    showTranslationSettings: Boolean,
    onDismissTranslationSettings: () -> Unit,
    romanizationDisplayMode: RomanizationDisplayMode,
    readingResults: Map<String, ReadingResult>,
    unsyncedBadge: Boolean,
    favoriteSaving: Boolean,
    onToggleFavorite: () -> Unit,
    onBack: () -> Unit,
    onTrackInfo: () -> Unit,
    onOpenCalibration: () -> Unit,
    onStartTapSync: () -> Unit,
    onOpenTeachMode: () -> Unit,
    onSeekMediaRaw: (Long) -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayback: () -> Unit,
    onNext: () -> Unit,
    onConnect: () -> Unit,
    onShare: () -> Unit,
    overflow: @Composable () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lirixColors = LirixThemeTokens.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. TopBar (48dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_to_library),
                    tint = lirixColors.textPrimary
                )
            }

            val headerText = if (isCompactPortrait || isFocusMode) {
                "${currentTrack.title} — ${displayArtist(currentTrack.artist, unknownArtistLabel)}"
            } else {
                stringResource(R.string.player_in_source, sourceLabel)
            }

            Text(
                text = headerText,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                ),
                color = lirixColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                overflow()
            }
        }

        // 2. Блок метаданных (64dp): скрывается при автосжатии (<700dp), в режиме «Фокус» или при редактировании заметок
        AnimatedVisibility(visible = !isCompactPortrait && !isFocusMode && !isHideControlsForNotes) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AlbumArtImage(
                    artUri = currentTrack.albumArtUri,
                    size = 48.dp,
                    shape = RoundedCornerShape(6.dp),
                    contentDescription = currentTrack.title
                )

                Spacer(modifier = Modifier.width(12.dp))

                val shownArtist = displayArtist(currentTrack.artist, unknownArtistLabel)
                val trackInfoName = stringResource(R.string.player_track_info_a11y, currentTrack.title, shownArtist)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.menu_track_info), onClick = onTrackInfo)
                        .semantics { contentDescription = trackInfoName }
                ) {
                    Text(
                        text = currentTrack.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = lirixColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val trackCache = lyricsCache?.takeIf { it.trackKey == currentTrack.trackKey }
                    val statusCache = trackCache?.takeUnless { it.provider == "note:user" }
                    val statusPlain = statusCache?.plainLyrics?.takeIf { it.isNotBlank() }
                        ?: automaticLookupAcceptedTrackField(currentTrack.plainLyrics, currentTrack, trackCache)
                    val statusLrc = statusCache?.syncedLyricsLrc?.takeIf { it.isNotBlank() }
                        ?: automaticLookupAcceptedTrackField(currentTrack.syncedLyrics, currentTrack, trackCache)
                    val hasTimedLines = remember(statusLrc) { statusLrc != null && parseLrcLinesStrict(statusLrc).isNotEmpty() }
                    val hasChords = remember(statusCache?.chordsAmDm, statusPlain) {
                        !statusCache?.chordsAmDm.isNullOrBlank() || !AmDmChordParser.detectAndFormatInlineChords(statusPlain.orEmpty()).isNullOrBlank()
                    }
                    val statusRes = playerHeaderStatus(
                        selectedMode, hasTimedLines, !statusPlain.isNullOrBlank(), hasChords,
                        unsyncedBadge
                    )
                    // One secondary line (ROADMAP A3): artist, album and content status together.
                    Text(
                        text = formatPlayerMetadataLine(shownArtist, currentTrack.album, statusRes?.let { stringResource(it) }),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = lirixColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleFavorite()
                    },
                    enabled = !favoriteSaving,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (currentTrack.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = stringResource(R.string.action_favorite),
                        tint = if (currentTrack.isFavorite) lirixColors.accentSecondary else lirixColors.textSecondary
                    )
                }
            }
        }

        // 3. Колонка лирики (Суфлёр) — Modifier.weight(1f)
        // Поддерживает Двойной тап (Double-Tap) для включения режима «Фокус»
        // и семантику TalkBack customAction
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
                .padding(horizontal = 16.dp)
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
                onNotesFocusChange = onNotesFocusChange,
                totalTrackDuration = totalTrackDuration,
                automaticTranslations = automaticTranslations,
                showTranslationSettings = showTranslationSettings,
                onDismissTranslationSettings = onDismissTranslationSettings,
                romanizationMode = romanizationDisplayMode,
                readingResults = readingResults
            )
        }

        // 4. Трекбар времени (48dp): скрывается в режиме «Фокус» и при редактировании заметок
        AnimatedVisibility(visible = !isFocusMode && !isHideControlsForNotes) {
            PlaybackClockContent(playbackClock) { playbackPositionMs ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatMs(karaokeMediaSeekPosition(playbackPositionMs, syncOffsetMs, totalTrackDuration)),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = FontFeature.tabularFigures()
                        ),
                        color = lirixColors.textSecondary
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    if (totalTrackDuration > 0L) {
                        val seekPositionMs = karaokeMediaSeekPosition(playbackPositionMs, syncOffsetMs, totalTrackDuration)
                        // One accessible seek control (TalkBack can adjust it), as in the landscape deck.
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .playbackSeekSemantics(seekPositionMs, totalTrackDuration, onSeekMediaRaw),
                            contentAlignment = Alignment.Center
                        ) {
                            Slider(
                                value = seekPositionMs.toFloat(),
                                onValueChange = { newPos -> onSeekMediaRaw(newPos.toLong()) },
                                valueRange = 0f..totalTrackDuration.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = lirixColors.accentPrimary,
                                    activeTrackColor = lirixColors.accentPrimary,
                                    inactiveTrackColor = lirixColors.borderSubtle
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clearAndSetSemantics {}
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(2.dp)
                                .background(lirixColors.borderSubtle)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = if (totalTrackDuration > 0L) formatMs(totalTrackDuration) else "--:--",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = FontFeature.tabularFigures()
                        ),
                        color = lirixColors.textMuted
                    )
                }
            }
        }

        // 5. Text size and timing live in "⋮ → Настроить текст". Only a non-zero lyrics delay
        //    stays visible here, as one compact pill that opens the same settings.
        AnimatedVisibility(
            visible = hasSyncedLyrics && syncOffsetMs != 0L &&
                (selectedMode == NowPlayingMode.KARAOKE || selectedMode == NowPlayingMode.LYRICS) &&
                !isFocusMode && !isHideControlsForNotes
        ) {
            val delayLabel = stringResource(R.string.timing_delay_value, formatLyricsDelay(lyricsDelayMs(syncOffsetMs)))
            val delayDescription = "${stringResource(R.string.menu_text_settings)}: $delayLabel"
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                TextButton(
                    onClick = onOpenCalibration,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("player-sync-offset-indicator")
                        .semantics { contentDescription = delayDescription }
                ) {
                    Text(
                        text = delayLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = FontFeature.tabularFigures()),
                        color = lirixColors.textSecondary
                    )
                }
            }
        }

        AnimatedVisibility(visible = !isHideControlsForNotes) {
            PlayerModeSelector(
                selected = selectedMode,
                onSelect = onSelectMode,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        // 7. Панель транспорта (56dp)
        AnimatedVisibility(visible = !isHideControlsForNotes) {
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
                onShare = onShare
            )
        }

        // 8. Нижний буфер (8dp)
        if (!isHideControlsForNotes) {
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
