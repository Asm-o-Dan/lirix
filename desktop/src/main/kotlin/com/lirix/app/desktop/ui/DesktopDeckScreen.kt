package com.lirix.app.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import com.lirix.app.desktop.ui.components.DesktopLyricsMode
import com.lirix.app.desktop.ui.components.DesktopLyricsContent
import com.lirix.app.desktop.ui.components.DesktopKaraokeUnavailable
import com.lirix.app.desktop.ui.components.desktopPlainLyrics
import com.lirix.app.desktop.ui.components.desktopPlaybackPositions
import com.lirix.app.desktop.ui.components.desktopLyricSeekPosition
import com.lirix.app.desktop.ui.components.resolveDesktopLyricsContent
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.connect.security.TrustedDevice
import com.lirix.app.connect.security.TrustedDeviceStore
import com.lirix.app.desktop.ingress.AudioLevels
import com.lirix.app.desktop.lyrics.DesktopLyricsState
import com.lirix.app.desktop.ui.components.AnalogVuMeter
import com.lirix.app.desktop.ui.components.DesktopConnectDialog
import com.lirix.app.desktop.ui.components.DesktopSyncOffsetStore
import com.lirix.app.desktop.ui.components.DesktopTeleprompterView
import com.lirix.app.desktop.ui.components.DesktopTopBar
import com.lirix.app.desktop.ui.components.DesktopTransportBar
import com.lirix.app.desktop.ui.components.activeDesktopLyricIndex
import com.lirix.app.feature.lyrics.KaraokeLineAnchor
import com.lirix.app.feature.lyrics.KaraokeLineAnchorResolver
import com.lirix.app.ingestion.LivePlaybackSnapshot
import com.lirix.app.platform.MediaIngressProvider
import com.lirix.app.ui.player.ChordsTabContent
import com.lirix.app.ui.components.ThemeSelectionDialog
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LocalLirixTypography
import com.lirix.app.ui.i18n.LirixStrings
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import java.io.File
import kotlin.math.roundToInt

/**
 * Lirix Studio Deck 2.0 (The Teleprompter Deck).
 *
 * Spec: TASK-UI-PROMPTER-FIX-01
 * Anti-Slop: Zero fake spinning vinyls, bookish typography (Literata + Golos),
 * Compact track header, full-width reader, persistent transport, honest IDLE state.
 */
