package com.lirix.app.ui.wrapped

import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.analytics.AnalyticsTimeframe
import com.lirix.app.analytics.ListeningArchetype
import com.lirix.app.analytics.TimeOfDaySlot
import com.lirix.app.feature.share.PosterArtworkLoader
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import java.time.DayOfWeek
import java.time.format.TextStyle
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.cos
import kotlin.math.sin

/**
 * Theme-tinted ambient backdrop: the theme background with two soft accent glows. When [animate]
 * is false (reduced motion) the glows stand still and no infinite transition is started.
 */
@Composable
internal fun WrappedAuroraBackdrop(
    modifier: Modifier = Modifier,
    seed: Float = 0f,
    animate: Boolean,
    baseColor: Color = LirixThemeTokens.colors.appBackground,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val colors = LirixThemeTokens.colors
    val phase = if (animate) {
        val transition = rememberInfiniteTransition(label = "wrapped-aurora")
        transition.animateFloat(
            initialValue = 0f, targetValue = (2 * Math.PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Restart),
            label = "wrapped-aurora-phase"
        )
    } else null
    val alpha = WrappedPalette.blobAlpha(colors)
    Box(
        modifier.drawBehind {
            drawRect(baseColor)
            val t = (phase?.value ?: 0f) + seed * 1.3f
            val radius = size.maxDimension * 0.62f
            val first = Offset(size.width * (0.18f + 0.10f * cos(t)), size.height * (0.16f + 0.06f * sin(t)))
            val second = Offset(size.width * (0.86f + 0.08f * sin(t * 0.8f)), size.height * (0.78f + 0.08f * cos(t * 0.7f)))
            drawCircle(Brush.radialGradient(listOf(colors.accentPrimary.copy(alpha = alpha), Color.Transparent), first, radius), radius, first)
            drawCircle(Brush.radialGradient(listOf(colors.accentSecondary.copy(alpha = alpha), Color.Transparent), second, radius), radius, second)
        },
        content = content
    )
}

private val wrappedArtworkCache = LruCache<String, ImageBitmap>(48)

/** Local cover decoded off the main thread with bounded size; null while loading or when missing. */
@Composable
internal fun rememberWrappedArtwork(uri: String?, size: Dp): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val targetPx = with(LocalDensity.current) { size.roundToPx() }.coerceIn(64, 720)
    val key = uri?.takeIf { it.isNotBlank() }?.let { "$it@$targetPx" }
    var bitmap by remember(key) { mutableStateOf(key?.let { synchronized(wrappedArtworkCache) { wrappedArtworkCache.get(it) } }) }
    LaunchedEffect(key) {
        if (key == null || bitmap != null) return@LaunchedEffect
        val loaded = try {
            PosterArtworkLoader.load(context, uri, targetPx)?.asImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null // A broken or revoked cover falls back to the monogram.
        }
        if (loaded != null) {
            synchronized(wrappedArtworkCache) { wrappedArtworkCache.put(key, loaded) }
            bitmap = loaded
        }
    }
    return bitmap
}

