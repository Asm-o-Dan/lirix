package com.lirix.app.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.material3.Checkbox
import com.lirix.app.ui.components.LibrarySearchFields
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import com.lirix.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.automaticLookupAcceptedTrackField
import com.lirix.app.ui.library.LibraryExclusions
import com.lirix.app.ui.components.AlbumArtImage
import com.lirix.app.ui.components.TrackActionBottomSheet
import com.lirix.app.ui.theme.FontFeature
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Filter chips for Media Library.
 */
enum class LibraryFilterChip(@StringRes val titleRes: Int) {
    ALL(R.string.library_filter_all),
    FAVORITES(R.string.library_filter_favorites),
    KARAOKE(R.string.library_filter_karaoke),
    CHORDS(R.string.library_filter_chords),
    OFFLINE(R.string.library_filter_offline)
}

/** Cache entry that only stores personal notes; its text never counts as song lyrics. */
private const val USER_NOTE_PROVIDER = "note:user"

/**
 * Lyrics the player would present for [track] (same rule as the teleprompter): a non-note cache
 * entry wins, otherwise the track's own field unless it merely mirrors the user's notes.
 */
internal data class LibraryLyricsAvailability(val synced: Boolean, val plain: Boolean)

internal fun libraryLyricsAvailability(track: TrackEntity, cached: LyricsCacheEntity?): LibraryLyricsAvailability {
    val cache = cached?.takeIf { it.trackKey == track.trackKey }
    val lyricsCache = cache?.takeUnless { it.provider == USER_NOTE_PROVIDER }
    val synced = lyricsCache?.syncedLyricsLrc?.takeIf { it.isNotBlank() }
        ?: automaticLookupAcceptedTrackField(track.syncedLyrics, track, cache)
    val plain = lyricsCache?.plainLyrics?.takeIf { it.isNotBlank() }
        ?: automaticLookupAcceptedTrackField(track.plainLyrics, track, cache)
    return LibraryLyricsAvailability(synced = !synced.isNullOrBlank(), plain = !plain.isNullOrBlank())
}

/**
 * One filter rule for every chip. OFFLINE means content saved on the phone: synced or plain
 * lyrics (personal notes alone do not count) or AmDm chords.
 */
internal fun trackMatchesLibraryFilter(track: TrackEntity, cached: LyricsCacheEntity?, filter: LibraryFilterChip): Boolean {
    val cache = cached?.takeIf { it.trackKey == track.trackKey }
    val hasChords = !cache?.chordsAmDm.isNullOrBlank()
    return when (filter) {
        LibraryFilterChip.ALL -> true
        LibraryFilterChip.FAVORITES -> track.isFavorite
        LibraryFilterChip.KARAOKE -> libraryLyricsAvailability(track, cache).synced
        LibraryFilterChip.CHORDS -> hasChords
        LibraryFilterChip.OFFLINE -> hasChords || libraryLyricsAvailability(track, cache).let { it.synced || it.plain }
    }
}

/**
 * Segment modes: Tracks vs Artists.
 */
enum class LibrarySegmentMode(@StringRes val titleRes: Int) {
    TRACKS(R.string.library_segment_tracks),
    ARTISTS(R.string.library_segment_artists)
}

