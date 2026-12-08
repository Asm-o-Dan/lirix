package com.lirix.app.ui.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.theme.LiterataFontFamily

/** Type scale of the Wrapped posters: heavy tabular numerals, uppercase micro labels, serif titles. */
internal object WrappedType {
    fun numeral(size: TextUnit): TextStyle = TextStyle(
        fontFamily = GolosTextFontFamily, fontWeight = FontWeight.Black, fontSize = size,
        lineHeight = size * 1.04f, letterSpacing = (-0.035).em, fontFeatureSettings = "tnum"
    )

    val micro = TextStyle(
        fontFamily = GolosTextFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp,
        lineHeight = 13.sp, letterSpacing = 1.3.sp
    )

    val kicker = TextStyle(
        fontFamily = GolosTextFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp,
        lineHeight = 15.sp, letterSpacing = 2.sp
    )

    fun serif(size: TextUnit, weight: FontWeight = FontWeight.Bold): TextStyle = TextStyle(
        fontFamily = LiterataFontFamily, fontWeight = weight, fontSize = size, lineHeight = size * 1.16f
    )

    fun scaled(style: TextStyle, scale: Float): TextStyle = if (scale >= 1f) style else style.copy(
        fontSize = style.fontSize * scale,
        lineHeight = if (style.lineHeight.isSpecified) style.lineHeight * scale else style.lineHeight
    )
}

/**
 * One line of text that shrinks (down to [minScale]) instead of being cut with an ellipsis.
 * The size is chosen for [fitTo], so a counting number keeps one size while it runs.
 */
@Composable
internal fun FitText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fitTo: String = text,
    minScale: Float = 0.6f,
    textAlign: TextAlign? = null
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxWidth = constraints.maxWidth
        val scale = remember(fitTo, style, maxWidth, minScale) { fitScale(measurer, fitTo, style, maxWidth, minScale) }
        Text(
            text, style = WrappedType.scaled(style, scale), color = color, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Clip, textAlign = textAlign,
            modifier = if (textAlign != null) Modifier.fillMaxWidth() else Modifier
        )
    }
}

/**
 * Largest scale (1, 0.96, 0.92 …, never below [minScale]) at which [text] fits on one line in
 * [maxWidth] px. Shared by [FitText] and the layout tests that prove labels are never cut.
 */
internal fun fitScale(measurer: TextMeasurer, text: String, style: TextStyle, maxWidth: Int, minScale: Float): Float {
    if (maxWidth == Constraints.Infinity) return 1f
    var candidate = 1f
    while (candidate > minScale &&
        measurer.measure(text, WrappedType.scaled(style, candidate), maxLines = 1, softWrap = false).size.width > maxWidth
    ) candidate -= 0.04f
    return candidate.coerceAtLeast(minScale)
}

/** Section kicker: a short accent rule and spaced uppercase type; a heading for TalkBack. */
@Composable
internal fun WrappedKicker(text: String, modifier: Modifier = Modifier, color: Color = LirixThemeTokens.colors.textPrimary) {
    val colors = LirixThemeTokens.colors
    Row(modifier.semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 18.dp, height = 3.dp).background(WrappedPalette.displayAccent(colors)))
        Spacer(Modifier.width(10.dp))
        Text(text.uppercase(), style = WrappedType.kicker, color = color, maxLines = 2)
    }
}

/** Full-width 1 dp rule. */
@Composable
internal fun HairlineRule(modifier: Modifier = Modifier, color: Color = LirixThemeTokens.colors.textPrimary.copy(alpha = 0.22f)) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

/** A figure of a metric lockup: [value] with an optional small [unit], an uppercase [label] and the phrase TalkBack reads. */
data class WrappedMetricSpec(val value: String, val label: String, val spoken: String, val unit: String? = null)

/** Oversized tabular figure over an uppercase micro label; read as [WrappedMetricSpec.spoken]. */
@Composable
internal fun WrappedMetric(
    spec: WrappedMetricSpec,
    modifier: Modifier = Modifier,
    valueSize: TextUnit = 34.sp,
    valueColor: Color = LirixThemeTokens.colors.textPrimary,
    labelColor: Color = LirixThemeTokens.colors.textPrimary
) {
    Column(modifier.clearAndSetSemantics { contentDescription = spec.spoken }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            FitText(spec.value, WrappedType.numeral(valueSize), valueColor, Modifier.weight(1f, fill = spec.unit == null), minScale = 0.5f)
            if (spec.unit != null) {
                Spacer(Modifier.width(4.dp))
                Text(spec.unit, style = WrappedType.micro.copy(letterSpacing = 0.4.sp), color = labelColor, maxLines = 1,
                    modifier = Modifier.padding(bottom = 6.dp))
            }
        }
        Text(spec.label.uppercase(), style = WrappedType.micro, color = labelColor, maxLines = 2)
    }
}

/** A hairline-ruled strip of metric lockups separated by vertical hairlines. */
@Composable
internal fun WrappedMetricStrip(
    specs: List<WrappedMetricSpec>,
    modifier: Modifier = Modifier,
    valueSize: TextUnit = 32.sp,
    leadColor: Color = WrappedPalette.displayAccent(LirixThemeTokens.colors)
) {
    if (specs.isEmpty()) return
    val colors = LirixThemeTokens.colors
    val rule = colors.textPrimary.copy(alpha = 0.22f)
    Column(modifier.fillMaxWidth()) {
        HairlineRule(color = rule)
        Row(Modifier.fillMaxWidth()) {
            specs.forEachIndexed { index, spec ->
                WrappedMetric(
                    spec, valueSize = valueSize, valueColor = if (index == 0) leadColor else colors.textPrimary,
                    modifier = Modifier.weight(1f)
                        .drawBehind {
                            if (index > 0) {
                                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - 0.5f else 0.5f
                                drawLine(rule, Offset(x, 10.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
                            }
                        }
                        .padding(start = if (index > 0) 12.dp else 0.dp, end = 6.dp, top = 12.dp)
                )
            }
        }
    }
}

/**
 * [name] at its natural width (at most [maxNameFraction] of the row, so it can ellipsize) followed
 * by a dotted leader that fills the rest, table-of-contents style. Mirrors in RTL.
 */
@Composable
internal fun LeaderLine(modifier: Modifier = Modifier, gap: Dp = 8.dp, maxNameFraction: Float = 0.78f, name: @Composable () -> Unit) {
    Layout(content = { name(); DotLeader() }, modifier = modifier) { measurables, constraints ->
        val gapPx = gap.roundToPx()
        val width = constraints.maxWidth
        val label = measurables[0].measure(Constraints(maxWidth = (width * maxNameFraction).toInt()))
        val leaderWidth = (width - label.width - gapPx * 2).coerceAtLeast(0)
        val leader = measurables[1].measure(Constraints.fixedWidth(leaderWidth))
        val height = maxOf(label.height, leader.height).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            label.placeRelative(0, (height - label.height) / 2)
            leader.placeRelative(label.width + gapPx, (height - leader.height) / 2)
        }
    }
}

/** Dotted leader between a name and its value, like a table of contents. */
@Composable
internal fun DotLeader(modifier: Modifier = Modifier, color: Color = LirixThemeTokens.colors.textPrimary.copy(alpha = 0.35f)) {
    Canvas(modifier.height(8.dp)) {
        drawLine(
            color, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1.4.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.4.dp.toPx(), 4.dp.toPx())),
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )
    }
}
