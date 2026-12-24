package com.lirix.app.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.heading
import com.lirix.app.ui.components.MatteSnackbarHost
import com.lirix.app.ui.components.LirixIcons
import com.lirix.app.ui.components.MatteTab
import com.lirix.app.ui.components.MatteTextTabs
import com.lirix.app.ui.components.SleeveCorner
import com.lirix.app.ui.components.matteRecessed
import com.lirix.app.ui.components.softLine
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lirix.app.R
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.automaticLookupAcceptedTrackField
import com.lirix.app.ui.components.AlbumArtImage
import com.lirix.app.ui.components.EditorialDotLeader
import com.lirix.app.ui.components.EditorialHairline
import com.lirix.app.ui.components.EditorialPrimaryButton
import com.lirix.app.ui.components.EditorialSheet
import com.lirix.app.ui.components.EditorialText
import com.lirix.app.ui.components.EditorialTextButton
import com.lirix.app.ui.components.EditorialType
import com.lirix.app.ui.components.LibrarySearchFields
import com.lirix.app.ui.components.TrackActionBottomSheet
import com.lirix.app.ui.components.editorialAccent
import com.lirix.app.ui.components.labelRes
import com.lirix.app.ui.library.LibraryExclusions
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
 * entry wins, otherwise the track's own field unless it merely mirrors the user's notes. Shared by
 * the row badges, the filters and the lyrics search, so notes are never searched as song text.
 */
internal data class LibrarySongLyrics(val plain: String?, val synced: String?)

internal fun librarySongLyrics(track: TrackEntity, cached: LyricsCacheEntity?): LibrarySongLyrics {
    val cache = cached?.takeIf { it.trackKey == track.trackKey }
    val lyricsCache = cache?.takeUnless { it.provider == USER_NOTE_PROVIDER }
    val synced = lyricsCache?.syncedLyricsLrc?.takeIf { it.isNotBlank() }
        ?: automaticLookupAcceptedTrackField(track.syncedLyrics, track, cache)
    val plain = lyricsCache?.plainLyrics?.takeIf { it.isNotBlank() }
        ?: automaticLookupAcceptedTrackField(track.plainLyrics, track, cache)
    return LibrarySongLyrics(plain = plain?.takeIf { it.isNotBlank() }, synced = synced?.takeIf { it.isNotBlank() })
}

internal data class LibraryLyricsAvailability(val synced: Boolean, val plain: Boolean)

internal fun libraryLyricsAvailability(track: TrackEntity, cached: LyricsCacheEntity?): LibraryLyricsAvailability =
    librarySongLyrics(track, cached).let { LibraryLyricsAvailability(synced = it.synced != null, plain = it.plain != null) }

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

/** [text] with [range] set in bold accent ink — the words a search matched. */
internal fun libraryHighlighted(text: String, range: IntRange?, accent: Color): AnnotatedString = buildAnnotatedString {
    val r = range?.takeIf { !it.isEmpty() && it.first >= 0 && it.last < text.length }
    if (r == null) { append(text); return@buildAnnotatedString }
    append(text, 0, r.first)
    withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(text, r.first, r.last + 1) }
    append(text, r.last + 1, text.length)
}