/**
 * Media library (SPEC-UI-MOBILE-2.0, `.sdd/specs/android-ui/library_removal_and_navigation_20261027.md`).
 *
 * Calm first screen (ROADMAP A2): row 1 — search field + one "⋮" tools menu (removed tracks,
 * blacklist, settings); row 2 — Tracks/Artists · content filter · count. Every control is ≥ 48 dp.
 *
 * Track rows have no horizontal swipe actions; horizontal swipes belong to tab navigation
 * (`AppScaffold` / `TabSwipeGesture`). Per-track actions are reachable three ways: the row's "⋮"
 * menu, a long press ([TrackActionBottomSheet]) and TalkBack `customActions`.
 * "Remove from library" is a durable [LibraryExclusions] entry (history, lyrics, notes and audio
 * stay intact) confirmed by a Snackbar with Undo (adaptive 6–8 s timeout via AccessibilityManager);
 * removed tracks can be restored later from the tools menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onFilterBoundsChanged: (Rect?) -> Unit = {},
    onTrackSelected: (TrackEntity) -> Unit = {},
    onOpenBlacklistSettings: () -> Unit = {}
) {
    val lirixColors = LirixThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.getInstance(context) }
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    // Dynamic theme accent
    val accentPrimary = lirixColors.accentPrimary

    val recentTracks by db.musicDao().observeRecentTracks().collectAsStateWithLifecycle(initialValue = emptyList())
    val cachedLyrics by db.lyricsDao().observeAllLyrics().collectAsStateWithLifecycle(initialValue = emptyList())
    val lyricsByKey = remember(cachedLyrics) { cachedLyrics.associateBy { it.trackKey } }
    var searchFieldMask by rememberSaveable { mutableStateOf(15) }
    val searchFields = remember(searchFieldMask) { LibrarySearchField.entries.filter { searchFieldMask and (1 shl it.ordinal) != 0 }.toSet() }
    val exclusions = remember(context) { LibraryExclusions.get(context) }
    val removedTrackKeys by exclusions.removed.collectAsStateWithLifecycle()
    var showRemovedTracks by rememberSaveable { mutableStateOf(false) }
    var showLibraryTools by remember { mutableStateOf(false) }

    var selectedFilter by rememberSaveable { mutableStateOf(LibraryFilterChip.ALL) }
    var selectedSegment by rememberSaveable { mutableStateOf(LibrarySegmentMode.TRACKS) }
    var searchQuery by remember { mutableStateOf("") }
    var activeBottomSheetTrack by remember { mutableStateOf<TrackEntity?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarQueue = remember { Mutex() }

    // Filtered track list
    val visibleTracks = remember(recentTracks, removedTrackKeys, exclusions.initializationFailed) {
        if (exclusions.initializationFailed) emptyList()
        else recentTracks.filter { it.trackKey !in removedTrackKeys }
    }

    val unknownArtistLabel = stringResource(R.string.unknown_artist)
    val searchResults by produceState<List<Pair<TrackEntity, LibrarySearchMatch?>>>(
        initialValue = emptyList(), visibleTracks, selectedFilter, searchQuery, unknownArtistLabel, lyricsByKey, searchFields
    ) {
        value = withContext(Dispatchers.Default) {
            visibleTracks.asSequence().filter { track ->
                trackMatchesLibraryFilter(track, lyricsByKey[track.trackKey], selectedFilter)
            }.mapNotNull { track ->
                val match = librarySearchMatch(track, lyricsByKey[track.trackKey], searchQuery, searchFields, unknownArtistLabel)
                if (searchQuery.isBlank() || match != null) track to match else null
            }.toList().sortedBy { it.second?.rank ?: 0 }
        }
    }
    val filteredTracks = remember(searchResults) { searchResults.map { it.first } }
    val matchByKey = remember(searchResults) { searchResults.associate { it.first.trackKey to it.second } }

    // Artists of the same filtered selection, so "Tracks (N) / Artists (M)" describe one list.
    val artistRows = remember(filteredTracks, unknownArtistLabel) {
        libraryArtistRows(filteredTracks, unknownArtistLabel)
    }

    // Adaptive Snackbar timeout (6-8s) via AccessibilityManager
    val accessibilityManager = remember {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    val recommendedTimeoutMs = remember(accessibilityManager) {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
        accessibilityManager?.getRecommendedTimeoutMillis(7000, AccessibilityManager.FLAG_CONTENT_CONTROLS) ?: 7000
        } else 7000
    }

    val showMessage: suspend (String, String?) -> SnackbarResult? = { message, action ->
        snackbarQueue.withLock {
            withTimeoutOrNull(recommendedTimeoutMs.toLong()) {
                snackbarHostState.showSnackbar(message, actionLabel = action, duration = SnackbarDuration.Indefinite)
            }
        }
    }
    val restoreTrack: (String) -> Unit = { key ->
        scope.launch {
            if (!exclusions.restore(key)) showMessage(context.getString(R.string.library_remove_error), null)
        }
    }
    val removalInFlight = remember { mutableSetOf<String>() }
    val hideTrack: (TrackEntity) -> Unit = hide@ { track ->
        if (track.trackKey in exclusions.removed.value || !removalInFlight.add(track.trackKey)) return@hide
        scope.launch {
            val removed = try { exclusions.remove(track.trackKey) } finally { removalInFlight.remove(track.trackKey) }
            if (removed != null) {
                val result = showMessage(context.getString(R.string.library_removed_message, track.title), context.getString(R.string.action_undo))
                if (result == SnackbarResult.ActionPerformed && !exclusions.restore(track.trackKey, removed)) {
                    showMessage(context.getString(R.string.library_remove_error), null)
                }
            } else showMessage(context.getString(R.string.library_remove_error), null)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(lirixColors.appBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 8.dp)
        ) {
            if (exclusions.initializationFailed) {
                Text(stringResource(R.string.library_remove_error), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            // 1. Поисковая строка (48dp) с кнопкой перехода в Чёрный список [ 🚫 ]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val searchDescription = stringResource(R.string.library_search_accessibility)
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .semantics { contentDescription = searchDescription },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.library_search_placeholder),
                            style = MaterialTheme.typography.bodySmall,
                            color = lirixColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.library_clear_search), tint = lirixColors.textSecondary)
                            }
                        } else Icon(Icons.Default.Search, contentDescription = null, tint = accentPrimary, modifier = Modifier.size(20.dp))
                    },
                    trailingIcon = {
                        LibrarySearchFields(searchFields) { fields ->
                            searchFieldMask = fields.fold(0) { mask, field -> mask or (1 shl field.ordinal) }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(lirixColors.cardCornerRadius),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = lirixColors.surfacePrimary,
                        unfocusedContainerColor = lirixColors.surfacePrimary,
                        focusedBorderColor = accentPrimary,
                        unfocusedBorderColor = lirixColors.borderSubtle,
                        focusedTextColor = lirixColors.textPrimary,
                        unfocusedTextColor = lirixColors.textPrimary
                    )
                )

                Box {
                    IconButton(
                        onClick = { showLibraryTools = true },
                        modifier = Modifier.size(48.dp).testTag("library-tools-button")
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.menu_overflow), tint = lirixColors.textSecondary)
                    }
                    DropdownMenu(expanded = showLibraryTools, onDismissRequest = { showLibraryTools = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.library_removed_title)) },
                            onClick = { showLibraryTools = false; showRemovedTracks = true },
                            modifier = Modifier.heightIn(min = 48.dp))
                        DropdownMenuItem(text = { Text(stringResource(R.string.library_blacklist_button)) },
                            onClick = { showLibraryTools = false; onOpenBlacklistSettings() },
                            modifier = Modifier.heightIn(min = 48.dp))
                        HorizontalDivider()
                        // Same destination as the player's "⋮" menu, so Settings is reachable from both main tabs.
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.settings_title)) },
                            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            onClick = { showLibraryTools = false; com.lirix.app.ui.settings.SettingsActivity.open(context) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("library-menu-settings")
                        )
                    }
                }

            }

            Spacer(modifier = Modifier.height(8.dp))

            // Presentation and content filter are independent; both apply to the count.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .onGloballyPositioned { onFilterBoundsChanged(it.boundsInWindow()) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LibraryChoiceMenu(
                    labels = LibrarySegmentMode.entries.map { stringResource(it.titleRes) },
                    selectedIndex = selectedSegment.ordinal,
                    onSelect = { selectedSegment = LibrarySegmentMode.entries[it] },
                    modifier = Modifier.weight(1f)
                )
                Text("·", color = lirixColors.textMuted)
                LibraryChoiceMenu(
                    labels = LibraryFilterChip.entries.map { stringResource(it.titleRes) },
                    selectedIndex = selectedFilter.ordinal,
                    onSelect = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedFilter = LibraryFilterChip.entries[it]
                    },
                    modifier = Modifier.weight(1f)
                )
                Text("·", color = lirixColors.textMuted)
                val count = if (selectedSegment == LibrarySegmentMode.TRACKS) filteredTracks.size else artistRows.size
                val countDescription = "${stringResource(selectedSegment.titleRes)}: $count"
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = lirixColors.textSecondary,
                    modifier = Modifier.semantics { contentDescription = countDescription }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 4. Список треков / артистов
            Crossfade(targetState = selectedSegment, label = "LibrarySegmentCrossfade") { segment ->
                when (segment) {
                    LibrarySegmentMode.TRACKS -> {
                        if (filteredTracks.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (exclusions.initializationFailed) stringResource(R.string.library_remove_error)
                                           else if (searchQuery.isBlank()) stringResource(R.string.library_empty) else stringResource(R.string.library_no_results),
                                    color = lirixColors.textSecondary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(filteredTracks, key = { it.trackKey }) { track ->
                                    val lyricsAvailability = libraryLyricsAvailability(track, lyricsByKey[track.trackKey])
                                    LibraryTrackItemRow(
                                        track = track,
                                        hasSyncedLyrics = lyricsAvailability.synced,
                                        hasPlainLyrics = lyricsAvailability.plain,
                                        // Lyric excerpts only explain a match; an empty query shows a calm list.
                                        searchExcerpt = matchByKey[track.trackKey]?.takeIf { searchQuery.isNotBlank() && it.rank >= 4 }?.excerpt,
                                        accentPrimary = accentPrimary,
                                        onClick = { onTrackSelected(track) },
                                        onLongClick = { activeBottomSheetTrack = track },
                                        onToggleFavorite = {
                                            scope.launch(Dispatchers.IO) {
                                                db.musicDao().invertFavorite(track.trackKey)
                                            }
                                        },
                                        onHideTrack = { hideTrack(track) }
                                    )
                                }
                            }
                        }
                    }

                    LibrarySegmentMode.ARTISTS -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(artistRows, key = { it.name }) { artistRow ->
                                val artistName = artistRow.name
                                Surface(
                                    color = lirixColors.surfaceCard,
                                    shape = RoundedCornerShape(lirixColors.cardCornerRadius),
                                    border = BorderStroke(1.dp, lirixColors.borderSubtle),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable {
                                            searchQuery = artistName
                                            selectedSegment = LibrarySegmentMode.TRACKS
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = artistName,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = lirixColors.textPrimary
                                        )
                                        Text(
                                            text = stringResource(R.string.library_artist_track_count, artistRow.trackCount),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = lirixColors.textSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 76.dp)
        )

        if (showRemovedTracks) {
            AlertDialog(
                onDismissRequest = { showRemovedTracks = false },
                title = { Text(stringResource(R.string.library_removed_title)) },
                text = {
                    if (removedTrackKeys.isEmpty()) Text(stringResource(R.string.library_removed_empty))
                    else LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        val byKey = recentTracks.associateBy { it.trackKey }
                        items(removedTrackKeys.sorted(), key = { it }) { key ->
                            val track = byKey[key]
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(track?.title ?: context.getString(R.string.library_removed_missing), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (track != null) Text(displayArtist(track.artist, unknownArtistLabel), style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = { restoreTrack(key) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(stringResource(R.string.library_restore))
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showRemovedTracks = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            )
        }

        // Track Action Bottom Sheet for Long-Press alternative
        activeBottomSheetTrack?.let { track ->
            TrackActionBottomSheet(
                track = track,
                onDismissRequest = { activeBottomSheetTrack = null },
                onToggleFavorite = { t ->
                    scope.launch(Dispatchers.IO) {
                        db.musicDao().invertFavorite(t.trackKey)
                    }
                },
                onHideTrack = { t ->
                    hideTrack(t)
                }
            )
        }
    }
}

/**
 * 64 dp track row (SPEC-UI-MOBILE-2.0, `library_removal_and_navigation_20261027.md`).
 *
 * - Tap opens the track; long press opens [TrackActionBottomSheet].
 * - The trailing "⋮" (48 dp) menu offers favorite toggle and "Remove from library".
 * - TalkBack exposes the same two commands as `customActions`.
 * - No horizontal swipe actions: horizontal drags are left to tab navigation and system Back.
 * - Badges come from [hasSyncedLyrics] / [hasPlainLyrics], i.e. the lyrics cache as well as the
 *   track row, so edits from the lyrics editor, Karaoke Studio and Teach Mode show up immediately.
 */
