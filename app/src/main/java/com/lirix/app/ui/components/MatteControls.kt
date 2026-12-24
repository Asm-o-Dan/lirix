package com.lirix.app.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.ui.theme.LirixThemeTokens

/** Raised square key with a rounded corner; never smaller than the 48 dp touch target. */
@Composable
fun MatteKey(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LirixThemeTokens.colors
    val source = remember { MutableInteractionSource() }
    val shape = remember { RoundedCornerShape(13.dp) }
    Box(
        modifier = modifier
            .size(size)
            .mattePress(source)
            .matteRaised(colors, shape)
            .clip(shape)
            .clickable(source, LocalIndication.current, enabled, onClickLabel, Role.Button, onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/** The light Play / Pause disc: the one solid control of the player and the mini-player. */
@Composable
fun MattePlayDisc(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 60.dp,
    elevation: Dp = 8.dp
) {
    val colors = LirixThemeTokens.colors
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(size)
            .mattePress(source)
            .matteRaised(colors, CircleShape, elevation, colors.textPrimary)
            .clip(CircleShape)
            .clickable(source, LocalIndication.current, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPlaying) LirixIcons.Pause else LirixIcons.Play,
            contentDescription = stringResource(if (isPlaying) R.string.action_pause else R.string.action_play),
            tint = colors.appBackground,
            modifier = Modifier.size(size * 0.38f)
        )
    }
}
