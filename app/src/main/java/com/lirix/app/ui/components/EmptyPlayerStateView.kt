package com.lirix.app.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.LookupPhase
import com.lirix.app.ui.theme.LirixThemeTokens

enum class PlayerEmptyStateType {
    NO_ACTIVE_PLAYER,
    SEARCHING_LYRICS,
    LYRICS_NOT_FOUND,
    /** Karaoke of a song that only has plain words. */
    NO_TIMINGS
}

internal class StateAction(val label: String, val onClick: () -> Unit, val enabled: Boolean = true, val tag: String? = null)

/**
 * The state cards of the approved mockup: a raised tile with an icon, what happened, what can be
 * done about it, and at most two actions of which the first one is solid.
 */
@Composable
fun EmptyPlayerStateView(
    stateType: PlayerEmptyStateType,
    modifier: Modifier = Modifier,
    trackTitle: String? = null,
    trackArtist: String? = null,
    onSearchManual: (() -> Unit)? = null,
    onConnectClick: (() -> Unit)? = null,
    lookupPhase: LookupPhase? = null,
    onRetry: (() -> Unit)? = null,
    searchingChords: Boolean = false,
    onOpenText: (() -> Unit)? = null,
    onStartTapSync: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null
) {
    val song = listOfNotNull(trackTitle?.takeIf { it.isNotBlank() }, trackArtist?.takeIf { it.isNotBlank() }).joinToString(" — ")
    when (stateType) {
        PlayerEmptyStateType.NO_ACTIVE_PLAYER -> StateCard(
            LirixIcons.Library, stringResource(R.string.player_empty_title), stringResource(R.string.player_empty_subtitle), modifier,
            primary = onConnectClick?.let { StateAction(stringResource(R.string.player_empty_connect_pc), it) }
        )

        PlayerEmptyStateType.SEARCHING_LYRICS -> StateCard(
            null,
            stringResource(if (searchingChords) R.string.player_searching_chords_status else R.string.player_searching_lyrics),
            song.ifEmpty { stringResource(if (searchingChords) R.string.player_searching_chords_subtitle else R.string.player_searching_lyrics_subtitle) },
            modifier
        )

        PlayerEmptyStateType.LYRICS_NOT_FOUND -> {
            val offline = lookupPhase == LookupPhase.WaitingForNetwork
            val title = stringResource(when {
                offline -> R.string.lookup_waiting_network
                searchingChords -> R.string.player_chords_lookup_incomplete
                else -> R.string.lookup_incomplete
            })
            val text = when {
                offline -> stringResource(R.string.state_offline_text)
                trackTitle.isNullOrBlank() -> stringResource(R.string.player_lyrics_not_found_subtitle)
                else -> stringResource(R.string.state_not_found_text, trackTitle)
            }
            val retry = onRetry?.let {
                StateAction(stringResource(if (offline) R.string.state_retry else R.string.state_search_again), it,
                    enabled = lookupPhase != LookupPhase.Loading, tag = "lookup-retry")
            }
            // Offline the web search is of no use: what is already saved is.
            val other = if (offline && onOpenLibrary != null) StateAction(stringResource(R.string.state_open_library), onOpenLibrary)
                else onSearchManual?.let { StateAction(stringResource(R.string.player_search_manually), it) }
            StateCard(if (offline) LirixIcons.Offline else LirixIcons.Search, title, text, modifier, retry ?: other, other.takeIf { retry != null }, titleTag = "lookup-status")
        }

        PlayerEmptyStateType.NO_TIMINGS -> StateCard(
            LirixIcons.Clock, stringResource(R.string.state_no_timings_title), stringResource(R.string.state_no_timings_text), modifier,
            primary = onOpenText?.let { StateAction(stringResource(R.string.state_open_text), it, tag = "player-open-text") },
            secondary = onStartTapSync?.let { StateAction(stringResource(R.string.state_sync_by_tap), it, tag = "player-sync-cta") }
        )
    }
}

@Composable
internal fun StateCard(
    icon: ImageVector?,
    title: String,
    text: String,
    modifier: Modifier,
    primary: StateAction? = null,
    secondary: StateAction? = null,
    titleTag: String? = null
) {
    val colors = LirixThemeTokens.colors
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.size(55.dp).matteRaised(colors, remember { RoundedCornerShape(17.dp) }), contentAlignment = Alignment.Center) {
                if (icon != null) Icon(icon, contentDescription = null, tint = colors.accentPrimary, modifier = Modifier.size(24.dp))
                else CircularProgressIndicator(Modifier.size(24.dp), color = colors.accentPrimary, strokeWidth = 2.dp)
            }
            Text(title, (if (titleTag != null) Modifier.testTag(titleTag) else Modifier).widthIn(max = 300.dp),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary, textAlign = TextAlign.Center)
            Text(text, Modifier.widthIn(max = 280.dp),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp), color = colors.textSecondary, textAlign = TextAlign.Center)
            if (primary != null || secondary != null) Column(
                Modifier.widthIn(max = 270.dp).fillMaxWidth().padding(top = 5.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                primary?.let { StateButton(it, solid = true) }
                secondary?.let { StateButton(it, solid = false) }
            }
        }
    }
}

@Composable
private fun StateButton(action: StateAction, solid: Boolean) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(13.dp) }
    val source = remember { MutableInteractionSource() }
    Box(
        (if (action.tag != null) Modifier.testTag(action.tag) else Modifier)
            .fillMaxWidth().heightIn(min = 48.dp)
            .alpha(if (action.enabled) 1f else 0.5f)
            .mattePress(source, pressedScale = 0.97f)
            .matteRaised(colors, shape, color = if (solid) colors.textPrimary else colors.surfaceElevated)
            .clip(shape)
            .clickable(source, LocalIndication.current, action.enabled, role = Role.Button, onClick = action.onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(action.label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = if (solid) FontWeight.SemiBold else FontWeight.Medium),
            color = if (solid) colors.appBackground else colors.textPrimary, textAlign = TextAlign.Center)
    }
}

/** One bounded status/action for an unresolved target, including cached-lyrics chord recovery. */
@Composable
fun LookupRetryStatus(phase: LookupPhase, onRetry: (() -> Unit)?, modifier: Modifier = Modifier, searchingChords: Boolean = false) {
    val tokens = LirixThemeTokens.colors
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(when (phase) {
            LookupPhase.WaitingForNetwork -> if (searchingChords) R.string.player_chords_saved_text_offline else R.string.lookup_waiting_network
            LookupPhase.Loading -> if (searchingChords) R.string.player_searching_chords_status else R.string.player_searching_lyrics
            else -> if (searchingChords) R.string.player_chords_saved_text else R.string.lookup_incomplete
        }), color = tokens.textSecondary, style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center, modifier = Modifier.testTag("lookup-status"))
        if (onRetry != null) TextButton(onClick = onRetry, enabled = phase != LookupPhase.Loading,
            modifier = Modifier.heightIn(min = 48.dp).testTag("lookup-retry")) {
            Text(stringResource(R.string.lookup_retry), style = MaterialTheme.typography.labelLarge)
        }
    }
}
