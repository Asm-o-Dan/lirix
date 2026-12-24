package com.lirix.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lirix.app.ui.components.AlbumSleeve
import com.lirix.app.ui.components.MatteEasing
import com.lirix.app.ui.components.PlayerSleeveSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Share of the screen height the sheet travels between the mini-player and the full screen. */
internal const val SHEET_TRAVEL = 0.82f
private const val SHEET_MS = 320

/**
 * Where a released sheet goes: a fling decides by its direction ([velocity] in sheet travels per
 * second, positive is up), a slow release by the nearer end.
 */
internal fun sheetOpensOnRelease(progress: Float, velocity: Float): Boolean =
    if (kotlin.math.abs(velocity) > 1.2f) velocity > 0f else progress > 0.6f

/**
 * The player as a sheet over the hub: 0 is the mini-player, 1 is the full screen. Everything that
 * moves reads [progress] in the draw phase, so the player itself is not recomposed on the way.
 */
@Stable
internal class PlayerSheetState(
    initiallyOpen: Boolean,
    private val scope: CoroutineScope,
    private val onOpenChange: (Boolean) -> Unit
) {
    private val animation = Animatable(if (initiallyOpen) 1f else 0f)
    private var job: Job? = null
    private var dragged: Float? = null
    var animate = true

    val progress: Float get() = animation.value

    /** The player is wanted on screen; false from the moment it starts to go away. */
    var isOpen by mutableStateOf(initiallyOpen)
        private set

    /** The player is at least partly on screen and has to exist. */
    val isShown by derivedStateOf { isOpen || animation.value > 0f }

    /** The hub is completely hidden: nothing there has to be drawn, read or refreshed. */
    val coversHub by derivedStateOf { animation.value >= 1f }

    // Places of the two covers inside the scaffold; the cover flies between them.
    var miniCover by mutableStateOf<Rect?>(null)
    var headerCover by mutableStateOf<Rect?>(null)
    val coverIsFlying by derivedStateOf { animation.value > 0f && animation.value < 1f && miniCover != null && headerCover != null }

    fun open() = moveTo(true)
    fun close() = moveTo(false)

    private fun moveTo(open: Boolean) {
        if (isOpen == open && job?.isActive == true) return
        val firstFrame = open && !isShown
        if (firstFrame) headerCover = null
        isOpen = open
        onOpenChange(open)
        job?.cancel()
        job = scope.launch {
            // The player is composed in the first frame; starting the clock after it keeps the flight whole.
            if (firstFrame) repeat(2) { withFrameNanos { } }
            val target = if (open) 1f else 0f
            if (animate) animation.animateTo(target, tween(SHEET_MS, easing = MatteEasing)) else animation.snapTo(target)
        }
    }

    /** Follows the finger; [delta] is a share of the travel, positive is up. */
    fun dragBy(delta: Float) {
        // Several moves may arrive before the first of them is applied: none of them may be lost.
        val target = ((dragged ?: animation.value) + delta).coerceIn(0f, 1f)
        dragged = target
        job?.cancel()
        job = scope.launch { animation.snapTo(target) }
    }

    fun release(velocity: Float) {
        val open = sheetOpensOnRelease(dragged ?: animation.value, velocity)
        dragged = null
        job?.cancel()
        job = null
        moveTo(open)
    }
}