/**
 * Media library (SPEC-UI-MOBILE-2.0, `.sdd/specs/android-ui/library_removal_and_navigation_20261027.md`),
 * in the editorial type system of the sheets (`EditorialSheet`): hairline rules, sans body, serif
 * artist index, tabular figures, the accent only where a search matched.
 *
 * Calm first screen of the mockup: the title with the Tracks / Artists switch, the count and one
 * "⋮" tools menu (removed tracks, blacklist, settings); a recessed search slot with the scope pill;
 * content filters as text tabs over a hairline. Every control is ≥ 48 dp.
 *
 * Search (`.sdd/intake/LIRIX_LIBRARY_TEACH_20261107.md` §1): while the query is not blank a row that
 * matched outside its title and artist shows why (Album / Lyrics / Chords) and the matched words.
 * A track found by its chords opens on the player's «Аккорды» tab ([onChordsMatchSelected]); the
 * query survives configuration changes.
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
    onOpenBlacklistSettings: () -> Unit = {},
    /** A track matched by its chords; null — such a tap is an ordinary [onTrackSelected]. */
    onChordsMatchSelected: ((TrackEntity) -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    /** The song of the mini-player; its row is marked. */
    currentTrackKey: String? = null,
    /** Tracks the hub already has, so a return to the tab starts with the list and not with a blank. */
    knownTracks: List<TrackEntity> = emptyList()
) {
    val colors = LirixThemeTokens.colors
    val accent = editorialAccent(colors)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.getInstance(context) }
    val haptic = LocalHapticFeedback.current

    val recentTracks by remember(db) { db.musicDao().observeRecentTracks() }.collectAsStateWithLifecycle(initialValue = knownTracks)
    val cachedLyrics by remember(db) { db.lyricsDao().observeAllLyrics() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val lyricsByKey = remember(cachedLyrics) { cachedLyrics.associateBy { it.trackKey } }
    var searchFieldMask by rememberSaveable { mutableStateOf(15) }
    val searchFields = remember(searchFieldMask) { LibrarySearchField.entries.filter { searchFieldMask and (1 shl it.ordinal) != 0 }.toSet() }
    val exclusions = remember(context) { LibraryExclusions.get(context) }
    val removedTrackKeys by exclusions.removed.collectAsStateWithLifecycle()
    var showRemovedTracks by rememberSaveable { mutableStateOf(false) }
    var showLibraryTools by remember { mutableStateOf(false) }

    var selectedFilter by rememberSaveable { mutableStateOf(LibraryFilterChip.ALL) }
    var selectedSegment by rememberSaveable { mutableStateOf(LibrarySegmentMode.TRACKS) }
    // Survives rotation, process recreation and tab switches (the tab keeps a SaveableStateProvider).
    var searchQuery by rememberSaveable { mutableStateOf("") }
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
        // An unfiltered list needs no search: it is there in the first frame.
        initialValue = if (selectedFilter == LibraryFilterChip.ALL && searchQuery.isBlank()) visibleTracks.map { it to null } else emptyList(),
        visibleTracks, selectedFilter, searchQuery, unknownArtistLabel, lyricsByKey, searchFields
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
    val menuShape = RoundedCornerShape(colors.cardCornerRadius.coerceIn(8.dp, 14.dp))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.appBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
        ) {
            if (exclusions.initializationFailed) {
                Text(stringResource(R.string.library_remove_error), color = MaterialTheme.colorScheme.error,
                    style = EditorialType.body, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            // Title of the place, the Tracks / Artists switch with its count, and one "⋮" for the rare tools.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.tab_library), Modifier.weight(1f).semantics { heading() },
                    style = com.lirix.app.ui.settings.HubTitleStyle, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LibraryChoiceMenu(
                    labels = LibrarySegmentMode.entries.map { stringResource(it.titleRes) },
                    selectedIndex = selectedSegment.ordinal,
                    onSelect = { selectedSegment = LibrarySegmentMode.entries[it] }
                )
                val count = if (selectedSegment == LibrarySegmentMode.TRACKS) filteredTracks.size else artistRows.size
                val countDescription = "${stringResource(selectedSegment.titleRes)}: $count"
                Text(
                    text = count.toString(),
                    style = EditorialType.body.copy(fontFeatureSettings = "tnum"),
                    color = colors.textMuted,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp).semantics { contentDescription = countDescription }
                )
                Box {
                    IconButton(
                        onClick = { showLibraryTools = true },
                        modifier = Modifier.size(48.dp).testTag("library-tools-button")
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.menu_overflow), tint = colors.textSecondary)
                    }
                    DropdownMenu(
                        expanded = showLibraryTools, onDismissRequest = { showLibraryTools = false },
                        containerColor = colors.surfaceCard, border = BorderStroke(1.dp, colors.borderSubtle), shape = menuShape
                    ) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.library_removed_title), style = EditorialText.control, color = colors.textPrimary) },
                            onClick = { showLibraryTools = false; showRemovedTracks = true },
                            modifier = Modifier.heightIn(min = 48.dp))
                        DropdownMenuItem(text = { Text(stringResource(R.string.library_blacklist_button), style = EditorialText.control, color = colors.textPrimary) },
                            onClick = { showLibraryTools = false; onOpenBlacklistSettings() },
                            modifier = Modifier.heightIn(min = 48.dp))
                        EditorialHairline(color = colors.borderSubtle)
                        // Same destination as the player's "⋮" menu, so Settings is reachable from both main tabs.
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.settings_title), style = EditorialText.control, color = colors.textPrimary) },
                            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, tint = colors.textSecondary) },
                            onClick = { showLibraryTools = false; onOpenSettings?.invoke() ?: com.lirix.app.ui.settings.SettingsActivity.open(context) },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("library-menu-settings")
                        )
                    }
                }
            }

            LibrarySearchSlot(
                query = searchQuery, onQueryChange = { searchQuery = it },
                fields = searchFields,
                onFieldsChange = { fields -> searchFieldMask = fields.fold(0) { mask, field -> mask or (1 shl field.ordinal) } },
                modifier = Modifier.padding(horizontal = 18.dp)
            )

            // Content filters as text tabs; on a narrow screen they scroll sideways.
            val filterTabs = LibraryFilterChip.entries.map { MatteTab(stringResource(it.titleRes), "library-filter-${it.name}") }
            Box(
                Modifier.fillMaxWidth().padding(top = 2.dp)
                    .drawBehind { drawLine(colors.softLine, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
                    .onGloballyPositioned { onFilterBoundsChanged(it.boundsInWindow()) }
                    .horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp)
            ) {
                MatteTextTabs(filterTabs, selectedFilter.ordinal, onSelect = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    selectedFilter = LibraryFilterChip.entries[it]
                })
            }

            Crossfade(targetState = selectedSegment, label = "LibrarySegmentCrossfade", modifier = Modifier.weight(1f)) { segment ->
                when (segment) {
                    LibrarySegmentMode.TRACKS -> {
                        if (filteredTracks.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (exclusions.initializationFailed) stringResource(R.string.library_remove_error)
                                           else if (searchQuery.isBlank()) stringResource(R.string.library_empty) else stringResource(R.string.library_no_results),
                                    color = colors.textSecondary,
                                    style = EditorialType.body
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 18.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)
                            ) {
                                itemsIndexed(filteredTracks, key = { _, track -> track.trackKey }) { index, track ->
                                    val lyricsAvailability = libraryLyricsAvailability(track, lyricsByKey[track.trackKey])
                                    // Why a row matched is told only while searching; an empty query is a calm list.
                                    val match = matchByKey[track.trackKey]?.takeIf { searchQuery.isNotBlank() }
                                    LibraryTrackItemRow(
                                        track = track,
                                        isCurrent = track.trackKey == currentTrackKey,
                                        hasSyncedLyrics = lyricsAvailability.synced,
                                        hasPlainLyrics = lyricsAvailability.plain,
                                        match = match,
                                        query = searchQuery,
                                        onClick = {
                                            val chordsHandler = onChordsMatchSelected
                                            if (match?.reason == LibraryMatchReason.CHORDS && chordsHandler != null) chordsHandler(track)
                                            else onTrackSelected(track)
                                        },
                                        onLongClick = { activeBottomSheetTrack = track },
                                        onToggleFavorite = {
                                            scope.launch(Dispatchers.IO) {
                                                db.musicDao().invertFavorite(track.trackKey)
                                            }
                                        },
                                        onHideTrack = { hideTrack(track) }
                                    )
                                    if (index < filteredTracks.lastIndex) {
                                        EditorialHairline(Modifier.padding(start = 60.dp, end = 14.dp), color = colors.softLine)
                                    }
                                }
                            }
                        }
                    }

                    LibrarySegmentMode.ARTISTS -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp)
                        ) {
                            itemsIndexed(artistRows, key = { _, row -> row.name }) { index, artistRow ->
                                LibraryArtistIndexRow(
                                    name = artistRow.name,
                                    count = pluralStringResource(R.plurals.library_artist_tracks, artistRow.trackCount, artistRow.trackCount),
                                    onClick = {
                                        searchQuery = artistRow.name
                                        selectedSegment = LibrarySegmentMode.TRACKS
                                    }
                                )
                                if (index < artistRows.lastIndex) EditorialHairline(color = colors.softLine)
                            }
                        }
                    }
                }
            }
        }

        MatteSnackbarHost(
            snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp)
        )

        if (showRemovedTracks) {
            LibraryRemovedTracksSheet(
                removedKeys = removedTrackKeys,
                tracks = recentTracks,
                unknownArtistLabel = unknownArtistLabel,
                onRestore = restoreTrack,
                onDismiss = { showRemovedTracks = false }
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

/** «Удалённые из медиатеки» as an editorial sheet: a ledger of removed tracks, each with «Восстановить». */
@Composable
private fun LibraryRemovedTracksSheet(
    removedKeys: Set<String>,
    tracks: List<TrackEntity>,
    unknownArtistLabel: String,
    onRestore: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LirixThemeTokens.colors
    val byKey = remember(tracks) { tracks.associateBy { it.trackKey } }
    val ordered = remember(removedKeys, byKey) { removedKeys.sortedWith(compareBy({ byKey[it] == null }, { byKey[it]?.title?.lowercase() ?: it })) }
    val missing = stringResource(R.string.library_removed_missing)
    EditorialSheet(
        onDismiss = onDismiss,
        kicker = stringResource(R.string.library_removed_kicker),
        title = stringResource(R.string.library_removed_title),
        lead = stringResource(R.string.library_removed_lead),
        modifier = Modifier.testTag("library-removed-sheet"),
        actions = { EditorialPrimaryButton(stringResource(R.string.action_close), onClick = onDismiss) }
    ) {
        if (ordered.isEmpty()) {
            Text(stringResource(R.string.library_removed_empty), style = EditorialType.caption, color = colors.textSecondary,
                modifier = Modifier.padding(top = 16.dp, bottom = 12.dp))
        } else {
            Spacer(Modifier.height(4.dp))
            ordered.forEachIndexed { index, key ->
                val track = byKey[key]
                if (index > 0) EditorialHairline(color = colors.borderSubtle)
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(track?.title ?: missing, style = EditorialType.bodyStrong, color = colors.textPrimary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (track != null) {
                            Text(displayArtist(track.artist, unknownArtistLabel), style = EditorialType.caption, color = colors.textSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    EditorialTextButton(stringResource(R.string.library_restore), onClick = { onRestore(key) })
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * 64 dp track row (SPEC-UI-MOBILE-2.0, `library_removal_and_navigation_20261027.md`), set as a
 * ledger line: cover, title over «artist · album», tabular play count and a quiet lyrics mark.
 *
 * - Tap opens the track; long press opens [TrackActionBottomSheet].
 * - The trailing "⋮" (48 dp) menu offers favorite toggle and "Remove from library".
 * - TalkBack exposes the same two commands as `customActions`.
 * - No horizontal swipe actions: horizontal drags are left to tab navigation and system Back.
 * - Badges come from [hasSyncedLyrics] / [hasPlainLyrics], i.e. the lyrics cache as well as the
 *   track row, so edits from the lyrics editor, Karaoke Studio and Teach Mode show up immediately.
 * - [match] (only while searching) marks the matched words; outside title and artist it adds a
 *   line with the reason (Album / Lyrics / Chords) and the excerpt.
 */
@Composable
private fun LibraryTrackItemRow(
    track: TrackEntity,
    isCurrent: Boolean,
    hasSyncedLyrics: Boolean,
    hasPlainLyrics: Boolean,
    match: LibrarySearchMatch?,
    query: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onHideTrack: () -> Unit
) {
    val colors = LirixThemeTokens.colors
    val accent = editorialAccent(colors)
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    // The gesture detector outlives recompositions: always call the latest handlers (the match decides the tab).
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)

    var menuExpanded by remember(track.trackKey) { mutableStateOf(false) }
    val artist = displayArtist(track.artist, stringResource(R.string.unknown_artist))
    val secondary = if (track.album.isNotBlank()) "$artist · ${track.album}" else artist
    val titleRange = if (match?.reason == LibraryMatchReason.TITLE) librarySearchHighlight(track.title, query) else null
    val artistRange = if (match?.reason == LibraryMatchReason.ARTIST) librarySearchHighlight(artist, query) else null

    Row(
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
                    onTap = { currentOnClick() },
                    onLongPress = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentOnLongClick()
                    }
                )
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AlbumArtImage(
            artUri = track.albumArtUri,
            size = 46.dp,
            shape = RoundedCornerShape(SleeveCorner),
            borderColor = Color.White.copy(alpha = if (colors.isDark) 0.1f else 0.3f),
            contentDescription = track.title,
            fallbackBackground = SolidColor(colors.surfaceCard),
            fallbackTint = colors.textMuted
        )

        Spacer(modifier = Modifier.width(14.dp))

        // Large system fonts give the title and artist a second line instead of cutting them short.
        val lines = if (LocalDensity.current.fontScale > 1.3f) 2 else 1
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = libraryHighlighted(track.title, titleRange, accent),
                        style = EditorialType.body.copy(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium),
                        color = if (isCurrent) colors.accentPrimary else colors.textPrimary,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = libraryHighlighted(secondary, artistRange, accent),
                        style = EditorialType.body.copy(fontSize = 13.5.sp, lineHeight = 18.sp),
                        color = colors.textSecondary,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Quiet metadata: tabular play count, favorite mark, one lyrics mark.
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (track.playCount > 1 || track.isFavorite) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (track.playCount > 1) {
                                Text(
                                    text = "×${track.playCount}",
                                    style = EditorialType.caption.copy(fontWeight = FontWeight.Medium),
                                    color = colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                            if (track.isFavorite) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = stringResource(R.string.action_favorite),
                                    tint = accent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    if (hasSyncedLyrics) LyricsMark(stringResource(R.string.badge_synced), accent)
                    else if (hasPlainLyrics) LyricsMark(stringResource(R.string.badge_lyrics), colors.textMuted)
                }
            }
            // The excerpt runs under the title and the metadata, so it keeps a readable measure.
            if (match != null && match.rank >= 4 && match.excerpt.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                LibraryMatchExcerpt(match, accent)
            }
        }

        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.library_track_actions, track.title), tint = colors.textSecondary)
            }
            DropdownMenu(
                expanded = menuExpanded, onDismissRequest = { menuExpanded = false },
                containerColor = colors.surfaceCard, border = BorderStroke(1.dp, colors.borderSubtle),
                shape = RoundedCornerShape(colors.cardCornerRadius.coerceIn(8.dp, 14.dp))
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (track.isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite), style = EditorialText.control, color = colors.textPrimary) },
                    onClick = { menuExpanded = false; onToggleFavorite() },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.library_remove), style = EditorialText.control, color = colors.textPrimary) },
                    onClick = { menuExpanded = false; onHideTrack() },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }
    }
}