/** Cover art, or a theme-tinted monogram of [title] when there is none. */
@Composable
internal fun WrappedArtwork(
    uri: String?,
    title: String,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    describe: Boolean = false
) {
    val colors = LirixThemeTokens.colors
    val bitmap = rememberWrappedArtwork(uri, size)
    val description = if (describe) stringResource(R.string.wrapped_artwork_cd, title) else null
    val semantic = if (description != null) Modifier.semantics { contentDescription = description } else Modifier
    if (bitmap != null) {
        Image(
            bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(shape).border(1.dp, colors.borderSubtle, shape).then(semantic)
        )
    } else {
        val start = colors.accentPrimary.copy(alpha = 0.72f).compositeOver(colors.surfaceElevated)
        val end = colors.accentSecondary.copy(alpha = 0.72f).compositeOver(colors.surfaceElevated)
        val middle = colors.accentPrimary.copy(alpha = 0.36f).compositeOver(end)
        Box(
            modifier.size(size).clip(shape).background(Brush.linearGradient(listOf(start, end))).then(semantic),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = artworkMonogram(title),
                color = WrappedPalette.onColor(middle),
                fontSize = (size.value * 0.42f).coerceAtLeast(12f).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/** Small rounded label with an optional icon; read as its text. */
@Composable
internal fun WrappedPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    container: Color = LirixThemeTokens.colors.surfaceElevated,
    content: Color = LirixThemeTokens.colors.textPrimary
) {
    val colors = LirixThemeTokens.colors
    Row(
        modifier.clip(RoundedCornerShape(colors.pillCornerRadius)).background(container)
            .heightIn(min = 32.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
        Text(text, style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = content,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun AnalyticsTimeframe.periodLabel(): String = stringResource(when (this) {
    AnalyticsTimeframe.TODAY -> R.string.wrapped_period_today
    AnalyticsTimeframe.WEEK -> R.string.wrapped_period_week
    AnalyticsTimeframe.MONTH -> R.string.wrapped_period_month
    AnalyticsTimeframe.ALL_TIME -> R.string.wrapped_period_all_time
})

@Composable
internal fun AnalyticsTimeframe.shortLabel(): String = stringResource(when (this) {
    AnalyticsTimeframe.TODAY -> R.string.wrapped_period_short_today
    AnalyticsTimeframe.WEEK -> R.string.wrapped_period_short_week
    AnalyticsTimeframe.MONTH -> R.string.wrapped_period_short_month
    AnalyticsTimeframe.ALL_TIME -> R.string.wrapped_period_short_all_time
})

@Composable
internal fun ListeningArchetype.title(): String = stringResource(when (this) {
    ListeningArchetype.NIGHT_OWL, ListeningArchetype.NIGHT_DREAMER -> R.string.wrapped_archetype_night
    ListeningArchetype.LOYAL_REPEATER -> R.string.wrapped_archetype_loyal
    ListeningArchetype.GENRE_NOMAD -> R.string.wrapped_archetype_nomad
    ListeningArchetype.ACOUSTIC_BARD -> R.string.wrapped_archetype_bard
    ListeningArchetype.DAY_WORKER -> R.string.wrapped_archetype_day
    ListeningArchetype.CASUAL_LISTENER -> R.string.wrapped_archetype_casual
    ListeningArchetype.MARATHON_RUNNER -> R.string.wrapped_archetype_marathon
    ListeningArchetype.DISCOVERY_HUNTER -> R.string.wrapped_archetype_explorer
})

/** States the rule of WrappedStatsEngine that selected the archetype; thresholds match the engine. */
@Composable
internal fun ListeningArchetype.reason(): String = when (this) {
    ListeningArchetype.NIGHT_OWL -> stringResource(R.string.wrapped_archetype_night_reason, 35)
    ListeningArchetype.LOYAL_REPEATER -> stringResource(R.string.wrapped_archetype_loyal_reason, 3)
    ListeningArchetype.ACOUSTIC_BARD -> stringResource(R.string.wrapped_archetype_bard_reason)
    ListeningArchetype.GENRE_NOMAD -> stringResource(R.string.wrapped_archetype_nomad_reason)
    ListeningArchetype.DAY_WORKER -> stringResource(R.string.wrapped_archetype_day_reason, 35)
    ListeningArchetype.CASUAL_LISTENER -> stringResource(R.string.wrapped_archetype_casual_reason)
    // Legacy values the engine no longer produces.
    ListeningArchetype.NIGHT_DREAMER, ListeningArchetype.MARATHON_RUNNER,
    ListeningArchetype.DISCOVERY_HUNTER -> stringResource(R.string.wrapped_archetype_generic_reason)
}

@Composable
internal fun TimeOfDaySlot.label(): String = stringResource(when (this) {
    TimeOfDaySlot.NIGHT -> R.string.wrapped_slot_night
    TimeOfDaySlot.MORNING -> R.string.wrapped_slot_morning
    TimeOfDaySlot.AFTERNOON -> R.string.wrapped_slot_afternoon
    TimeOfDaySlot.EVENING -> R.string.wrapped_slot_evening
})

/** Hours of a slot exactly as WrappedStatsEngine assigns them. */
internal fun TimeOfDaySlot.hours(): String = when (this) {
    TimeOfDaySlot.NIGHT -> "00–06"
    TimeOfDaySlot.MORNING -> "06–12"
    TimeOfDaySlot.AFTERNOON -> "12–18"
    TimeOfDaySlot.EVENING -> "18–24"
}

/** Localized weekday for index 0 = Monday, matching WrappedStatsEngine.weeklyActivity order. */
@Composable
internal fun weekdayLabel(index: Int, full: Boolean = false): String {
    val locale = LocalConfiguration.current.locales[0]
    return DayOfWeek.of(index.coerceIn(0, 6) + 1)
        .getDisplayName(if (full) TextStyle.FULL_STANDALONE else TextStyle.SHORT_STANDALONE, locale)
        .replaceFirstChar { it.titlecase(locale) }
}

/** Text colour on a solid accent fill. */
internal fun LirixColors.onAccent(): Color = WrappedPalette.onColor(accentPrimary)
