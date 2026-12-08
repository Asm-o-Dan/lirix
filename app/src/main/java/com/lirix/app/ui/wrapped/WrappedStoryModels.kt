package com.lirix.app.ui.wrapped

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.lirix.app.analytics.SoundSummary
import com.lirix.app.analytics.TimeOfDaySlot
import com.lirix.app.analytics.WrappedStats
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.theme.LirixColors
import kotlin.math.roundToInt

/**
 * Pure decisions behind the Wrapped stories and screen: which slides exist, navigation bounds,
 * tap zones, progress segments, rhythm and colour readability. No Compose runtime, no I/O.
 * Intake: .sdd/intake/WRAPPED_STORIES_20261207.md
 */
enum class WrappedStorySlide { HERO, TOP_TRACK, LEADERBOARD, RHYTHM, SOUND, FINALE }

/** Why the sound block can or cannot show figures; mirrors the honest explanations of the screen. */
enum class SoundAvailability { READY, DISABLED, NO_LISTENING, TOO_FEW }

internal fun soundAvailability(summary: SoundSummary, metadataEnabled: Boolean): SoundAvailability = when {
    !summary.isEmpty -> SoundAvailability.READY
    !metadataEnabled && summary.tracksWithData == 0 -> SoundAvailability.DISABLED
    summary.tracksListened == 0 -> SoundAvailability.NO_LISTENING
    else -> SoundAvailability.TOO_FEW
}

/** Same rule the screen always used for its empty state. */
internal fun WrappedStats.hasListening(): Boolean = !(totalListeningTimeMs == 0L && topTracks.isEmpty())

object WrappedStoryPlanner {
    /**
     * Slides that real data can fill. No listening → no stories at all. A slide is never added to
     * show an empty chart; the sound slide may explain missing track data, but is skipped when the
     * summary would claim "no listening" while the period does have listening.
     */
    fun plan(stats: WrappedStats?, sound: SoundSummary?, metadataEnabled: Boolean): List<WrappedStorySlide> {
        if (stats == null || !stats.hasListening()) return emptyList()
        return buildList {
            add(WrappedStorySlide.HERO)
            if (stats.topTracks.isNotEmpty()) add(WrappedStorySlide.TOP_TRACK)
            if (stats.topTracks.size >= 2 || stats.topArtists.size >= 2) add(WrappedStorySlide.LEADERBOARD)
            if (listeningRhythm(stats) != null) add(WrappedStorySlide.RHYTHM)
            if (sound != null && soundAvailability(sound, metadataEnabled) != SoundAvailability.NO_LISTENING) add(WrappedStorySlide.SOUND)
            add(WrappedStorySlide.FINALE)
        }
    }
}

/** Position in a deck of [count] slides; moving past either end keeps the position. */
data class StoryNavigation(val index: Int, val count: Int) {
    init {
        require(count >= 0) { "count must not be negative" }
        require(count == 0 || index in 0 until count) { "index $index outside 0 until $count" }
    }
    val isFirst: Boolean get() = index <= 0
    val isLast: Boolean get() = count == 0 || index >= count - 1
    fun next(): StoryNavigation = if (isLast) this else copy(index = index + 1)
    fun previous(): StoryNavigation = if (isFirst) this else copy(index = index - 1)
    fun restart(): StoryNavigation = copy(index = 0)

    companion object {
        fun start(count: Int) = StoryNavigation(0, count)
    }
}

enum class StoryTapZone { PREVIOUS, NEXT }

/** The start-side 30 % goes back, the rest forward; in right-to-left layouts the start side is the right. */
fun storyTapZone(x: Float, width: Float, isRtl: Boolean): StoryTapZone {
    if (width <= 0f) return StoryTapZone.NEXT
    val fraction = (x / width).coerceIn(0f, 1f)
    val onStartSide = if (isRtl) fraction > 1f - PREVIOUS_ZONE else fraction < PREVIOUS_ZONE
    return if (onStartSide) StoryTapZone.PREVIOUS else StoryTapZone.NEXT
}

/** Fill of the progress segment [segment] while [current] plays at [progress]. */
fun storySegmentFill(segment: Int, current: Int, progress: Float): Float = when {
    segment < current -> 1f
    segment == current -> progress.coerceIn(0f, 1f)
    else -> 0f
}

/** Linear progress after [elapsedMs] of a slide lasting [durationMs]; never moves backwards. */
fun advanceStoryProgress(progress: Float, elapsedMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 1f
    return (progress + elapsedMs.coerceAtLeast(0L).toFloat() / durationMs).coerceIn(0f, 1f)
}

