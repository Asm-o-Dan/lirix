package com.lirix.app.ui.share

import androidx.compose.ui.graphics.Color
import com.lirix.app.ui.theme.AppThemeType
import com.lirix.app.ui.theme.ColorPalettes
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.wrapped.CoverPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongCardArtTest {
    @Test fun textReadsOnTheCardOfAnyCover() {
        val sources = (0 until 360 step 15).flatMap { hue -> listOf(0.05f, 0.4f, 1f).map { ContrastClampHelper.hslToRgb(hue.toFloat(), it, 0.5f, 1f) } } +
            listOf(Color.Black, Color.White, Color(0xFF808080))
        for (source in sources) {
            val tone = CardTone.of(source)
            for (surface in listOf(tone.deep, tone.mid)) {
                assertTrue("ink on $source", ContrastClampHelper.calculateContrastRatio(tone.ink, surface) >= 6.0)
                assertTrue("quiet on $source", ContrastClampHelper.calculateContrastRatio(tone.quiet, surface) >= 4.5)
                assertTrue("accent on $source", ContrastClampHelper.calculateContrastRatio(tone.accent, surface) >= 3.0)
            }
        }
    }

    @Test fun anOrangeCoverWithBlueGivesABlueCardWithAnOrangeMark() {
        val orange = Color(0xFFF08A3C)
        val blue = Color(0xFF1F4E6B)
        val theme = ColorPalettes.getTokens(AppThemeType.GRAPHITE_CHALK)
        fun hue(color: Color) = ContrastClampHelper.rgbToHsl(color)[0]
        val both = CardTone.of(CoverPalette(orange, orange, blue), theme)
        assertEquals(hue(blue), hue(both.mid), 4f)
        assertEquals(hue(orange), hue(both.accent), 4f)
        assertEquals("a single warm hue stays", hue(orange), hue(CardTone.of(CoverPalette(orange, orange, null), theme).mid), 4f)
    }

    @Test fun blurSpreadsAHardEdgeAndKeepsAFlatPicture() {
        val side = 16
        val flat = IntArray(side * side) { 0xFF336699.toInt() }
        assertTrue(softened(flat, side, 3, 2).all { it == 0xFF336699.toInt() })
        val edge = softened(IntArray(side * side) { if (it % side < side / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }, side, 3, 2)
        val row = (0 until side).map { edge[it] and 0xFF }
        assertEquals("brightness only grows across the edge", row.sorted(), row)
        assertTrue("the edge is soft", row.count { it in 20..235 } >= 4)
    }

    @Test fun mainColoursAreDifferentAndGoFromDarkToLight() {
        val pixels = IntArray(300) { when { it < 150 -> 0xFF102030; it < 155 -> 0xFF122232; it < 250 -> 0xFFE0A030; else -> 0xFFF8F8F8 }.toInt() }
        assertEquals(3, mainColours(pixels).size)
        assertTrue(mainColours(pixels).first().blue < 0.3f && mainColours(pixels).last().blue > 0.9f)
        assertEquals(2, mainColours(pixels, count = 2).size)
    }
}
