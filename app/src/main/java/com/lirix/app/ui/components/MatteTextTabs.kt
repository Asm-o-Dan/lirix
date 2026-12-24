package com.lirix.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.floor

/** One tab of [MatteTextTabs]: [description] is read instead of a label that is short for the eye only. */
data class MatteTab(val label: String, val tag: String, val description: String? = null)

/**
 * The text tabs of the mockup («Неделя / Месяц / Всё», the library filters): every tab is as wide
 * as its word and one accent underline glides between them. Targets are never lower than 48 dp.
 */
@Composable
fun MatteTextTabs(
    tabs: List<MatteTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    horizontalPadding: Dp = 8.dp
) {
    val colors = LirixThemeTokens.colors
    val underline = animateFloatAsState(
        selectedIndex.coerceAtLeast(0).toFloat(), if (animate) tween(220, easing = MatteEasing) else snap(), label = "TabUnderline"
    )
    // Left edge and width of every tab, written by the layout and read when the underline is drawn.
    var edges by remember { mutableStateOf<List<Pair<Int, Int>>>(emptyList()) }
    Layout(
        modifier = modifier.selectableGroup().drawBehind {
            val known = edges
            if (known.isEmpty() || selectedIndex < 0) return@drawBehind
            val at = underline.value.coerceIn(0f, known.lastIndex.toFloat())
            val from = known[floor(at).toInt()]
            val to = known[(floor(at).toInt() + 1).coerceAtMost(known.lastIndex)]
            val share = at - floor(at)
            val stroke = 2.dp.toPx()
            drawRect(
                colors.accentPrimary,
                Offset(from.first + (to.first - from.first) * share, size.height - stroke),
                Size(from.second + (to.second - from.second) * share, stroke)
            )
        },
        content = {
            tabs.forEachIndexed { index, tab ->
                val active = index == selectedIndex
                val color by animateColorAsState(
                    if (active) colors.textPrimary else colors.textMuted, if (animate) tween(140) else snap(), label = "TabLabel"
                )
                Box(
                    Modifier
                        .selectable(selected = active, role = Role.Tab) { if (!active) onSelect(index) }
                        .then(if (tab.description != null) Modifier.semantics { contentDescription = tab.description } else Modifier)
                        .testTag(tab.tag)
                        .padding(horizontal = horizontalPadding),
                    contentAlignment = Alignment.Center
                ) { Text(tab.label, style = tabStyle, color = color, maxLines = 1, softWrap = false) }
            }
        }
    ) { measurables, constraints ->
        val target = Constraints(minHeight = 48.dp.roundToPx())
        val placeables = measurables.map { it.measure(target) }
        val width = placeables.sumOf { it.width }.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = placeables.maxOfOrNull { it.height } ?: 0
        var x = 0
        val measured = placeables.map { tab ->
            val left = if (layoutDirection == LayoutDirection.Rtl) width - x - tab.width else x
            x += tab.width
            left to tab.width
        }
        if (measured != edges) edges = measured
        layout(width, height) {
            placeables.forEachIndexed { index, tab -> tab.place(measured[index].first, (height - tab.height) / 2) }
        }
    }
}

private val tabStyle = TextStyle(
    fontFamily = GolosTextFontFamily, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium
)