const val STORY_SLIDE_MS = 7_000L
private const val PREVIOUS_ZONE = 0.3f

/** Time-of-day shares and weekly levels of a period, or null when no session carries a start time. */
data class ListeningRhythm(
    /** All four slots in [TimeOfDaySlot] order; shares are the engine's fractions of sessions. */
    val slots: List<Pair<TimeOfDaySlot, Float>>,
    val dominantSlot: TimeOfDaySlot,
    /** Monday..Sunday, 0..1 relative to the busiest day; empty when weekly data is missing. */
    val dayLevels: List<Float>,
    /** 0 = Monday; null when [dayLevels] is empty. */
    val peakDayIndex: Int?,
    /** True when the bars show listening time, false when they fall back to the number of plays. */
    val daysByDuration: Boolean
)

fun listeningRhythm(stats: WrappedStats): ListeningRhythm? {
    val slots = TimeOfDaySlot.entries.map { it to (stats.timeOfDayDistribution[it] ?: 0f).coerceAtLeast(0f) }
    if (slots.none { it.second > 0f }) return null
    // maxBy keeps the first maximum, so ties resolve in day order (night → evening).
    val dominant = slots.maxBy { it.second }.first
    val days = stats.weeklyActivity
    val byDuration = days.any { it.totalDurationMs > 0L }
    val values = if (days.size != 7) emptyList() else days.map { if (byDuration) it.totalDurationMs else it.sessionCount.toLong() }
    val peak = values.maxOrNull() ?: 0L
    return if (peak <= 0L) ListeningRhythm(slots, dominant, emptyList(), null, byDuration)
    else ListeningRhythm(slots, dominant, values.map { it.toFloat() / peak }, values.indexOf(peak), byDuration)
}

/** Rounded whole percent of a 0..1 fraction. */
fun percentOf(fraction: Float): Int = (fraction.coerceIn(0f, 1f) * 100f).roundToInt()

/** Share of [partMs] in [totalMs] as a whole percent, or null when the total is unknown. */
fun listeningSharePercent(partMs: Long, totalMs: Long): Int? {
    if (totalMs <= 0L || partMs < 0L) return null
    return ((partMs.toDouble() * 100.0 / totalMs).roundToInt()).coerceIn(0, 100)
}

/** Bar lengths relative to the largest value; all zero when nothing is positive. */
fun relativeLevels(values: List<Long>): List<Float> {
    val max = values.maxOrNull() ?: return emptyList()
    if (max <= 0L) return values.map { 0f }
    return values.map { (it.coerceAtLeast(0L).toFloat() / max).coerceIn(0f, 1f) }
}

/** Letter shown on a generated sleeve instead of missing artwork. */
fun artworkMonogram(title: String): String =
    title.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "♪"

/**
 * Colours the stories derive from the active theme. The backdrop tints the theme background with
 * its two accents; text stays on [LirixColors.textPrimary], display numbers on a contrast-clamped accent.
 */
object WrappedPalette {
    private val Dark = Color(0xFF111215)
    private val Light = Color(0xFFFFFFFF)

    /**
     * The backdrop's contrast budget, shared by the accent glows and the line work drawn over them
     * (rings, beams, grids, ribbons): line work gets a fixed visible step first, the glows then take
     * the strongest step at which body text keeps AA contrast (4.5:1) on every colour the decorated
     * backdrop can reach. Bright accents (e.g. yellow) therefore get softer glows and lines.
     */
    private data class Budget(val glow: Float, val decor: Float)

    private fun budget(colors: LirixColors): Budget = budgetCache.bounded().getOrPut(colors) { computeBudget(colors) }

    private fun computeBudget(colors: LirixColors): Budget {
        fun readable(glow: Float, decor: Float) = decorExtremesAt(colors, glow, decor)
            .all { contrast(colors.textPrimary, it) >= ContrastClampHelper.MIN_WCAG_AA_CONTRAST }
        val maxGlow = if (colors.isDark) 0.34f else 0.26f
        val minGlow = if (colors.isDark) 0.14f else 0.12f
        var decor = if (colors.isDark) 0.12f else 0.10f
        while (decor > 0.001f) {
            var glow = maxGlow
            while (glow >= minGlow - 0.001f) {
                if (readable(glow, decor)) return Budget(glow, decor)
                glow -= 0.02f
            }
            decor -= 0.02f
        }
        var glow = maxGlow
        while (glow > 0.001f) {
            if (readable(glow, 0f)) return Budget(glow, 0f)
            glow -= 0.02f
        }
        // No glow at all is always readable: the theme pairs its text with its own background.
        return Budget(0f, 0f)
    }