/**
 * Why a row matched, as one paragraph `REASON  …excerpt…`: an uppercase micro label set inline
 * (so a wrapped excerpt uses the full measure, also at 200 % font) and the excerpt with the query
 * in bold accent. Chords keep their own spelling (Am, G/B) and read as a sequence. TalkBack hears
 * «Reason: excerpt».
 */
@Composable
private fun LibraryMatchExcerpt(match: LibrarySearchMatch, accent: Color) {
    val colors = LirixThemeTokens.colors
    val reason = when (match.reason) {
        LibraryMatchReason.ALBUM -> stringResource(R.string.library_match_album)
        LibraryMatchReason.TEXT -> stringResource(LibrarySearchField.TEXT.labelRes())
        LibraryMatchReason.CHORDS -> stringResource(LibrarySearchField.CHORDS.labelRes())
        LibraryMatchReason.TITLE -> stringResource(LibrarySearchField.TITLE.labelRes())
        LibraryMatchReason.ARTIST -> stringResource(LibrarySearchField.ARTIST.labelRes())
    }
    val excerptStyle = if (match.reason == LibraryMatchReason.CHORDS) {
        EditorialType.caption.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp)
    } else EditorialType.caption
    val micro = EditorialType.micro
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontSize = micro.fontSize, fontWeight = micro.fontWeight, letterSpacing = micro.letterSpacing,
            color = colors.textSecondary)) { append(reason.uppercase()) }
        append('\u2002') // en space between the label and the excerpt
        append(libraryHighlighted(match.excerpt, match.highlight, accent))
    }
    val spoken = "$reason: ${match.excerpt}"
    Text(
        text,
        style = excerptStyle,
        color = colors.textSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("library-match-excerpt").semantics { contentDescription = spoken }
    )
}

