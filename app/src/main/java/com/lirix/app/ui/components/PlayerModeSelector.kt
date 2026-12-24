package com.lirix.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.ui.NowPlayingMode
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * Clean underlined mode strip (SPEC-REBRAND-01).
 * Equal targets grow with the tallest translated label, including system font scaling (min 48dp).
 */
@Composable
fun PlayerModeSelector(
    selected: NowPlayingMode, onSelect: (NowPlayingMode) -> Unit, modifier: Modifier = Modifier,
    labelSize: TextUnit = 14.sp
) {
    val colors = LirixThemeTokens.colors
    val modes = NowPlayingMode.entries
    val labels = modes.map { stringResource(it.labelRes) }
    val labelStyle = LocalTextStyle.current.merge(MaterialTheme.typography.labelMedium)
        .copy(fontSize = labelSize, lineHeight = (labelSize.value * 1.2f).sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    val textMeasurer = rememberTextMeasurer()
    // One underline that glides to the selected tab; read in the draw phase only.
    val underline = animateFloatAsState(selected.ordinal.toFloat(), tween(220, easing = MatteEasing), label = "ModeUnderline")
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .testTag("player-mode-selector")
            .selectableGroup()
            .drawBehind {
                drawLine(colors.softLine, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                val tabWidth = size.width / modes.size
                val stroke = 2.dp.toPx()
                val logical = underline.value * tabWidth
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - logical - tabWidth else logical
                drawRect(colors.accentPrimary, Offset(left, size.height - stroke), Size(tabWidth, stroke))
            },
        content = {
            modes.forEachIndexed { index, mode ->
                val active = selected == mode
                val color by animateColorAsState(if (active) colors.textPrimary else colors.textMuted, tween(140), label = "ModeLabel")
                Box(
                    Modifier
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(mode) })
                        .padding(horizontal = 3.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(labels[index], modifier = Modifier.fillMaxWidth(), style = labelStyle, color = color)
                }
            }
        }
    ) { measurables, constraints ->
        val horizontalPadding = 3.dp.roundToPx()
        val verticalPadding = 12.dp.roundToPx()
        val targetWidth = (constraints.maxWidth / modes.size).coerceAtLeast(0)
        val labelWidth = (targetWidth - horizontalPadding * 2).coerceAtLeast(0)
        val labelHeight = labels.indices.maxOf { index ->
            textMeasurer.measure(
                text = labels[index],
                style = labelStyle,
                constraints = Constraints(maxWidth = labelWidth)
            ).size.height
        }
        val targetHeight = constraints.constrainHeight(maxOf(48.dp.roundToPx(), labelHeight + verticalPadding * 2))
        val targets = measurables.map { it.measure(Constraints.fixed(targetWidth, targetHeight)) }
        layout(constraints.maxWidth, targetHeight) {
            targets.forEachIndexed { index, target -> target.placeRelative(index * targetWidth, 0) }
        }
    }
}
