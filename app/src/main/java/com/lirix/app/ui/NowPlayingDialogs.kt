package com.lirix.app.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.lirix.app.R
import com.lirix.app.connect.AndroidConnectManager
import com.lirix.app.feature.lrchub.CommunityLrcRejector
import com.lirix.app.feature.lrchub.CommunityLrcTarget
import com.lirix.app.feature.lrchub.LrcHubActions
import com.lirix.app.feature.lyrics.LookupNetworkMonitor
import com.lirix.app.feature.lyrics.romanization.RomanizationDisplayMode
import com.lirix.app.feature.lyrics.romanization.RomanizationLanguage
import com.lirix.app.lrchub.LrcHubError
import com.lirix.app.lrchub.LrcHubResult
import com.lirix.app.feature.metadata.TrackMetadataSettings
import com.lirix.app.service.FloatingLyricsService
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.TrackMetadataEntity
import com.lirix.app.ui.components.EditLyricsDialog
import com.lirix.app.ui.components.KaraokeStudioDialog
import com.lirix.app.ui.components.LrcHubReportDialog
import com.lirix.app.ui.components.OverlayPermissionDialog
import com.lirix.app.ui.components.PlaybackUiClock
import com.lirix.app.ui.components.RomanizationModeDialog
import com.lirix.app.ui.components.TapSyncEditingTarget
import com.lirix.app.ui.components.TimingCalibrationDialog
import com.lirix.app.ui.components.TrackInfoDialog
import com.lirix.app.ui.components.WordHighlightSettings
import com.lirix.app.ui.components.rememberTrackInfoArtwork
import com.lirix.app.ui.components.saveTapSyncLyrics
import com.lirix.app.ui.components.shouldDisplayTapSyncSave
import com.lirix.app.ui.connect.DeviceConnectBottomSheet
import com.lirix.app.ui.settings.lrcHubErrorText
import com.lirix.app.ui.share.QuotableLyrics
import com.lirix.app.ui.share.SongShareDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Modal dialogs and bottom sheets hosted by [NowPlayingScreen].
 */
