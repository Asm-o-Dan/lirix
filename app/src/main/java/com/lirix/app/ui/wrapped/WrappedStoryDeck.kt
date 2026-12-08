package com.lirix.app.ui.wrapped

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.components.rememberReducedMotion
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.abs

/** Immutable data of one story session, captured when the deck opens so live updates cannot reshuffle it. */
data class WrappedStoryContent(
    val timeframe: AnalyticsTimeframe,
    val periodLabel: String,
    val stats: WrappedStats,
    val sound: SoundSummary?,
    val metadataEnabled: Boolean,
    val slides: List<WrappedStorySlide>
) {
    companion object {
        /** Null when real data cannot fill a single story. */
        fun of(timeframe: AnalyticsTimeframe, periodLabel: String, stats: WrappedStats?, sound: SoundSummary?, metadataEnabled: Boolean): WrappedStoryContent? {
            val slides = WrappedStoryPlanner.plan(stats, sound, metadataEnabled)
            if (stats == null || slides.isEmpty()) return null
            return WrappedStoryContent(timeframe, periodLabel, stats, sound, metadataEnabled, slides)
        }
    }
}

/**
 * [animate]: entrances, glows and transitions run. [autoAdvance]: slides advance on a timer.
 * [accessibleControls]: visible previous/next buttons for screen-reader users.
 */
data class WrappedStoryMotion(val animate: Boolean, val autoAdvance: Boolean, val accessibleControls: Boolean)

/** Reduced motion stops animation and the timer; TalkBack stops the timer and shows explicit controls. */
@Composable
fun rememberWrappedStoryMotion(): WrappedStoryMotion {
    val reduced = rememberReducedMotion()
    val touchExploration = rememberTouchExplorationEnabled()
    return remember(reduced, touchExploration) {
        WrappedStoryMotion(animate = !reduced, autoAdvance = !reduced && !touchExploration, accessibleControls = touchExploration)
    }
}

@Composable
private fun rememberTouchExplorationEnabled(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var enabled by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}

/** Full-screen host; back and the close button dismiss it. */
@Composable
fun WrappedStoryDialog(
    content: WrappedStoryContent,
    onClose: () -> Unit,
    onShare: () -> Unit,
    motion: WrappedStoryMotion = rememberWrappedStoryMotion()
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)
    ) {
        WrappedStoryDeck(content, onClose = onClose, onShare = onShare, modifier = Modifier.fillMaxSize(), motion = motion)
    }
}

private const val HOLD_MS = 280L

