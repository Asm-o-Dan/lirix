package com.lirix.app.ui.share

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lirix.app.R
import com.lirix.app.feature.share.ShareManager
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.components.EditorialType
import com.lirix.app.ui.components.MatteEasing
import com.lirix.app.ui.components.rememberReducedMotion
import com.lirix.app.ui.displayArtist
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.wrapped.WrappedStoryContent
import com.lirix.app.ui.wrapped.WrappedStoryPicture
import com.lirix.app.ui.wrapped.title
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Song cards of the player. [quoteFirst] opens the carousel on the lines being sung. */
@Composable
internal fun SongShareDialog(track: TrackEntity, durationMs: Long, lyrics: QuotableLyrics, quoteFirst: Boolean, onClose: () -> Unit) {
    val artist = displayArtist(track.artist, stringResource(R.string.unknown_artist))
    val art = rememberSongCardArt(track.albumArtUri)
    ShareWindow(onClose) {
        SongShareStudio(
            SongCardText(track.title, artist, durationMs), art, lyrics, quoteFirst,
            rememberShareTarget("Lirix — ${track.title}", stringResource(R.string.share_song_chooser)), onClose
        )
    }
}

/** The stories of «Итоги» as pictures: one of them or all at once. */
@Composable
internal fun StoriesShareDialog(content: WrappedStoryContent, onClose: () -> Unit) {
    ShareWindow(onClose) {
        ShareStudio(
            title = stringResource(R.string.wrapped_share_short),
            subtitle = stringResource(R.string.share_stories_subtitle, content.periodLabel),
            items = content.slides.map { slide -> ShareItem(slide.name, slide.title()) { WrappedStoryPicture(slide, content) } },
            target = rememberShareTarget("Lirix — ${content.periodLabel}", stringResource(R.string.wrapped_story_share_chooser)),
            onClose = onClose,
            allLabel = if (content.slides.size > 1) stringResource(R.string.share_all_stories, content.slides.size) else null
        )
    }
}

@Composable
private fun ShareWindow(onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false), content)
}

@Composable
internal fun SongShareStudio(
    song: SongCardText,
    art: SongCardArt,
    lyrics: QuotableLyrics,
    quoteFirst: Boolean,
    target: ShareTarget,
    onClose: () -> Unit
) {
    val styles = remember(lyrics) { SongCardStyle.available(lyrics.lines.isNotEmpty()) }
    var chosen by remember(lyrics) { mutableStateOf(LyricQuote.around(lyrics.current, lyrics.lines.size)) }
    var picking by remember { mutableStateOf(false) }
    val text = song.copy(quote = lyrics.lines.slice(chosen))
    val pick = ShareItemAction(stringResource(R.string.share_pick_lines), "share-pick-lines") { picking = true }
    Box(Modifier.fillMaxSize()) {
        ShareStudio(
            title = stringResource(R.string.wrapped_share_short),
            subtitle = "${song.title} — ${song.artist}",
            items = styles.map { style -> ShareItem(style.name, stringResource(style.label)) { SongCard(style, text, art) } },
            target = target, onClose = onClose,
            initial = if (quoteFirst) styles.indexOf(SongCardStyle.LINES).coerceAtLeast(0) else 0,
            formats = ShareFormat.entries,
            action = { page -> pick.takeIf { styles[page] == SongCardStyle.LINES } }
        )
        val still = rememberReducedMotion()
        AnimatedVisibility(
            picking,
            enter = if (still) EnterTransition.None else fadeIn(tween(160)) + slideInVertically(tween(260, easing = MatteEasing)) { it / 12 },
            exit = if (still) ExitTransition.None else fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 16 }
        ) {
            LinePicker(lyrics.lines, chosen, onToggle = { chosen = LyricQuote.toggle(chosen, it) }, onDone = { picking = false })
        }
    }
}

/** The whole song as a page; the chosen passage is bright and marked, a tap changes it. */
@Composable
private fun LinePicker(lines: List<String>, chosen: IntRange, onToggle: (Int) -> Unit, onDone: () -> Unit) {
    val colors = LirixThemeTokens.colors
    val title = stringResource(R.string.share_pick_lines)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (chosen.first - 3).coerceAtLeast(0))
    BackHandler(onBack = onDone)
    Box(
        Modifier.fillMaxSize().background(colors.appBackground).windowInsetsPadding(shareInsets()).semantics { paneTitle = title },
        contentAlignment = Alignment.TopCenter
    ) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            // Same height and place as the header of the studio, so the title does not jump.
            Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 12.dp).heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
                Text(title, Modifier.semantics { heading() }, style = EditorialType.serif(24.sp), color = colors.textPrimary)
                Text(stringResource(R.string.share_pick_lines_hint, LyricQuote.MAX_LINES), style = EditorialType.body, color = colors.textSecondary)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("share-lines"), list, contentPadding = PaddingValues(vertical = 6.dp)) {
                itemsIndexed(lines) { index, line ->
                    val active = index in chosen
                    Row(
                        Modifier.fillMaxWidth().toggleable(active, role = Role.Checkbox) { onToggle(index) }.heightIn(min = 48.dp)
                            .drawBehind {
                                // The marks of neighbouring lines touch, so the passage reads as one piece.
                                if (active) drawRect(colors.accentPrimary, Offset(if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - 25.dp.toPx() else 22.dp.toPx(), 0f), Size(3.dp.toPx(), size.height))
                            }
                            .padding(start = 38.dp, end = 22.dp, top = 9.dp, bottom = 9.dp).testTag("share-line-$index"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(line, style = EditorialType.serif(19.sp, FontWeight.Medium).copy(lineHeight = 26.sp), color = if (active) colors.textPrimary else colors.textMuted)
                    }
                }
            }
            StudioButton(
                stringResource(R.string.share_pick_lines_done), icon = null, solid = true, onClick = onDone,
                modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 14.dp).testTag("share-lines-done")
            )
        }
    }
}

/** System share sheet and gallery; below Android 10 the person picks the file, so no storage permission is needed. */
@Composable
private fun rememberShareTarget(name: String, chooserTitle: String): ShareTarget {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf<ImageBitmap?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val image = waiting
        waiting = null
        if (uri != null && image != null) saveTo(scope, context, image, uri)
    }
    return remember(context, name, chooserTitle) {
        object : ShareTarget {
            override suspend fun send(images: List<ImageBitmap>) =
                ShareManager.shareImages(context, images.map { it.asAndroidBitmap() }, chooserTitle)

            override suspend fun save(image: ImageBitmap): Boolean? {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return ShareManager.saveToGallery(context, image.asAndroidBitmap(), name)
                waiting = image
                return try {
                    picker.launch("${ShareManager.fileName(name)}.png")
                    null
                } catch (_: android.content.ActivityNotFoundException) {
                    waiting = null
                    false
                }
            }
        }
    }
}

private fun saveTo(scope: CoroutineScope, context: Context, image: ImageBitmap, uri: Uri) {
    scope.launch {
        val text = try {
            ShareManager.saveBitmap(context, image.asAndroidBitmap(), uri)
            R.string.share_saved_to_gallery
        } catch (e: java.io.IOException) {
            R.string.share_save_failed
        } catch (e: IllegalStateException) {
            if (e is kotlin.coroutines.cancellation.CancellationException) throw e
            R.string.share_save_failed
        }
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    }
}