@Composable
internal fun rememberPlayerSheetState(animate: Boolean): PlayerSheetState {
    var open by rememberSaveable { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val state = remember(scope) { PlayerSheetState(open, scope) { open = it } }
    SideEffect { state.animate = animate }
    return state
}

/** Lets the finger pull the sheet down by the part of the player this is put on. */
@Composable
internal fun Modifier.sheetHandle(state: PlayerSheetState): Modifier {
    val travel = remember { floatArrayOf(1f) }
    val drag = rememberDraggableState { delta -> state.dragBy(-delta / travel[0]) }
    val screen = androidx.compose.ui.platform.LocalView.current
    return draggable(
        drag, Orientation.Vertical,
        onDragStarted = { travel[0] = (screen.height * SHEET_TRAVEL).coerceAtLeast(1f) },
        onDragStopped = { velocity -> state.release(-velocity / travel[0]) }
    )
}

/** The sheet itself: rises, grows by a hair and loses its round corners on the way up. */
@Composable
internal fun PlayerSheet(state: PlayerSheetState, modifier: Modifier = Modifier, content: @Composable BoxScope.(sleeve: Modifier) -> Unit) {
    if (!state.isShown) return
    val sheet = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val sleeve = remember(state) {
        Modifier
            .onGloballyPositioned { cover ->
                // Inside the sheet, so its own movement does not count.
                val inside = sheet[0]?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                if (cover.isAttached) state.headerCover = inside.localBoundingBoxOf(cover, clipBounds = false)
            }
            .graphicsLayer { alpha = if (state.coverIsFlying) 0f else 1f }
    }
    DisposableEffect(state) { onDispose { state.headerCover = null } }
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer {
                val rest = 1f - state.progress
                if (rest > 0f) {
                    translationY = size.height * SHEET_TRAVEL * rest
                    val scale = 1f - 0.05f * rest
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    alpha = (state.progress / 0.4f).coerceIn(0f, 1f)
                    shape = RoundedCornerShape((26f * rest).dp)
                    clip = true
                }
            }
            .onGloballyPositioned { sheet[0] = it }
    ) { content(sleeve) }
}

/** The cover on its way between the mini-player and the player header, above both. */
@Composable
internal fun FlyingCover(state: PlayerSheetState, artUri: String?) {
    if (!state.coverIsFlying) return
    AlbumSleeve(
        artUri,
        Modifier.graphicsLayer {
            val from = state.miniCover ?: return@graphicsLayer
            val to = state.headerCover ?: return@graphicsLayer
            val way = state.progress
            transformOrigin = TransformOrigin(0f, 0f)
            translationX = from.left + (to.left - from.left) * way
            translationY = from.top + (to.top - from.top) * way
            val width = from.width + (to.width - from.width) * way
            scaleX = width / size.width
            scaleY = scaleX
        },
        size = PlayerSleeveSize
    )
}

/**
 * Everything inside rests while [paused]: collectors that follow the lifecycle stop, back handlers
 * step aside, but the state stays, so the screen is there at once when it is uncovered.
 */
@Composable
internal fun RestingWhile(paused: Boolean, content: @Composable () -> Unit) {
    val parent = LocalLifecycleOwner.current.lifecycle
    val owner = remember(parent) { RestingLifecycleOwner(parent) }
    DisposableEffect(owner) {
        owner.follow()
        onDispose { owner.finish() }
    }
    SideEffect { owner.paused = paused }
    CompositionLocalProvider(LocalLifecycleOwner provides owner, content = content)
}

private class RestingLifecycleOwner(private val parent: Lifecycle) : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    private val observer = LifecycleEventObserver { _, _ -> update() }
    override val lifecycle: Lifecycle get() = registry

    var paused = false
        set(value) {
            if (field == value) return
            field = value
            update()
        }

    fun follow() = parent.addObserver(observer)

    fun finish() {
        parent.removeObserver(observer)
        if (registry.currentState.isAtLeast(Lifecycle.State.CREATED)) registry.currentState = Lifecycle.State.DESTROYED
    }

    private fun update() {
        val wanted = parent.currentState
        val next = if (paused) minOf(wanted, Lifecycle.State.CREATED) else wanted
        if (registry.currentState == Lifecycle.State.DESTROYED || registry.currentState == next) return
        if (next == Lifecycle.State.DESTROYED && !registry.currentState.isAtLeast(Lifecycle.State.CREATED)) return
        registry.currentState = next
    }
}
