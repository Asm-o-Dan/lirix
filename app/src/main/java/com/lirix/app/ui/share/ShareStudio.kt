package com.lirix.app.ui.share

import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.ui.components.EditorialType
import com.lirix.app.ui.components.LirixIcons
import com.lirix.app.ui.components.MatteEasing
import com.lirix.app.ui.components.MatteKey
import com.lirix.app.ui.components.MatteTab
import com.lirix.app.ui.components.MatteTextTabs
import com.lirix.app.ui.components.mattePress
import com.lirix.app.ui.components.matteRaised
import com.lirix.app.ui.components.rememberReducedMotion
import com.lirix.app.ui.components.softLine
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** One picture of the carousel: its [label] under the preview and the canvas that is exported. */
internal class ShareItem(val key: String, val label: String, val picture: @Composable () -> Unit)

/** The quiet action next to the label of the current picture. */
internal class ShareItemAction(val label: String, val tag: String, val onClick: () -> Unit)

/** Where finished pictures go; both return false when it did not work. */
internal interface ShareTarget {
    suspend fun send(images: List<ImageBitmap>): Boolean
    /** Null: the person was asked for a place and nothing has to be reported yet. */
    suspend fun save(image: ImageBitmap): Boolean?
}

/**
 * The one sharing screen of the app: a carousel of finished pictures, shown exactly as they will be
 * sent, with "Save" and "Send" below. [formats] with more than one entry adds a format switch.
 * [allLabel] offers to send every picture at once.
 */
@Composable
internal fun ShareStudio(
    title: String,
    subtitle: String,
    items: List<ShareItem>,
    target: ShareTarget,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    initial: Int = 0,
    formats: List<ShareFormat> = listOf(ShareFormat.STORY),
    allLabel: String? = null,
    action: (Int) -> ShareItemAction? = { null }
) {
    val colors = LirixThemeTokens.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val animate = !rememberReducedMotion()
    val pager = rememberPagerState(initial.coerceIn(0, items.lastIndex.coerceAtLeast(0))) { items.size }
    val current = pager.currentPage.coerceIn(0, items.lastIndex)
    var format by remember { mutableStateOf(formats.first()) }
    var job by remember { mutableStateOf<ShareJob?>(null) }
    val images = remember { mutableListOf<ImageBitmap>() }

    val renderFailed = stringResource(R.string.wrapped_story_share_failed)
    val sendFailed = stringResource(R.string.share_menu_failed_error)
    val saved = stringResource(R.string.share_saved_to_gallery)
    val saveFailed = stringResource(R.string.share_save_failed)
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun start(pages: List<Int>, save: Boolean) {
        if (job != null) return
        images.clear()
        job = ShareJob(pages, format, save)
    }
    fun finish(done: ShareJob) {
        val ready = images.toList()
        images.clear()
        scope.launch {
            try {
                when {
                    ready.size < done.total -> say(renderFailed)
                    done.save -> target.save(ready.first())?.let { say(if (it) saved else saveFailed) }
                    !target.send(ready) -> say(sendFailed)
                }
            } finally {
                job = null
            }
        }
    }

    Box(modifier.fillMaxSize().background(colors.appBackground).semantics { paneTitle = title }.testTag("share-studio")) {
        // Drawn first, so the screen itself covers the picture being rendered.
        job?.let { running ->
            running.pages.firstOrNull()?.let { page ->
                key(running.total, page) {
                    ShareCapture(running.format, onCaptured = { image ->
                        if (image != null) images += image
                        val rest = running.copy(pages = running.pages.drop(1))
                        job = rest
                        if (rest.pages.isEmpty()) finish(rest)
                    }) { items[page].picture() }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().background(colors.appBackground).windowInsetsPadding(shareInsets())) {
            val carousel: @Composable (Modifier) -> Unit = { area ->
                ShareCarousel(items, pager, format, animate, area, onOpen = { action(it)?.onClick?.invoke() })
            }
            val header: @Composable () -> Unit = { StudioHeader(title, subtitle, onClose) }
            val switch: @Composable () -> Unit = {
                if (formats.size > 1) FormatTabs(formats, format, animate) { format = it }
            }
            val controls: @Composable ColumnScope.() -> Unit = {
                PageDots(items.size, current, animate, Modifier.align(Alignment.CenterHorizontally))
                val side = if (allLabel != null) ShareItemAction(allLabel, "share-all") { start(items.indices.toList(), save = false) } else action(current)
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        items[current].label, Modifier.weight(1f).testTag("share-label"), style = EditorialType.serif(19.sp),
                        color = colors.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    side?.let { SideAction(it, enabled = job == null) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StudioButton(
                        stringResource(R.string.share_action_save), LirixIcons.Download, solid = false, busy = job?.save == true,
                        enabled = job == null, onClick = { start(listOf(current), save = true) }, modifier = Modifier.weight(1f).testTag("share-save")
                    )
                    StudioButton(
                        stringResource(R.string.share_action_send), LirixIcons.Share, solid = true, busy = job?.save == false,
                        enabled = job == null, onClick = { start(listOf(current), save = false) }, modifier = Modifier.weight(1.25f).testTag("share-send")
                    )
                }
            }
            if (maxHeight < 480.dp && maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    carousel(Modifier.weight(1f).fillMaxHeight().padding(vertical = 10.dp))
                    Box(Modifier.width(1.dp).fillMaxHeight().background(colors.softLine))
                    Column(Modifier.width(344.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
                        header(); switch(); Spacer(Modifier.height(8.dp)); controls()
                    }
                }
            } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                val column = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 22.dp)
                Column(column) { header(); switch() }
                carousel(Modifier.weight(1f).fillMaxWidth().padding(top = 12.dp, bottom = 6.dp))
                Column(column, content = controls)
            }
        }
    }
}