@Composable
private fun LibraryTrackItemRow(
    track: TrackEntity,
    hasSyncedLyrics: Boolean,
    hasPlainLyrics: Boolean,
    searchExcerpt: String? = null,
    accentPrimary: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onHideTrack: () -> Unit
) {
    val tokens = LirixThemeTokens.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    var menuExpanded by remember(track.trackKey) { mutableStateOf(false) }

    Surface(
        color = tokens.surfaceCard,
        shape = RoundedCornerShape(tokens.cardCornerRadius),
        border = BorderStroke(1.dp, tokens.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(if (track.isFavorite) context.getString(R.string.action_remove_favorite) else context.getString(R.string.action_add_favorite)) {
                        onToggleFavorite()
                        true
                    },
                    CustomAccessibilityAction(context.getString(R.string.library_remove)) {
                        onHideTrack()
                        true
                    }
                )
            }
            .pointerInput(track.trackKey) {
                detectTapGestures(
                    onTap = { onClick() },
                    onLongPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    }
                )
            }

    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Мини-обложка 44x44 (R=6dp)
            AlbumArtImage(
                artUri = track.albumArtUri,
                size = 44.dp,
                shape = RoundedCornerShape(6.dp),
                contentDescription = track.title
            )

            Spacer(modifier = Modifier.width(12.dp))

            // Название (15sp, SemiBold) и Артист/Альбом (13sp, Mist)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    fontFamily = GolosTextFontFamily,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${displayArtist(track.artist, stringResource(R.string.unknown_artist))}${if (track.album.isNotBlank()) " • ${track.album}" else ""}",
                    fontFamily = GolosTextFontFamily,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!searchExcerpt.isNullOrBlank()) {
                    Text(searchExcerpt, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Правый блок метаданных: дата, счетчик ×18, бейджи
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (track.playCount > 1) {
                        Text(
                            text = "×${track.playCount}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GolosTextFontFamily,
                                fontFeatureSettings = FontFeature.tabularFigures()
                            ),
                            color = accentPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }

                    if (track.isFavorite) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = stringResource(R.string.action_favorite),
                            tint = tokens.accentSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (hasSyncedLyrics) {
                        BorderBadge(text = stringResource(R.string.badge_synced), borderColor = accentPrimary)
                    } else if (hasPlainLyrics) {
                        BorderBadge(
                            text = stringResource(R.string.badge_lyrics),
                            borderColor = tokens.borderSubtle,
                            backgroundColor = tokens.surfaceElevated,
                            textColor = tokens.textSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(4.dp))
            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.library_track_actions, track.title), tint = tokens.textSecondary)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (track.isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite)) },
                        onClick = { menuExpanded = false; onToggleFavorite() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_remove)) },
                        onClick = { menuExpanded = false; onHideTrack() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BorderBadge(
    text: String,
    borderColor: Color,
    backgroundColor: Color = Color.Transparent,
    textColor: Color = borderColor
) {
    Surface(
        color = backgroundColor,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
            color = textColor,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

/** A menu stays anchored to its own control; labels can wrap with system font scaling. */
@Composable
private fun LibraryChoiceMenu(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { stateDescription = labels[selectedIndex] },
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
        ) {
            Text(
                labels[selectedIndex],
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge,
                color = LirixThemeTokens.colors.textPrimary
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp),
                tint = LirixThemeTokens.colors.textSecondary)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            labels.forEachIndexed { index, label ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = { expanded = false; onSelect(index) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    trailingIcon = {
                        if (index == selectedIndex) Icon(Icons.Default.Check, contentDescription = null)
                    }
                )
            }
        }
    }
}
