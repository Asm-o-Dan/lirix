package com.lirix.app.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Pixel sizes covers are decoded at: list rows, headers and sleeves, large pictures. */
private val ALBUM_ART_STEPS = intArrayOf(192, 512, 1280)

/** The decoding step for a picture [targetPx] wide; anything larger gets the largest one. */
internal fun albumArtStep(targetPx: Int): Int = ALBUM_ART_STEPS.firstOrNull { it >= targetPx } ?: ALBUM_ART_STEPS.last()

/** Largest power of two that still leaves the shorter side at least [targetPx] (the cover is cropped to a square). */
internal fun albumArtSampleSize(width: Int, height: Int, targetPx: Int): Int {
    var sample = 1
    while (minOf(width, height) / (sample * 2) >= targetPx) sample *= 2
    return sample
}

/**
 * Decoded covers, each at the size it is shown at: a list row must not hold a full-size picture.
 * Bounded by memory, not by their number.
 */
object AlbumArtBitmapCache {
    private val limitBytes = (Runtime.getRuntime().maxMemory() / 8).coerceAtMost(32L * 1024 * 1024).toInt()
    private val lru = object : LruCache<String, ImageBitmap>(limitBytes) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    private fun key(path: String, step: Int) = "$step|$path"

    fun get(path: String, targetPx: Int): ImageBitmap? {
        val step = albumArtStep(targetPx)
        return ALBUM_ART_STEPS.filter { it >= step }.firstNotNullOfOrNull { lru.get(key(path, it)) }
    }

    /** Any decoded size of the cover: something to show while the right one is being read. */
    fun preview(path: String): ImageBitmap? = ALBUM_ART_STEPS.reversed().firstNotNullOfOrNull { lru.get(key(path, it)) }

    fun put(path: String, targetPx: Int, bitmap: ImageBitmap) {
        lru.put(key(path, albumArtStep(targetPx)), bitmap)
    }

    fun clear() = lru.evictAll()
}

/** Reads a cover from the device at the step for [targetPx]; null for a missing or a broken file. */
private fun decodeAlbumArt(artUri: String, targetPx: Int): ImageBitmap? = runCatching {
    val file = File(artUri.removePrefix("file://"))
    if (!file.exists() || file.length() == 0L) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = albumArtSampleSize(bounds.outWidth, bounds.outHeight, albumArtStep(targetPx))
    }
    BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
}.getOrNull()

/** The cover for a picture [size] wide; a smaller cached one stands in while the right one is read. */
@Composable
fun rememberAlbumArtBitmap(artUri: String?, size: Dp): ImageBitmap? {
    if (artUri.isNullOrBlank()) return null
    val targetPx = with(LocalDensity.current) { size.roundToPx() }
    var bitmap by remember(artUri, targetPx) { mutableStateOf(AlbumArtBitmapCache.get(artUri, targetPx) ?: AlbumArtBitmapCache.preview(artUri)) }
    LaunchedEffect(artUri, targetPx) {
        // Another picture of the same cover may have read it since the composition: take that one.
        AlbumArtBitmapCache.get(artUri, targetPx)?.let { bitmap = it; return@LaunchedEffect }
        val decoded = withContext(Dispatchers.IO) { decodeAlbumArt(artUri, targetPx) } ?: return@LaunchedEffect
        AlbumArtBitmapCache.put(artUri, targetPx, decoded)
        bitmap = decoded
    }
    return bitmap
}

@Composable
fun AlbumArtThumbnail(
    artUri: String?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    shape: Shape = RoundedCornerShape(10.dp),
    borderColor: Color = LirixThemeTokens.colors.borderSubtle,
    contentDescription: String? = null,
    fallbackIcon: ImageVector = Icons.Default.MusicNote,
    /** Fill of the no-cover placeholder; null keeps the dark AMOLED gradient. */
    fallbackBackground: Brush? = null,
    fallbackTint: Color = LirixThemeTokens.colors.textSecondary
) {
    val bitmap = rememberAlbumArtBitmap(artUri, size)

    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(shape)
                .border(1.dp, borderColor, shape)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(
                    fallbackBackground ?: Brush.radialGradient(
                        listOf(LirixThemeTokens.colors.surfaceElevated, LirixThemeTokens.colors.surfacePrimary, LirixThemeTokens.colors.appBackground)
                    )
                )
                .border(1.dp, borderColor, shape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = contentDescription,
                tint = fallbackTint,
                modifier = Modifier.size(size * 0.45f)
            )
        }
    }
}

@Composable
fun AlbumArtImage(
    artUri: String?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    shape: Shape = RoundedCornerShape(10.dp),
    borderColor: Color = LirixThemeTokens.colors.borderSubtle,
    contentDescription: String? = null,
    fallbackIcon: ImageVector = Icons.Default.MusicNote,
    fallbackBackground: Brush? = null,
    fallbackTint: Color = LirixThemeTokens.colors.textSecondary
) {
    AlbumArtThumbnail(
        artUri = artUri,
        modifier = modifier,
        size = size,
        shape = shape,
        borderColor = borderColor,
        contentDescription = contentDescription,
        fallbackIcon = fallbackIcon,
        fallbackBackground = fallbackBackground,
        fallbackTint = fallbackTint
    )
}

/**
 * The large cover slot of «Инфо о треке» ([TrackInfoDialog]) for a cover stored on the device, or
 * null when the track has none (blank [artUri]) or its file cannot be decoded — the sheet then
 * shows no picture at all rather than an empty placeholder. Reads only the local file.
 */
@Composable
fun rememberTrackInfoArtwork(artUri: String?): (@Composable () -> Unit)? {
    if (artUri.isNullOrBlank()) return null
    rememberAlbumArtBitmap(artUri, TrackInfoArtworkSize) ?: return null
    return remember(artUri) {
        @Composable {
            // The sheet frames the picture (corner, hairline); the title already names it for TalkBack.
            AlbumArtImage(artUri, size = TrackInfoArtworkSize, shape = RectangleShape, borderColor = Color.Transparent)
        }
    }
}