@Composable
internal fun NowPlayingDialogs(
    db: AppDatabase,
    snackbarHostState: SnackbarHostState,
    currentTrack: TrackEntity?,
    displayedTrackKey: String?,
    lyricsCache: LyricsCacheEntity?,
    onLyricsCacheUpdated: (LyricsCacheEntity) -> Unit,
    onSelectKaraokeMode: () -> Unit,
    infoTrack: TrackEntity?,
    onDismissInfo: () -> Unit,
    translationLanguage: String,
    showOverlayPermissionDialog: Boolean,
    onDismissOverlayPermission: () -> Unit,
    showCalibrationDialog: Boolean,
    onDismissCalibration: () -> Unit,
    syncOffsetMs: Long,
    onSyncOffsetChange: (Long) -> Unit,
    onResetSyncOffset: () -> Unit,
    textScaleFactor: Float,
    onTextScaleChange: (Float) -> Unit,
    hasSyncedLyrics: Boolean,
    tapSyncTarget: TapSyncEditingTarget?,
    onTapSyncTargetChange: (TapSyncEditingTarget?) -> Unit,
    lrcHubOrigin: String?,
    lrcHubActions: LrcHubActions,
    lrcHubReportTarget: CommunityLrcTarget?,
    onDismissLrcHubReport: () -> Unit,
    onLrcHubBusyChange: (Boolean) -> Unit,
    editLyricsTarget: EditLyricsTarget?,
    onDismissEditLyrics: () -> Unit,
    showShareDialog: Boolean,
    shareQuoteFirst: Boolean,
    trackDurationMs: Long,
    onDismissShare: () -> Unit,
    playbackClock: PlaybackUiClock,
    showConnectBottomSheet: Boolean,
    onDismissConnect: () -> Unit,
    connectManager: AndroidConnectManager,
    showRomanizationDialog: Boolean,
    onDismissRomanization: () -> Unit,
    romanizationDisplayMode: RomanizationDisplayMode,
    onRomanizationModeSelected: (RomanizationDisplayMode) -> Unit,
    lyricsReadingLanguage: RomanizationLanguage,
    onLyricsReadingLanguageSelected: (RomanizationLanguage) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    infoTrack?.let { track ->
        TrackInfoDialog(
            track,
            db.lyricsDao(),
            db.songTranslationDao(),
            language = translationLanguage,
            metadata = remember(track.trackKey) { db.trackMetadataDao().observe(track.trackKey) },
            metadataEnabled = TrackMetadataSettings.of(context).enabled.collectAsState().value,
            artwork = rememberTrackInfoArtwork(track.albumArtUri),
            onSaveManualGenre = { raw ->
                val boundKey = track.trackKey
                scope.launch(Dispatchers.IO) {
                    val dao = db.trackMetadataDao()
                    val updated = TrackMetadataEntity.applyManualGenre(
                        dao.get(boundKey),
                        boundKey,
                        raw,
                        System.currentTimeMillis()
                    )
                    if (updated == null) dao.deleteByKey(boundKey) else dao.save(updated)
                }
            },
            onDismiss = onDismissInfo
        )
    }

    if (showOverlayPermissionDialog) {
        OverlayPermissionDialog(
            onDismissRequest = onDismissOverlayPermission,
            onOpenSettings = {
                onDismissOverlayPermission()
                FloatingLyricsService.requestPermission(context)
            }
        )
    }

    if (showCalibrationDialog && currentTrack != null) {
        val highlight = remember(context) { WordHighlightSettings.of(context) }
        val highlightWords by highlight.enabled.collectAsState()
        val syncedLyrics = lyricsCache?.takeIf { it.trackKey == currentTrack.trackKey }?.syncedLyricsLrc ?: currentTrack.syncedLyrics
        val hasWords = remember(syncedLyrics) { syncedLyrics != null && parseLrcLinesStrict(syncedLyrics).any { it.words.isNotEmpty() } }
        TimingCalibrationDialog(
            currentOffsetMs = syncOffsetMs,
            onOffsetChange = onSyncOffsetChange,
            onResetOffset = onResetSyncOffset,
            onDismissRequest = onDismissCalibration,
            textScale = textScaleFactor,
            onTextScaleChange = onTextScaleChange,
            showTiming = hasSyncedLyrics,
            wordHighlight = highlightWords.takeIf { hasWords && hasSyncedLyrics },
            onWordHighlightChange = highlight::setEnabled
        )
    }

    tapSyncTarget?.let { target ->
        KaraokeStudioDialog(
            trackTitle = target.title,
            artist = target.artist,
            initialPlainText = target.plainLyrics,
            initialLrc = target.initialLrc,
            trackKey = target.trackKey,
            sourcePackage = target.track.sourcePackage,
            onDismissRequest = { onTapSyncTargetChange(null) },
            onSaveLrc = { generatedLrc, generatedPlain ->
                val saved = saveTapSyncLyrics(db, target, generatedLrc, generatedPlain)
                if (shouldDisplayTapSyncSave(target, displayedTrackKey)) {
                    onLyricsCacheUpdated(saved)
                    onSelectKaraokeMode()
                }
                onTapSyncTargetChange(target.copy(plainLyrics = generatedPlain, initialLrc = generatedLrc))
                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.snackbar_karaoke_synced)) }
            },
            // Bound to the track the Studio was opened for, not to whatever plays when "Publish" is tapped.
            onPublishLrc = lrcHubOrigin?.let { { lrc, durationMs -> lrcHubActions.publish(target.artist, target.title, durationMs, lrc) } },
            publishServer = lrcHubOrigin?.removePrefix("https://").orEmpty()
        )
    }

    lrcHubReportTarget?.let { target ->
        LrcHubReportDialog(
            onDismiss = onDismissLrcHubReport,
            onReport = { reason ->
                onDismissLrcHubReport()
                onLrcHubBusyChange(true)
                scope.launch {
                    try {
                        val result = try {
                            lrcHubActions.report(target.entryId, reason)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            LrcHubResult.Failed(LrcHubError.Network)
                        }
                        // Hidden for this track whatever the server answered.
                        try {
                            CommunityLrcRejector.forDb(db) { LookupNetworkMonitor.usable(context) }
                                .reject(target.trackKey, target.entryId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.w(e, "Community LRC rejection failed")
                        }
                        snackbarHostState.showSnackbar(
                            when (result) {
                                is LrcHubResult.Ok -> context.getString(R.string.lrc_hub_reported)
                                is LrcHubResult.Failed -> context.getString(
                                    R.string.lrc_hub_reported_locally,
                                    lrcHubErrorText(context.resources, result.error)
                                )
                            }
                        )
                    } finally {
                        onLrcHubBusyChange(false)
                    }
                }
            }
        )
    }

    editLyricsTarget?.let { target ->
        EditLyricsDialog(
            trackTitle = target.title,
            artist = target.artist,
            initialLyrics = target.initialLyrics,
            onDismissRequest = onDismissEditLyrics,
            onSaveLyrics = { updatedLyrics ->
                onDismissEditLyrics()
                // Always the captured track, never whatever is playing now (AGENTS 7.2).
                // Written to the end even when the player is closed or the screen is turned right after «Done».
                scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
                    val updatedEntity = withContext(NonCancellable) {
                        val cached = db.lyricsDao().getLyrics(target.trackKey)
                        val updated = (cached ?: LyricsCacheEntity(
                            trackKey = target.trackKey,
                            plainLyrics = updatedLyrics,
                            syncedLyricsLrc = target.initialSyncedLrc,
                            chordsAmDm = null,
                            userNotes = target.initialUserNotes,
                            provider = "USER:EDIT"
                        )).copy(
                            plainLyrics = updatedLyrics,
                            provider = "USER:EDIT",
                            updatedAt = System.currentTimeMillis()
                        )
                        db.lyricsDao().saveLyrics(updated)
                        db.musicDao().updateLyrics(target.trackKey, updatedLyrics, updated.syncedLyricsLrc)
                        updated
                    }
                    withContext(Dispatchers.Main) {
                        if (displayedTrackKey == target.trackKey) onLyricsCacheUpdated(updatedEntity)
                        snackbarHostState.showSnackbar(context.getString(R.string.snackbar_lyrics_saved))
                    }
                }
            }
        )
    }

    if (showShareDialog && currentTrack != null) {
        // The song and the line of the moment "Share" was tapped, whatever plays meanwhile (AGENTS 7.2).
        val track = remember { currentTrack }
        val lyrics = remember {
            QuotableLyrics.of(lyricsCache?.syncedLyricsLrc ?: track.syncedLyrics, lyricsCache?.plainLyrics ?: track.plainLyrics, playbackClock.positionMs())
        }
        val length = remember { trackDurationMs }
        SongShareDialog(track, length, lyrics, quoteFirst = shareQuoteFirst, onClose = onDismissShare)
    }

    if (showConnectBottomSheet) {
        DeviceConnectBottomSheet(
            onDismissRequest = onDismissConnect,
            currentTrackTitle = currentTrack?.title ?: stringResource(R.string.connect_title),
            currentTrackArtist = currentTrack?.artist ?: stringResource(R.string.connect_wireless_pairing),
            playbackPositionMs = playbackClock.positionMs(),
            connectManager = connectManager
        )
    }

    if (showRomanizationDialog) {
        RomanizationModeDialog(
            currentMode = romanizationDisplayMode,
            onModeSelected = onRomanizationModeSelected,
            currentLanguage = lyricsReadingLanguage,
            onLanguageSelected = onLyricsReadingLanguageSelected,
            onDismissRequest = onDismissRomanization
        )
    }
}
