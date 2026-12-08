package com.lirix.app.ui.wrapped

import androidx.compose.ui.geometry.Offset
import com.lirix.app.analytics.SoundMeter
import com.lirix.app.analytics.SoundTrait
import com.lirix.app.analytics.TimeOfDaySlot
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure geometry behind the Wrapped charts: sonic radar, 24-hour orbital clock and weekly wave.
 * Angles are in degrees in drawing coordinates (0° = 3 o'clock, clockwise because y grows downwards).
 */
object WrappedGeometry {

    /** Radar axes point to the four corners: top-start, top-end, bottom-end, bottom-start. */
    fun radarAngle(index: Int, mirrored: Boolean = false): Float {
        val angle = -135f + 90f * index.coerceIn(0, 3)
        // Mirroring across the vertical axis maps θ to 180° − θ.
        return if (mirrored) normalize(180f - angle) else angle
    }

    /** Point of the radar axis [index] at [fraction] (0..1) of [radius] from [center]. */
    fun radarPoint(center: Offset, radius: Float, index: Int, fraction: Float, mirrored: Boolean = false): Offset {
        val radians = Math.toRadians(radarAngle(index, mirrored).toDouble())
        val reach = radius * fraction.coerceIn(0f, 1f)
        return Offset(center.x + reach * cos(radians).toFloat(), center.y + reach * sin(radians).toFloat())
    }

    /**
     * The four sound meters in [SoundTrait] order, or null unless every trait is measured exactly
     * once; the radar never fills a missing axis with an invented value.
     */
    fun radarMeters(meters: List<SoundMeter>): List<SoundMeter>? {
        if (meters.size != SoundTrait.entries.size) return null
        val byTrait = meters.associateBy { it.trait }
        if (byTrait.size != SoundTrait.entries.size) return null
        return SoundTrait.entries.map { byTrait.getValue(it) }
    }

    /** Angle of [hour] on a 24-hour dial with midnight at the top. */
    fun clockAngle(hour: Float): Float = normalize(hour / 24f * 360f - 90f)

    /** First hour of a slot exactly as WrappedStatsEngine assigns it (00, 06, 12, 18). */
    fun TimeOfDaySlot.startHour(): Int = ordinal * 6

    /** Start angle and sweep of a slot sector on the 24-hour dial, leaving [gap] degrees between sectors. */
    fun slotSector(slot: TimeOfDaySlot, gap: Float = 4f): Pair<Float, Float> =
        clockAngle(slot.startHour().toFloat()) + gap / 2f to 90f - gap

    /**
     * Centres of the weekly wave: one point per day, x in the middle of its column, y measured
     * from the top so that a level of 1 reaches [top] and 0 rests on [baseline].
     */
    fun weeklyPoints(levels: List<Float>, width: Float, top: Float, baseline: Float, grow: Float = 1f): List<Offset> {
        if (levels.isEmpty() || width <= 0f) return emptyList()
        val column = width / levels.size
        val span = (baseline - top).coerceAtLeast(0f)
        return levels.mapIndexed { index, level ->
            Offset(column * (index + 0.5f), baseline - span * level.coerceIn(0f, 1f) * grow.coerceIn(0f, 1f))
        }
    }

    /** Whole hours and the remaining minutes of [totalMinutes]. */
    fun hoursAndMinutes(totalMinutes: Long): Pair<Long, Long> {
        val minutes = totalMinutes.coerceAtLeast(0L)
        return minutes / 60L to minutes % 60L
    }

    /** Stable per-track seed for the generated sleeve; identical titles and artists always look the same. */
    fun sleeveSeed(title: String, artist: String): Int {
        var hash = 0x811C9DC5.toInt()
        for (char in "${title.trim().lowercase()}\u0000${artist.trim().lowercase()}") {
            hash = (hash xor char.code) * 0x01000193
        }
        return hash and 0x7FFFFFFF
    }

    private fun normalize(angle: Float): Float {
        var value = angle % 360f
        if (value > 180f) value -= 360f
        if (value <= -180f) value += 360f
        return value
    }
}
