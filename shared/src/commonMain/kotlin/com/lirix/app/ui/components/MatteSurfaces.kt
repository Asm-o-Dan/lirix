package com.lirix.app.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lirix.app.ui.theme.LirixColors

/** The single easing of the approved mockup: fast start, long soft landing. */
val MatteEasing: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** Bottom of a pressed-in groove: scrubber track, steppers, search and notes fields. */
val LirixColors.recessedSurface: Color get() = if (isDark) fretboardWood else surfaceCard

/** Hairline of the mockup: the text colour at 11–13 %, so it follows every theme. */
val LirixColors.softLine: Color get() = textPrimary.copy(alpha = if (isDark) 0.11f else 0.13f)

/** Background of an active navigation pill or a pressed text button. */
val LirixColors.activePill: Color get() = textPrimary.copy(alpha = if (isDark) 0.13f else 0.11f)

/** A raised matte surface: soft drop shadow and one thin light edge on top. */
fun Modifier.matteRaised(
    colors: LirixColors,
    shape: Shape,
    elevation: Dp = 4.dp,
    color: Color = colors.surfaceElevated
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = if (colors.isDark) 0.9f else 0.35f),
        spotColor = Color.Black.copy(alpha = if (colors.isDark) 0.9f else 0.45f)
    )
    .background(color, shape)
    .border(
        width = 1.dp,
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (colors.isDark) 0.11f else 0.92f),
            0.35f to Color.White.copy(alpha = 0.02f),
            1f to Color.Transparent
        ),
        shape = shape
    )

/** A pressed-in matte groove: the shadow falls from the top edge, a thin light rests on the bottom one. */
fun Modifier.matteRecessed(colors: LirixColors, shape: Shape): Modifier = this
    .clip(shape)
    .background(colors.recessedSurface)
    .drawWithCache {
        val depth = 5.dp.toPx().coerceAtMost(size.height)
        val shade = Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = if (colors.isDark) 0.5f else 0.1f), Color.Transparent),
            endY = depth
        )
        onDrawBehind { drawRect(shade) }
    }
    .border(
        width = 1.dp,
        brush = Brush.verticalGradient(
            0f to Color.Transparent,
            0.6f to Color.Transparent,
            1f to Color.White.copy(alpha = if (colors.isDark) 0.06f else 0.7f)
        ),
        shape = shape
    )

/** Content dissolves at the top and the bottom edge; both are shares of the height. */
fun Modifier.fadingEdges(top: Float = 0f, bottom: Float = 0f): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithCache {
        val mask = Brush.verticalGradient(
            0f to if (top > 0f) Color.Transparent else Color.Black,
            top to Color.Black,
            1f - bottom to Color.Black,
            1f to if (bottom > 0f) Color.Transparent else Color.Black
        )
        onDrawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }

/** The key sinks by a hair while it is held. Animated in the draw phase only. */
@Composable
fun Modifier.mattePress(source: InteractionSource, pressedScale: Float = 0.93f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val depth = animateFloatAsState(if (pressed) 1f else 0f, tween(120, easing = MatteEasing), label = "MattePress")
    return graphicsLayer {
        val scale = 1f - (1f - pressedScale) * depth.value
        scaleX = scale
        scaleY = scale
        translationY = depth.value * 1.dp.toPx()
    }
}
