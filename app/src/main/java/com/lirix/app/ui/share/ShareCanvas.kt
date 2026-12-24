package com.lirix.app.ui.share

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import kotlin.math.roundToInt

/** A picture is always laid out on a canvas this wide, so the preview and the exported file match. */
internal const val SHARE_CANVAS_WIDTH_DP = 400f

/** Pixel sizes of the exported pictures. */
internal enum class ShareFormat(val widthPx: Int, val heightPx: Int) {
    STORY(1080, 1920),
    CARD(1080, 1350);

    /** Height of the picture for a width of 1. */
    val ratio: Float get() = heightPx.toFloat() / widthPx
}

/** True inside a shareable picture and its preview: interactive controls are left out. */
internal val LocalShareCanvas = staticCompositionLocalOf { false }

/** Shows [content] exactly as it will be exported, scaled to the width of this element. */
@Composable
internal fun SharePreview(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier.clearAndSetSemantics { }) {
        ShareCanvas(constraints.maxWidth, content)
    }
}

@Composable
private fun ShareCanvas(widthPx: Int, content: @Composable () -> Unit) {
    val density = remember(widthPx) { Density(widthPx.coerceAtLeast(1) / SHARE_CANVAS_WIDTH_DP, fontScale = 1f) }
    CompositionLocalProvider(LocalDensity provides density, LocalShareCanvas provides true) {
        Box(Modifier.fillMaxSize(), propagateMinConstraints = true) { content() }
    }
}

/**
 * Renders [content] off-screen in the size of [format] and hands the picture to [onCaptured] (null
 * when rendering failed). Place it beneath an opaque element: it is drawn, but never seen.
 */
@Composable
internal fun ShareCapture(format: ShareFormat, onCaptured: (ImageBitmap?) -> Unit, content: @Composable () -> Unit) {
    val outer = LocalDensity.current
    // Read in the draw phase: flipping it redraws the frame once more, this time also into a bitmap.
    var grab by remember { mutableStateOf(false) }
    val result = remember { arrayOfNulls<ImageBitmap>(1) }
    Box(
        Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
            .requiredSize(with(outer) { format.widthPx.toDp() }, with(outer) { format.heightPx.toDp() })
            .drawWithContent {
                drawContent()
                if (grab && result[0] == null) {
                    // A software canvas: Compose draws child layers straight into it, on devices and in tests alike.
                    val image = ImageBitmap(size.width.roundToInt(), size.height.roundToInt())
                    val screen = drawContext.canvas
                    drawContext.canvas = Canvas(image)
                    try { drawContent() } finally { drawContext.canvas = screen }
                    result[0] = image
                }
            }
            .clearAndSetSemantics { }
    ) { ShareCanvas(format.widthPx, content) }
    val currentOnCaptured by rememberUpdatedState(onCaptured)
    LaunchedEffect(Unit) {
        // Give cover art ~400 ms (in frames, so tests run on the frame clock) to decode, then grab the settled frame.
        val start = withFrameMillis { it }
        while (withFrameMillis { it } - start < 400) { }
        grab = true
        var frames = 0
        while (result[0] == null && frames++ < 30) withFrameMillis { }
        currentOnCaptured(result[0])
    }
}