/** A lyrics mark: a 5 dp dot in [dotColor] and the word, without a box. */
@Composable
private fun LyricsMark(text: String, dotColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp).background(dotColor, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(text, style = EditorialType.caption.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
            color = LirixThemeTokens.colors.textSecondary, maxLines = 1)
    }
}

/**
 * An artist as an index line: serif name ······ tabular count. The name keeps up to two lines and
 * leaves room for the count; the dotted leader fills what is left.
 */
@Composable
private fun LibraryArtistIndexRow(name: String, count: String, onClick: () -> Unit) {
    val colors = LirixThemeTokens.colors
    Layout(
        content = {
            Text(name, style = EditorialType.serif(17.sp, FontWeight.SemiBold), color = colors.textPrimary, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            EditorialDotLeader()
            Text(count, style = EditorialType.caption.copy(fontWeight = FontWeight.Medium), color = colors.textSecondary, maxLines = 1)
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 10.dp)
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val gap = 10.dp.roundToPx()
        val minLeader = 16.dp.roundToPx()
        val countPlaceable = measurables[2].measure(Constraints(maxWidth = width / 2))
        val namePlaceable = measurables[0].measure(Constraints(maxWidth = (width - countPlaceable.width - gap * 2 - minLeader).coerceAtLeast(width / 3)))
        val leaderWidth = (width - namePlaceable.width - countPlaceable.width - gap * 2).coerceAtLeast(0)
        val leader = measurables[1].measure(Constraints.fixedWidth(leaderWidth))
        val height = maxOf(namePlaceable.height, countPlaceable.height).coerceAtLeast(constraints.minHeight)
        layout(width, height) {
            // Leader and count sit on the name's last line, like a table of contents.
            val nameTop = (height - namePlaceable.height) / 2
            val lastLine = nameTop + namePlaceable.height - countPlaceable.height
            namePlaceable.placeRelative(0, nameTop)
            leader.placeRelative(namePlaceable.width + gap, lastLine + (countPlaceable.height - leader.height) / 2 + 2)
            countPlaceable.placeRelative(width - countPlaceable.width, lastLine)
        }
    }
}

/** The pressed-in search slot: one field for titles, artists, albums, lyrics and chords, with its scope pill. */
@Composable
private fun LibrarySearchSlot(
    query: String,
    onQueryChange: (String) -> Unit,
    fields: Set<LibrarySearchField>,
    onFieldsChange: (Set<LibrarySearchField>) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val description = stringResource(R.string.library_search_accessibility)
    val shape = remember { RoundedCornerShape(13.dp) }
    val style = EditorialText.field.copy(color = colors.textPrimary)
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp).matteRecessed(colors, shape), verticalAlignment = Alignment.CenterVertically) {
        if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.library_clear_search), tint = colors.textSecondary, modifier = Modifier.size(20.dp))
        } else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(LirixIcons.Search, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(19.dp))
        }
        BasicTextField(
            value = query, onValueChange = onQueryChange, singleLine = true, textStyle = style,
            cursorBrush = SolidColor(colors.accentPrimary),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = description },
            decorationBox = { field ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(stringResource(R.string.library_search_placeholder), style = EditorialType.body.copy(fontSize = 15.sp),
                        color = colors.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            }
        )
        LibrarySearchFields(fields, onFieldsChange)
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
    val colors = LirixThemeTokens.colors
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        // Hugs its label (no 58 dp button minimum), so «Треки ▾ · Все ▾ · 8» keeps even gaps; still ≥ 48 dp.
        Row(
            modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
                .clip(RoundedCornerShape(colors.cardCornerRadius.coerceIn(6.dp, 10.dp)))
                .clickable(role = Role.Button) { expanded = true }
                .semantics { stateDescription = labels[selectedIndex] },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                labels[selectedIndex],
                modifier = Modifier.weight(1f, fill = false),
                style = EditorialType.label,
                color = colors.textPrimary
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp),
                tint = colors.textSecondary)
        }
        DropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            containerColor = colors.surfaceCard, border = BorderStroke(1.dp, colors.borderSubtle),
            shape = RoundedCornerShape(colors.cardCornerRadius.coerceIn(8.dp, 14.dp))
        ) {
            labels.forEachIndexed { index, label ->
                DropdownMenuItem(
                    text = { Text(label, style = EditorialText.control, color = colors.textPrimary) },
                    onClick = { expanded = false; onSelect(index) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    trailingIcon = {
                        if (index == selectedIndex) Icon(Icons.Default.Check, contentDescription = null, tint = editorialAccent(colors))
                    }
                )
            }
        }
    }
}
