package com.lirix.app.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lirix.app.ui.theme.AppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object AlbumArtBitmapCache {
    private val lru = object : LruCache<String, ImageBitmap>(64) {}

    fun get(path: String): ImageBitmap? = synchronized(lru) { lru.get(path) }
    fun put(path: String, bitmap: ImageBitmap) {
        synchronized(lru) { lru.put(path, bitmap) }
    }
    fun clear() {
        synchronized(lru) { lru.evictAll() }
    }
}

@Composable
fun rememberAlbumArtBitmap(artUri: String?): ImageBitmap? {
    if (artUri.isNullOrBlank()) return null
    var bitmapState by remember(artUri) { mutableStateOf(AlbumArtBitmapCache.get(artUri)) }

    LaunchedEffect(artUri) {
        if (bitmapState == null) {
            withContext(Dispatchers.IO) {
                try {
                    val cleanPath = artUri.removePrefix("file://")
                    val file = File(cleanPath)
                    if (file.exists() && file.length() > 0L) {
                        val decoded = BitmapFactory.decodeFile(file.absolutePath)
                        val imageBmp = decoded?.asImageBitmap()
                        if (imageBmp != null) {
                            AlbumArtBitmapCache.put(artUri, imageBmp)
                            bitmapState = imageBmp
                        }
                    }
                } catch (e: Exception) {
                    // Игнорируем битые файлы
                }
            }
        }
    }

    return bitmapState
}

@Composable
fun AlbumArtThumbnail(
    artUri: String?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    shape: Shape = RoundedCornerShape(10.dp),
    borderColor: Color = AppColors.BorderSubtle,
    contentDescription: String? = null,
    fallbackIcon: ImageVector = Icons.Default.MusicNote,
    /** Fill of the no-cover placeholder; null keeps the dark AMOLED gradient. */
    fallbackBackground: Brush? = null,
    fallbackTint: Color = AppColors.TextSecondary
) {
    val bitmap = rememberAlbumArtBitmap(artUri)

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
                        listOf(AppColors.SurfaceLevel3, AppColors.SurfaceLevel1, AppColors.AmoledBlack)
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
    borderColor: Color = AppColors.BorderSubtle,
    contentDescription: String? = null,
    fallbackIcon: ImageVector = Icons.Default.MusicNote,
    fallbackBackground: Brush? = null,
    fallbackTint: Color = AppColors.TextSecondary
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
    rememberAlbumArtBitmap(artUri) ?: return null
    return remember(artUri) {
        @Composable {
            // The sheet frames the picture (corner, hairline); the title already names it for TalkBack.
            AlbumArtImage(artUri, size = TrackInfoArtworkSize, shape = RectangleShape, borderColor = Color.Transparent)
        }
    }
}