@Composable
fun DesktopDeckScreen(
    playback: LivePlaybackSnapshot?,
    ingressProvider: MediaIngressProvider,
    selectedTheme: AppThemeType,
    onThemeSelected: (AppThemeType) -> Unit,
    lyricsState: DesktopLyricsState = DesktopLyricsState(),
    isHudVisible: Boolean = false,
    onToggleHud: () -> Unit = {},
    isCompactMode: Boolean = false,
    onToggleCompactMode: () -> Unit = {},
    audioLevels: AudioLevels? = null,
    modifier: Modifier = Modifier,
    connectRequestVersion: Int = 0,
    onOpenTapSync: () -> Unit = {},
    canTapSync: Boolean = false,
    textContent: (@Composable (KaraokeLineAnchor?) -> Unit)? = null,
    showTransport: Boolean = true
) {
    val colors = LirixThemeTokens.colors
    val typography = LocalLirixTypography.current
    var selectedRightTab by remember { mutableStateOf(DesktopLyricsMode.KARAOKE) }
    var showThemeSelector by remember { mutableStateOf(false) }

    // Safely load local album thumbnail bitmap if available from bridge
    val albumArtBitmap = remember(playback?.albumArtUri) {
        playback?.albumArtUri?.let { path ->
            try {
                val file = File(path)
                if (file.exists() && file.isFile && file.length() > 0) {
                    file.inputStream().buffered().use { androidx.compose.ui.res.loadImageBitmap(it) }
                } else null
            } catch (_: Exception) {
                null
            }
        }
    }

    var currentPositionMs by remember(playback) { mutableLongStateOf(playback?.currentPositionMs() ?: 0L) }
    LaunchedEffect(playback) { desktopPlaybackPositions(playback).collect { currentPositionMs = it } }
    val durationMs = playback?.durationMs ?: 0L
    val syncOffsetMs by DesktopSyncOffsetStore.offsetMs.collectAsState()
    val effectiveLyricsPositionMs = currentPositionMs - syncOffsetMs

    val trackIdentity = "${playback?.artist.orEmpty()}||${playback?.title.orEmpty()}"
    var previousRightTab by remember(trackIdentity) { mutableStateOf(selectedRightTab) }
    var karaokeAnchor by remember(trackIdentity) { mutableStateOf<KaraokeLineAnchor?>(null) }
    var anchorRequestId by remember(trackIdentity) { mutableIntStateOf(0) }

    LaunchedEffect(selectedRightTab, trackIdentity) {
        val fromTab = previousRightTab
        previousRightTab = selectedRightTab
        when {
            fromTab == DesktopLyricsMode.KARAOKE &&
                (selectedRightTab == DesktopLyricsMode.TEXT || selectedRightTab == DesktopLyricsMode.CHORDS) -> {
                if (lyricsState.lrcLines.isNotEmpty()) {
                    val activeIdx = activeDesktopLyricIndex(lyricsState.lrcLines, effectiveLyricsPositionMs)
                    KaraokeLineAnchor.fromLines(
                        lines = lyricsState.lrcLines.map { it.text },
                        activeIndex = activeIdx,
                        requestId = ++anchorRequestId
                    )?.let { karaokeAnchor = it }
                }
            }
            selectedRightTab == DesktopLyricsMode.KARAOKE -> {
                karaokeAnchor = null
            }
        }
    }

    var isConnectDialogOpen by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(connectRequestVersion) {
        if (connectRequestVersion > 0) isConnectDialogOpen = true
    }
    var activeConnectDevice by remember { mutableStateOf<TrustedDevice?>(null) }
    val trustedStore = remember { com.lirix.app.desktop.cast.DesktopConnectServer.getInstance().trustedStore }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    event.isCtrlPressed && event.isShiftPressed && event.key == Key.D) {
                    isConnectDialogOpen = !isConnectDialogOpen
                    true
                } else false
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.appBackground)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ==========================================
            // TOP CONTROL BAR: Brand, Source, Modes, Theme Toggle
            // ==========================================
            DesktopTopBar(
                sourceApp = playback?.packageName,
                isPlaying = playback?.isPlaying == true,
                lyricsSource = null,
                isHudVisible = isHudVisible,
                onToggleHud = onToggleHud,
                isCompactMode = isCompactMode,
                onToggleCompactMode = onToggleCompactMode,
                selectedTheme = selectedTheme,
                onToggleTheme = { showThemeSelector = true },
                hasActiveConnectDevice = activeConnectDevice != null,
                activeConnectDeviceName = activeConnectDevice?.deviceName,
                onOpenConnect = { isConnectDialogOpen = true }
            )

        // Compact track header leaves the reading area the full available width.
        Surface(color = colors.surfaceCard, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (albumArtBitmap != null) Image(albumArtBitmap, LirixStrings.current.coverArtDesc, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                else Icon(Icons.Filled.MusicNote, LirixStrings.current.coverArtMissing, tint = colors.textMuted, modifier = Modifier.size(40.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(playback?.title?.ifBlank { LirixStrings.current.untitledTrack } ?: LirixStrings.current.noTrackPlaying,
                        style = typography.trackTitle, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(playback?.artist.orEmpty().ifBlank { LirixStrings.current.noTrackHint },
                        style = typography.trackArtistAlbum, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
            // ==========================================
            // Lyrics modes
            // ==========================================
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceCard,
                border = BorderStroke(1.dp, colors.borderSubtle)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    // Keep static text and synchronized karaoke explicit.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceElevated)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            DesktopLyricsMode.TEXT to LirixStrings.current.modeText,
                            DesktopLyricsMode.KARAOKE to LirixStrings.current.modeKaraoke,
                            DesktopLyricsMode.CHORDS to LirixStrings.current.modeChords,
                            DesktopLyricsMode.ABOUT to LirixStrings.current.aboutTrack
                        ).forEach { (mode, label) ->
                            DeckTabButton(label = label, isSelected = selectedRightTab == mode,
                                onClick = { selectedRightTab = mode }, modifier = Modifier.weight(1f))
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Tab Content
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        when (selectedRightTab) {
                            DesktopLyricsMode.TEXT, DesktopLyricsMode.KARAOKE -> {
                                if (selectedRightTab == DesktopLyricsMode.TEXT && textContent != null) textContent(karaokeAnchor) else when (val content = resolveDesktopLyricsContent(selectedRightTab, playback != null, lyricsState)) {
                                    DesktopLyricsContent.TEXT -> if (textContent != null) textContent(karaokeAnchor) else SelectionContainer {
                                        val plainText = desktopPlainLyrics(lyricsState)
                                        val plainScrollState = rememberScrollState()
                                        var plainLayout by remember(plainText) { mutableStateOf<TextLayoutResult?>(null) }
                                        var plainViewportHeightPx by remember { mutableIntStateOf(0) }
                                        var lastAppliedId by remember(plainText) { mutableIntStateOf(-1) }
                                        LaunchedEffect(karaokeAnchor, plainLayout, plainScrollState.maxValue, plainViewportHeightPx) {
                                            val anchor = karaokeAnchor ?: return@LaunchedEffect
                                            val layout = plainLayout ?: return@LaunchedEffect
                                            if (anchor.requestId == lastAppliedId) return@LaunchedEffect
                                            if (layout.size.height > plainViewportHeightPx && plainScrollState.maxValue == 0) return@LaunchedEffect
                                            val targetIdx = KaraokeLineAnchorResolver.resolveLineIndex(anchor, plainText.lines()) ?: return@LaunchedEffect
                                            val charOffset = KaraokeLineAnchorResolver.lineStartCharOffset(plainText, targetIdx)
                                                .coerceIn(0, plainText.length)
                                            val visualLine = layout.getLineForOffset(charOffset)
                                                .coerceIn(0, (layout.lineCount - 1).coerceAtLeast(0))
                                            val targetPx = (layout.getLineTop(visualLine) - plainViewportHeightPx * 0.2f)
                                                .roundToInt()
                                                .coerceIn(0, plainScrollState.maxValue)
                                            lastAppliedId = anchor.requestId
                                            plainScrollState.animateScrollTo(targetPx)
                                        }
                                        Text(plainText, color = colors.textPrimary,
                                            style = typography.lyricsNear,
                                            onTextLayout = { plainLayout = it },
                                            modifier = Modifier.fillMaxSize()
                                                .onSizeChanged { plainViewportHeightPx = it.height }
                                                .verticalScroll(plainScrollState)
                                                .padding(16.dp))
                                    }
                                    DesktopLyricsContent.KARAOKE -> DesktopTeleprompterView(
                                        lines = lyricsState.lrcLines,
                                        currentPositionMs = effectiveLyricsPositionMs,
                                        onSeekRequested = { timestamp -> ingressProvider.seekTo(desktopLyricSeekPosition(timestamp, syncOffsetMs, durationMs)) },
                                        accentColor = colors.accentPrimary, isDark = colors.isDark,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    DesktopLyricsContent.UNSYNCED -> {
                                        val plain = desktopPlainLyrics(lyricsState)
                                        if (plain.isNotBlank()) {
                                            Column(modifier = Modifier.fillMaxSize()) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Surface(
                                                        color = colors.surfaceElevated,
                                                        shape = RoundedCornerShape(8.dp),
                                                        border = BorderStroke(1.dp, colors.borderSubtle)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(6.dp)
                                                                    .clip(CircleShape)
                                                                    .background(colors.accentSecondary)
                                                            )
                                                            Text(
                                                                text = com.lirix.app.ui.i18n.LirixStrings.message("Текст без караоке-таймингов"),
                                                                style = typography.timecodeAndBadges,
                                                                color = colors.textSecondary
                                                            )
                                                        }
                                                    }
                                                    if (canTapSync) {
                                                        TextButton(
                                                            onClick = onOpenTapSync,
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                                        ) {
                                                            Text(
                                                                com.lirix.app.ui.i18n.LirixStrings.message("Синхронизировать (Tap-to-Sync)"),
                                                                style = typography.timecodeAndBadges,
                                                                color = colors.accentPrimary
                                                            )
                                                        }
                                                    }
                                                }
                                                SelectionContainer {
                                                    Text(
                                                        text = plain,
                                                        color = colors.textPrimary,
                                                        style = typography.lyricsNear,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .verticalScroll(rememberScrollState())
                                                            .padding(horizontal = 16.dp, vertical = 8.dp)
                                                    )
                                                }
                                            }
                                        } else {
                                            DesktopKaraokeUnavailable(
                                                content = content,
                                                canTapSync = canTapSync,
                                                onOpenTapSync = onOpenTapSync,
                                                onShowText = { selectedRightTab = DesktopLyricsMode.CHORDS }
                                            )
                                        }
                                    }
                                    else -> DesktopKaraokeUnavailable(content, canTapSync, onOpenTapSync,
                                        onShowText = { selectedRightTab = DesktopLyricsMode.TEXT })
                                }
                            }
                            DesktopLyricsMode.CHORDS -> {
                                when {
                                    lyricsState.isLoading -> {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(28.dp),
                                                    color = colors.accentPrimary,
                                                    strokeWidth = 2.5.dp
                                                )
                                                Text(
                                                    text = com.lirix.app.ui.i18n.LirixStrings.message("Поиск аккордов..."),
                                                    style = typography.trackTitle.copy(fontSize = 15.sp),
                                                    color = colors.textPrimary
                                                )
                                            }
                                        }
                                    }
                                    playback == null -> {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = com.lirix.app.ui.i18n.LirixStrings.message("Запустите трек для просмотра аккордов"),
                                                style = typography.timecodeAndBadges,
                                                color = colors.textMuted
                                            )
                                        }
                                    }
                                    lyricsState.chords.isNullOrBlank() -> {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = com.lirix.app.ui.i18n.LirixStrings.message("Аккорды не найдены"),
                                                    style = typography.lyricsNear.copy(fontSize = 18.sp),
                                                    color = colors.textSecondary
                                                )
                                                Text(
                                                    text = com.lirix.app.ui.i18n.LirixStrings.message("В базах AmDm и MyChords нет гармонии для этого трека"),
                                                    style = typography.timecodeAndBadges,
                                                    color = colors.textMuted
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        ChordsTabContent(
                                            chordsText = lyricsState.chords,
                                            durationMs = durationMs,
                                            scrollAnchor = karaokeAnchor,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                            }
                            else -> {
                                TrackSpecsPanel(
                                    playback = playback,
                                    lyricsState = lyricsState
                                )
                            }
                        }
                    }
                }
            }
            if (showTransport) DesktopPersistentPlayer(playback, ingressProvider, audioLevels)
        }

        // ==========================================
        // Lirix Connect Popover / Modal Dialog (§5.2, §5.3, TASK-CON-UI-08)
        // ==========================================
        if (showThemeSelector) ThemeSelectionDialog(selectedTheme, onThemeSelected) { showThemeSelector = false }
        if (isConnectDialogOpen) {
            DesktopConnectDialog(
                onDismissRequest = { isConnectDialogOpen = false },
                trustedStore = trustedStore,
                activeConnectedDevice = activeConnectDevice,
                onDeviceSelectedForHandoff = { device ->
                    activeConnectDevice = device
                    isConnectDialogOpen = false
                }
            )
        }
    }
}