    /** Peak strength of the two accent glows. */
    fun blobAlpha(colors: LirixColors): Float = budget(colors).glow

    /** Strength of one accent line of the backdrop's line work; two may cross. */
    fun decorAlpha(colors: LirixColors): Float = budget(colors).decor

    /** [backdropExtremes] with one or two accent lines of [decorAlpha] drawn over each of them. */
    fun decorExtremes(colors: LirixColors): List<Color> = decorExtremesAt(colors, blobAlpha(colors), decorAlpha(colors))

    private fun decorExtremesAt(colors: LirixColors, glow: Float, decor: Float): List<Color> {
        val primary = colors.accentPrimary.copy(alpha = decor)
        val secondary = colors.accentSecondary.copy(alpha = decor)
        return extremesAt(colors, glow).flatMap { base ->
            if (decor <= 0f) listOf(base) else listOf(
                base,
                primary.compositeOver(base),
                secondary.compositeOver(base),
                primary.compositeOver(primary.compositeOver(base)),
                secondary.compositeOver(secondary.compositeOver(base)),
                primary.compositeOver(secondary.compositeOver(base)),
                secondary.compositeOver(primary.compositeOver(base))
            )
        }
    }

    // Palettes are few and immutable; derived colours are computed once per palette .
    private val budgetCache = java.util.concurrent.ConcurrentHashMap<LirixColors, Budget>()
    private val accentCache = java.util.concurrent.ConcurrentHashMap<LirixColors, Color>()

    /** Album-art accents create a palette per track; keep the caches small. */
    private fun <V> java.util.concurrent.ConcurrentHashMap<LirixColors, V>.bounded() = apply { if (size > 32) clear() }

    /**
     * Accent for large display figures. Starts from the theme-clamped accent and moves its lightness
     * away from the backdrop until it reaches large-text contrast (3:1) on every colour the decorated
     * backdrop can take; falls back to the body text colour if the hue cannot get there.
     */
    fun displayAccent(colors: LirixColors): Color = accentCache.bounded().getOrPut(colors) { computeDisplayAccent(colors) }

    private fun computeDisplayAccent(colors: LirixColors): Color {
        val backgrounds = decorExtremes(colors)
        fun worst(color: Color) = backgrounds.minOf { contrast(color, it) }
        val start = ContrastClampHelper.clampAccentContrast(colors.accentPrimary, colors.isDark)
        if (worst(start) >= LARGE_TEXT_CONTRAST) return start
        val (h, s, l) = ContrastClampHelper.rgbToHsl(start).let { Triple(it[0], it[1], it[2]) }
        var lightness = l
        repeat(50) {
            lightness = if (colors.isDark) (lightness + 0.02f).coerceAtMost(1f) else (lightness - 0.02f).coerceAtLeast(0f)
            val candidate = ContrastClampHelper.hslToRgb(h, s, lightness)
            if (worst(candidate) >= LARGE_TEXT_CONTRAST) return candidate
        }
        return colors.textPrimary
    }

    const val LARGE_TEXT_CONTRAST = 3.0

    /** Black or white, whichever contrasts more with [background]. */
    fun onColor(background: Color): Color {
        val opaque = background.copy(alpha = 1f)
        return if (ContrastClampHelper.calculateContrastRatio(Dark, opaque) >= ContrastClampHelper.calculateContrastRatio(Light, opaque)) Dark else Light
    }

    /**
     * Every colour the backdrop can reach on the story background and on the card-based banner:
     * the base, each accent tint and both tints stacked.
     */
    fun backdropExtremes(colors: LirixColors): List<Color> = extremesAt(colors, blobAlpha(colors))

    private fun extremesAt(colors: LirixColors, alpha: Float): List<Color> {
        val primary = colors.accentPrimary.copy(alpha = alpha)
        val secondary = colors.accentSecondary.copy(alpha = alpha)
        return listOf(colors.appBackground, colors.surfaceCard).flatMap { base ->
            val background = base.copy(alpha = 1f)
            listOf(
                background,
                primary.compositeOver(background),
                secondary.compositeOver(background),
                primary.compositeOver(secondary.compositeOver(background)),
                secondary.compositeOver(primary.compositeOver(background))
            )
        }
    }

    fun contrast(foreground: Color, background: Color): Double =
        ContrastClampHelper.calculateContrastRatio(foreground.copy(alpha = 1f), background.copy(alpha = 1f))
}
