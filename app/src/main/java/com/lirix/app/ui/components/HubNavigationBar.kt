package com.lirix.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.ui.AppTab
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixThemeTokens

/** Bottom navigation of the mockup: three places under one hairline, a pill behind the current icon. */
@Composable
internal fun HubNavigationBar(
    current: AppTab,
    onSelect: (AppTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .fillMaxWidth()
            .background(colors.appBackground)
            .drawBehind { drawLine(colors.softLine, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
            .navigationBarsPadding()
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().selectableGroup()) {
            AppTab.hub.forEach { tab ->
                val active = tab == current
                val pill by animateColorAsState(if (active) colors.activePill else Color.Transparent, tween(160), label = "NavPill")
                val ink by animateColorAsState(if (active) colors.textPrimary else colors.textMuted, tween(160), label = "NavInk")
                Column(
                    Modifier
                        .weight(1f)
                        .selectable(active, remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                            if (!active) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(tab)
                            }
                        }
                        .testTag("nav-${tab.route}")
                        .heightIn(min = 58.dp)
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                ) {
                    Box(Modifier.size(width = 58.dp, height = 29.dp).clip(CircleShape).background(pill), contentAlignment = Alignment.Center) {
                        Icon(tab.icon, contentDescription = null, tint = ink, modifier = Modifier.size(21.dp))
                    }
                    Text(stringResource(tab.titleRes), style = labelStyle, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val labelStyle = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