/** Gesture handles are kept clear as well: MIUI reports a zero navigation inset for them. */
@Composable
internal fun shareInsets(): WindowInsets =
    WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom))

/** Pages still to be rendered, out of [total]. */
private data class ShareJob(val pages: List<Int>, val format: ShareFormat, val save: Boolean, val total: Int = pages.size)

@Composable
private fun StudioHeader(title: String, subtitle: String, onClose: () -> Unit) {
    val colors = LirixThemeTokens.colors
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, Modifier.semantics { heading() }, style = EditorialType.serif(24.sp), color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = EditorialType.body, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MatteKey(onClose, Modifier.testTag("share-close")) {
            Icon(LirixIcons.Close, stringResource(R.string.share_close_cd), tint = colors.textPrimary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun FormatTabs(formats: List<ShareFormat>, selected: ShareFormat, animate: Boolean, onSelect: (ShareFormat) -> Unit) {
    val tabs = formats.map {
        MatteTab(
            stringResource(if (it == ShareFormat.STORY) R.string.share_format_story else R.string.share_format_card), "share-format-${it.name}",
            stringResource(if (it == ShareFormat.STORY) R.string.share_format_story_cd else R.string.share_format_card_cd)
        )
    }
    // Centred like the carousel below them.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { MatteTextTabs(tabs, formats.indexOf(selected), { onSelect(formats[it]) }, animate = animate) }
}

/**
 * The pictures side by side: the current one in full size, its neighbours a little smaller and
 * dimmer. A tap on a neighbour brings it forward, a tap on the current one is passed to [onOpen].
 */
@Composable
private fun ShareCarousel(items: List<ShareItem>, pager: PagerState, format: ShareFormat, animate: Boolean, modifier: Modifier, onOpen: (Int) -> Unit) {
    val colors = LirixThemeTokens.colors
    val scope = rememberCoroutineScope()
    val ratio by animateFloatAsState(format.ratio, if (animate) tween(320, easing = MatteEasing) else snap(), label = "ShareFormat")
    BoxWithConstraints(modifier.testTag("share-carousel"), contentAlignment = Alignment.Center) {
        val width = minOf(maxWidth * 0.78f, maxHeight / ratio, 420.dp)
        val shape = RoundedCornerShape((width.value * 0.055f).coerceIn(8f, 20f).dp)
        HorizontalPager(
            state = pager, modifier = Modifier.fillMaxSize(), pageSize = PageSize.Fixed(width), pageSpacing = 14.dp,
            contentPadding = PaddingValues(horizontal = ((maxWidth - width) / 2).coerceAtLeast(0.dp)), beyondViewportPageCount = 1,
            key = { items[it].key }
        ) { page ->
            val position = stringResource(R.string.share_page_cd, items[page].label, page + 1, items.size)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(width, width * ratio)
                        .graphicsLayer {
                            val away = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceAtMost(1f)
                            scaleX = 1f - 0.07f * away
                            scaleY = scaleX
                            alpha = 1f - 0.5f * away
                        }
                        .shadow(16.dp, shape).clip(shape).background(colors.surfaceElevated)
                        .clickable(remember { MutableInteractionSource() }, indication = null) {
                            if (page == pager.currentPage) onOpen(page)
                            else scope.launch { if (animate) pager.animateScrollToPage(page) else pager.scrollToPage(page) }
                        }
                        .semantics { contentDescription = position }
                        .testTag("share-page-${items[page].key}")
                ) {
                    SharePreview(Modifier.fillMaxSize(), items[page].picture)
                    Box(Modifier.fillMaxSize().border(1.dp, colors.softLine, shape))
                }
            }
        }
    }
}

@Composable
private fun PageDots(count: Int, current: Int, animate: Boolean, modifier: Modifier) {
    val colors = LirixThemeTokens.colors
    val spoken = stringResource(R.string.wrapped_story_step, current + 1, count)
    Row(
        modifier.height(22.dp).semantics(mergeDescendants = true) { stateDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(count) { index ->
            val share by animateFloatAsState(if (index == current) 1f else 0f, if (animate) tween(220, easing = MatteEasing) else snap(), label = "ShareDot")
            Box(Modifier.size(width = 6.dp + 12.dp * share, height = 6.dp).clip(CircleShape)
                .background(androidx.compose.ui.graphics.lerp(colors.textMuted.copy(alpha = 0.45f), colors.textPrimary, share)))
        }
    }
}

@Composable
private fun SideAction(action: ShareItemAction, enabled: Boolean) {
    val colors = LirixThemeTokens.colors
    Row(
        Modifier.clip(RoundedCornerShape(9.dp)).clickable(enabled = enabled, role = Role.Button, onClick = action.onClick)
            .heightIn(min = 48.dp).padding(start = 10.dp).testTag(action.tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(action.label, style = EditorialType.label, color = if (enabled) colors.textSecondary else colors.textMuted, maxLines = 1)
        Icon(LirixIcons.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(15.dp))
    }
}

/** A raised key with an icon and a word; [solid] is the main action. The width never changes while it is [busy]. */
@Composable
internal fun StudioButton(
    text: String,
    icon: ImageVector?,
    solid: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    enabled: Boolean = true
) {
    val colors = LirixThemeTokens.colors
    val source = remember { MutableInteractionSource() }
    val shape = remember { RoundedCornerShape(15.dp) }
    val ink = if (solid) colors.appBackground else colors.textPrimary
    // Large system text needs the room of the icon.
    val roomy = LocalDensity.current.fontScale <= 1.3f
    Row(
        modifier.mattePress(source, 0.97f).matteRaised(colors, shape, color = if (solid) colors.textPrimary else colors.surfaceElevated).clip(shape)
            .clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp).padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null && (roomy || busy)) Box(Modifier.size(ICON), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(17.dp), color = ink, strokeWidth = 2.dp)
            else Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(ICON))
        }
        Text(text, style = EditorialType.label.copy(fontSize = 15.sp, lineHeight = 19.sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val ICON: Dp = 19.dp
