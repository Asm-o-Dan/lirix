package com.lirix.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Line icons of the approved mockup (24 × 24 grid, 1.7 stroke, round caps). One family for the
 * player, the mini-player and the bottom navigation; the tint comes from `Icon`.
 */
object LirixIcons {
    val ChevronDown: ImageVector by lazy { line("ChevronDown", "M6 9L12 15L18 9") }
    val ChevronRight: ImageVector by lazy { line("ChevronRight", "M9 18L15 12L9 6", autoMirror = true) }
    val Heart: ImageVector by lazy { line("Heart", HEART) }
    val HeartFilled: ImageVector by lazy { line("HeartFilled", HEART, filled = true) }
    val Computer: ImageVector by lazy {
        line("Computer", "M4 4H20A2 2 0 0 1 22 6V16A2 2 0 0 1 20 18H4A2 2 0 0 1 2 16V6A2 2 0 0 1 4 4ZM8 21H16M12 18V21")
    }
    val Previous: ImageVector by lazy { line("Previous", "M19 20L9 12L19 4ZM5 19V5") }
    val Next: ImageVector by lazy { line("Next", "M5 4L15 12L5 20ZM19 5V19") }
    val Share: ImageVector by lazy {
        line("Share", circle(18f, 5f, 3f) + circle(6f, 12f, 3f) + circle(18f, 19f, 3f) +
            "M8.59 13.51L15.42 17.49M15.41 6.51L8.59 10.49")
    }
    val Download: ImageVector by lazy { line("Download", "M12 4V15.5M7 10.8L12 15.8L17 10.8M4.5 20H19.5") }
    val Close: ImageVector by lazy { line("Close", "M6 6L18 18M18 6L6 18") }
    val Play: ImageVector by lazy { solid("Play", "M7.5 4.6C7.5 3.8 8.4 3.3 9.1 3.8L19.2 11.1C19.8 11.5 19.8 12.5 19.2 12.9L9.1 20.2C8.4 20.7 7.5 20.2 7.5 19.4Z") }
    val Pause: ImageVector by lazy {
        solid("Pause", "M7 4H9A1 1 0 0 1 10 5V19A1 1 0 0 1 9 20H7A1 1 0 0 1 6 19V5A1 1 0 0 1 7 4Z" +
            "M15 4H17A1 1 0 0 1 18 5V19A1 1 0 0 1 17 20H15A1 1 0 0 1 14 19V5A1 1 0 0 1 15 4Z")
    }
    val Library: ImageVector by lazy { line("Library", "M9 18V5L21 3V16" + circle(6f, 18f, 3f) + circle(18f, 16f, 3f)) }
    val Stats: ImageVector by lazy { line("Stats", "M3 3V21H21M18 17V9M13 17V5M8 17V14") }
    val Settings: ImageVector by lazy { line("Settings", circle(12f, 12f, 3f) + GEAR) }
    val Search: ImageVector by lazy { line("Search", circle(11f, 11f, 8f) + "M21 21L16.65 16.65") }
    val Offline: ImageVector by lazy {
        line("Offline", "M1 1L23 23M16.72 11.06A10.94 10.94 0 0 1 19 12.55M5 12.55A10.94 10.94 0 0 1 10.17 10.16" +
            "M8.53 16.11A6 6 0 0 1 15.47 16.11M12 20H12.01")
    }
    val Clock: ImageVector by lazy { line("Clock", circle(12f, 12f, 9f) + "M12 7V12L15 14") }
}

private const val HEART = "M20.84 4.61A5.5 5.5 0 0 0 13.06 4.61L12 5.67L10.94 4.61A5.5 5.5 0 0 0 3.16 12.39" +
    "L4.22 13.45L12 21.23L19.78 13.45L20.84 12.39A5.5 5.5 0 0 0 20.84 4.61Z"

private const val GEAR = "M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 " +
    "0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 " +
    "1-2.83-2.83l.06-.06A1.65 1.65 0 0 0 4.6 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09A1.65 1.65 0 0 0 " +
    "4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06A1.65 1.65 0 0 0 9 4.6a1.65 1.65 0 0 0 " +
    "1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 " +
    "2.83l-.06.06A1.65 1.65 0 0 0 19.4 9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z"

private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r} ${cy}A$r $r 0 1 1 ${cx + r} ${cy}A$r $r 0 1 1 ${cx - r} ${cy}Z"

private fun line(name: String, path: String, filled: Boolean = false, autoMirror: Boolean = false): ImageVector =
    ImageVector.Builder("Lirix.$name", 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).addPath(
        pathData = PathParser().parsePathString(path).toNodes(),
        fill = if (filled) SolidColor(Color.Black) else null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.7f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ).build()

private fun solid(name: String, path: String): ImageVector =
    ImageVector.Builder("Lirix.$name", 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = PathParser().parsePathString(path).toNodes(),
        pathFillType = PathFillType.NonZero,
        fill = SolidColor(Color.Black)
    ).build()