@Composable
private fun TrackSpecsPanel(
    playback: LivePlaybackSnapshot?,
    lyricsState: DesktopLyricsState
) {
    val colors = LirixThemeTokens.colors
    val typography = LocalLirixTypography.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = com.lirix.app.ui.i18n.LirixStrings.message("Параметры аудиосессии"),
            style = typography.trackTitle.copy(fontSize = 13.sp),
            color = colors.textMuted
        )

        Surface(
            color = colors.surfaceElevated,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, colors.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SpecRow(label = com.lirix.app.ui.i18n.LirixStrings.message("Источник аудио"), value = playback?.packageName ?: "idle.session")
                SpecRow(label = com.lirix.app.ui.i18n.LirixStrings.message("Текст"), value = when {
                    lyricsState.isLoading -> com.lirix.app.ui.i18n.LirixStrings.message("Поиск")
                    lyricsState.errorMessage != null -> com.lirix.app.ui.i18n.LirixStrings.message("Ошибка получения")
                    lyricsState.hasLyrics -> com.lirix.app.ui.i18n.LirixStrings.message("Доступен")
                    else -> com.lirix.app.ui.i18n.LirixStrings.message("Не найден")
                })
                SpecRow(label = com.lirix.app.ui.i18n.LirixStrings.message("Синхронизированных строк"), value = "${lyricsState.lrcLines.size} LRC tags")
                SpecRow(label = com.lirix.app.ui.i18n.LirixStrings.message("Длительность"), value = formatTimeLabel(playback?.durationMs ?: 0L))
            }
        }
    }
}

@Composable
private fun SpecRow(label: String, value: String) {
    val colors = LirixThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 12.sp, color = colors.textSecondary)
        Text(text = value, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = colors.textPrimary)
    }
}

private fun formatTimeLabel(ms: Long): String {
    val s = (ms / 1000) % 60
    val m = (ms / (1000 * 60)) % 60
    return "%02d:%02d".format(m, s)
}

@Composable
private fun DeckTabButton(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val typography = LocalLirixTypography.current

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) colors.surfaceCard else Color.Transparent)
            .border(
                width = if (isSelected) 1.dp else 0.dp,
                color = if (isSelected) colors.borderSubtle else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = typography.trackTitle.copy(fontSize = 13.sp),
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isSelected) colors.textPrimary else colors.textMuted
        )
    }
}
