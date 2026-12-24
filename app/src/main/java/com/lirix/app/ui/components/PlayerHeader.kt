package com.lirix.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.ui.theme.LirixThemeTokens

/** Corner of every album sleeve, from the mini-player to the player header. */
val SleeveCorner = 9.dp

/** Size of the sleeve in the player header; the flying cover lands on exactly this size. */
val PlayerSleeveSize = 56.dp

/** An album sleeve lying slightly turned on the matte surface: a soft shadow and a thin light edge. */
@Composable
fun AlbumSleeve(
    artUri: String?,
    modifier: Modifier = Modifier,
    size: Dp = PlayerSleeveSize,
    tiltY: Float = -7f,
    tiltX: Float = 3f
) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(SleeveCorner) }
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                rotationY = tiltY
                rotationX = tiltX
                cameraDistance = 9f * density
            }
            .matteRaised(colors, shape, 7.dp)
    ) {
        AlbumArtImage(artUri = artUri, size = size, shape = shape, borderColor = Color.White.copy(alpha = 0.1f))
    }
}

/** `⌄ · ● Из Spotify · синхр. · ⋮`: the source line stays in the true centre of the screen. */
@Composable
internal fun PlayerTopBar(
    caption: String,
    onCollapse: () -> Unit,
    overflow: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    Box(modifier.fillMaxWidth().height(48.dp).padding(horizontal = 6.dp)) {
        IconButton(onClick = onCollapse, modifier = Modifier.align(Alignment.CenterStart).size(48.dp).testTag("player-collapse")) {
            Icon(LirixIcons.ChevronDown, stringResource(R.string.player_collapse), tint = colors.textSecondary, modifier = Modifier.size(22.dp))
        }
        Row(
            Modifier.align(Alignment.Center).padding(horizontal = 52.dp).testTag("player-source"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(Modifier.size(7.dp).background(colors.accentPrimary, CircleShape))
            Text(
                caption,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(Modifier.align(Alignment.CenterEnd)) { overflow() }
    }
}

/** Sleeve, title, «Artist · Album» and the two matte keys: translation and favourite. */
@Composable
internal fun PlayerTrackHeader(
    title: String,
    artistLine: String,
    artist: String,
    albumArtUri: String?,
    onTrackInfo: () -> Unit,
    translationShown: Boolean,
    translationAvailable: Boolean,
    onToggleTranslation: () -> Unit,
    favorite: Boolean,
    favoriteSaving: Boolean,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    sleeveModifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val infoLabel = stringResource(R.string.menu_track_info)
    val trackInfoName = stringResource(R.string.player_track_info_a11y, title, artist)
    Row(
        modifier.fillMaxWidth().padding(start = 18.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier
                .weight(1f)
                .clickable(role = Role.Button, onClickLabel = infoLabel, onClick = onTrackInfo)
                .semantics { contentDescription = trackInfoName },
            verticalAlignment = Alignment.CenterVertically
        ) {
            AlbumSleeve(albumArtUri, sleeveModifier)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f).clearAndSetSemantics {}) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    artistLine,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
                    color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        TranslationKey(translationShown, translationAvailable, onToggleTranslation)
        Spacer(Modifier.width(9.dp))
        FavoriteKey(favorite, !favoriteSaving, onToggleFavorite)
    }
}

/** «А/Я»: shows or hides the translation everywhere it can appear. */
@Composable
private fun TranslationKey(shown: Boolean, available: Boolean, onClick: () -> Unit) {
    val colors = LirixThemeTokens.colors
    val name = stringResource(R.string.player_translation_key)
    val state = stringResource(if (shown) R.string.player_translation_shown else R.string.player_translation_hidden)
    MatteKey(
        onClick = onClick,
        modifier = Modifier.testTag("player-translation-key").semantics {
            contentDescription = name
            stateDescription = state
        }
    ) {
        Text(
            stringResource(R.string.player_translation_glyph),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            color = if (shown && available) colors.accentPrimary else colors.textSecondary,
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics {}
        )
    }
}

@Composable
private fun FavoriteKey(favorite: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = LirixThemeTokens.colors
    val pop = remember { Animatable(1f) }
    var tapped by remember { mutableStateOf(false) }
    // Only the reader's own tap pops the heart, not a track change.
    LaunchedEffect(favorite) {
        if (!tapped) return@LaunchedEffect
        tapped = false
        pop.animateTo(1f, keyframes {
            durationMillis = 280
            1f at 0 using MatteEasing
            1.22f at 112 using MatteEasing
            0.94f at 210 using MatteEasing
        })
    }
    MatteKey(onClick = { tapped = true; onClick() }, enabled = enabled, modifier = Modifier.testTag("player-favorite")) {
        Icon(
            if (favorite) LirixIcons.HeartFilled else LirixIcons.Heart,
            stringResource(if (favorite) R.string.action_remove_favorite else R.string.action_add_favorite),
            tint = if (favorite) colors.accentPrimary else colors.textSecondary,
            modifier = Modifier.size(20.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
        )
    }
}