@Composable
fun WrappedStoryDeck(
    content: WrappedStoryContent,
    onClose: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
    motion: WrappedStoryMotion = rememberWrappedStoryMotion(),
    slideDurationMs: Long = STORY_SLIDE_MS
) {
    val colors = LirixThemeTokens.colors
    val slides = content.slides
    var navigation by remember(content) { mutableStateOf(StoryNavigation.start(slides.size)) }
    var progress by remember(content) { mutableFloatStateOf(0f) }
    var direction by remember { mutableIntStateOf(1) }
    var holding by remember { mutableStateOf(false) }
    var userPaused by remember { mutableStateOf(false) }
    val paused = holding || userPaused
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    var cycle by remember { mutableIntStateOf(0) }

    fun goTo(target: StoryNavigation) {
        if (target.index == navigation.index) {
            // "Previous" on the first slide replays it; "next" on the last one changes nothing.
            if (target.isFirst && navigation.isFirst) { progress = 0f; cycle++ }
            return
        }
        direction = if (target.index > navigation.index) 1 else -1
        navigation = target
        progress = 0f
    }
    val next = { goTo(navigation.next()) }
    val previous = { goTo(navigation.previous()) }
    val currentNext by rememberUpdatedState(next)
    val currentPrevious by rememberUpdatedState(previous)
    val currentClose by rememberUpdatedState(onClose)

    // Frame-clock timer: linear, resumes where it paused, independent of the animator duration scale.
    LaunchedEffect(navigation.index, cycle, paused, motion.autoAdvance, slideDurationMs) {
        if (!motion.autoAdvance || paused || progress >= 1f) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (progress < 1f) {
            val now = withFrameMillis { it }
            progress = advanceStoryProgress(progress, now - last, slideDurationMs)
            last = now
        }
        if (!navigation.isLast) currentNext()
    }

    val stepLabel = stringResource(R.string.wrapped_story_step, navigation.index + 1, slides.size)
    val pausedLabel = stringResource(R.string.wrapped_story_paused)
    val regionLabel = stringResource(R.string.wrapped_story_region_cd, navigation.index + 1, slides.size)
    val nextLabel = stringResource(R.string.wrapped_story_next)
    val previousLabel = stringResource(R.string.wrapped_story_previous)
    val touchSlop = LocalViewConfiguration.current.touchSlop

    Box(modifier.background(colors.appBackground).testTag("wrapped-story-deck")) {
        // Gesture surface: tap zones, hold to pause, horizontal swipe, swipe down to close.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(isRtl, touchSlop) {
                    val swipePx = 56.dp.toPx()
                    val closePx = 120.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        holding = true
                        var last = down.position
                        var upTime = down.uptimeMillis
                        var consumedByChild = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) consumedByChild = true
                                last = change.position
                                upTime = change.uptimeMillis
                                if (change.changedToUp() || !change.pressed) break
                            }
                        } finally {
                            holding = false
                        }
                        if (consumedByChild) return@awaitEachGesture
                        val dx = last.x - down.position.x
                        val dy = last.y - down.position.y
                        when {
                            abs(dx) > swipePx && abs(dx) > abs(dy) -> {
                                val forward = if (isRtl) dx > 0 else dx < 0
                                if (forward) currentNext() else currentPrevious()
                            }
                            dy > closePx && dy > abs(dx) -> currentClose()
                            abs(dx) <= touchSlop && abs(dy) <= touchSlop && upTime - down.uptimeMillis < HOLD_MS ->
                                when (storyTapZone(down.position.x, size.width.toFloat(), isRtl)) {
                                    StoryTapZone.PREVIOUS -> currentPrevious()
                                    StoryTapZone.NEXT -> currentNext()
                                }
                        }
                    }
                }
                .semantics {
                    paneTitle = regionLabel
                    stateDescription = if (paused) pausedLabel else stepLabel
                    customActions = listOf(
                        CustomAccessibilityAction(nextLabel) { currentNext(); true },
                        CustomAccessibilityAction(previousLabel) { currentPrevious(); true }
                    )
                }
                .testTag("wrapped-story-surface")
        ) {
            AnimatedContent(
                targetState = navigation.index,
                transitionSpec = {
                    if (!motion.animate) EnterTransition.None togetherWith ExitTransition.None
                    else {
                        val sign = if (isRtl) -direction else direction
                        (slideInHorizontally(tween(420)) { it / 3 * sign } + fadeIn(tween(420))) togetherWith
                            (slideOutHorizontally(tween(320)) { -it / 4 * sign } + fadeOut(tween(260)))
                    }
                },
                label = "wrapped-story-slide",
                modifier = Modifier.fillMaxSize()
            ) { index ->
                // Each slide brings its own backdrop, so the atmosphere changes with the slide.
                WrappedSlideStage(slides[index], content, motion.animate) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val insets = WindowInsets.safeDrawing.asPaddingValues()
                        val top = 92.dp
                        val bottom = if (motion.accessibleControls) 96.dp else 32.dp
                        // A slide fills the screen like a poster; taller content scrolls.
                        val poster = (maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding() - top - bottom).coerceAtLeast(0.dp)
                        Column(
                            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                                .verticalScroll(rememberScrollState())
                                .padding(start = 24.dp, end = 24.dp, top = top, bottom = bottom)
                        ) {
                            WrappedStorySlideContent(
                                slide = slides[index], content = content, animate = motion.animate,
                                onShare = onShare, onReplay = { goTo(navigation.restart()) },
                                modifier = Modifier.heightIn(min = poster)
                            )
                        }
                    }
                }
            }
        }

        // Chrome overlay: progress segments and header.
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                slides.indices.forEach { segment ->
                    val fill = storySegmentFill(segment, navigation.index, if (motion.autoAdvance) progress else 1f)
                    Box(
                        Modifier.weight(1f).height(3.dp).clip(CircleShape).background(colors.textPrimary.copy(alpha = 0.25f))
                            .clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo(fill, 0f..1f); testTag = "wrapped-story-segment-$segment" }
                    ) {
                        Box(Modifier.fillMaxWidth(fill).height(3.dp).background(colors.textPrimary))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(content.periodLabel, style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.Bold), color = colors.textPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (paused) pausedLabel else stepLabel, style = LirixMobileTypography.labelMedium, color = colors.textPrimary,
                        maxLines = 1, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("wrapped-story-status")
                    )
                }
                if (motion.autoAdvance) {
                    IconButton(onClick = { userPaused = !userPaused }, modifier = Modifier.size(48.dp).testTag("wrapped-story-pause")) {
                        Icon(
                            if (userPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = stringResource(if (userPaused) R.string.wrapped_story_resume_cd else R.string.wrapped_story_pause_cd),
                            tint = colors.textPrimary
                        )
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp).testTag("wrapped-story-close")) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.wrapped_story_close_cd), tint = colors.textPrimary)
                }
            }
        }

        if (motion.accessibleControls) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = previous, enabled = !navigation.isFirst, modifier = Modifier.size(48.dp).clip(CircleShape)
                    .background(colors.textPrimary.copy(alpha = 0.10f)).testTag("wrapped-story-previous")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = previousLabel, tint = colors.textPrimary)
                }
                IconButton(onClick = next, enabled = !navigation.isLast, modifier = Modifier.size(48.dp).clip(CircleShape)
                    .background(colors.textPrimary.copy(alpha = 0.10f)).testTag("wrapped-story-next")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = nextLabel, tint = colors.textPrimary)
                }
            }
        }
    }
}
