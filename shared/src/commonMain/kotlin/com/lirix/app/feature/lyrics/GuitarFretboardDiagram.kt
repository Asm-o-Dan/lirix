package com.lirix.app.feature.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.ui.theme.LirixThemeTokens

@Composable
fun GuitarFretboardDiagram(
    chord: GuitarChord,
    modifier: Modifier = Modifier
) {
    val tokens = LirixThemeTokens.colors
    val textMeasurer = rememberTextMeasurer()

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.surfaceCard)
            .border(1.dp, tokens.borderSubtle, RoundedCornerShape(16.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Chord Title
        Text(
            text = chord.name,
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                fontFamily = FontFamily.Monospace
            ),
            color = tokens.accentPrimary
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Fretboard Canvas
        val stringCount = 6
        val fretCount = 5

        Box(
            modifier = Modifier
                .width(208.dp)
                .height(224.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val canvasWidth = size.width
                val canvasHeight = size.height

                val paddingLeft = 34.dp.toPx()
                val paddingRight = 34.dp.toPx()
                val paddingTop = 24.dp.toPx()
                val paddingBottom = 6.dp.toPx()

                val boardWidth = canvasWidth - paddingLeft - paddingRight
                val boardHeight = canvasHeight - paddingTop - paddingBottom

                val stringSpacing = boardWidth / (stringCount - 1)
                val fretSpacing = boardHeight / fretCount

                // 1. Draw Nut or Base Fret Marker
                if (chord.baseFret == 1) {
                    // Thick Nut Bar
                    drawRoundRect(
                        color = tokens.textPrimary,
                        topLeft = Offset(paddingLeft, paddingTop - 2.dp.toPx()),
                        size = Size(boardWidth, 3.dp.toPx()),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                } else {
                    // Regular fret wire for top
                    drawLine(
                        color = tokens.textMuted.copy(alpha = 0.55f),
                        start = Offset(paddingLeft, paddingTop),
                        end = Offset(paddingLeft + boardWidth, paddingTop),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // 2. Draw Frets (horizontal wires)
                for (fret in 1..fretCount) {
                    val y = paddingTop + fret * fretSpacing
                    drawLine(
                        color = tokens.textMuted.copy(alpha = 0.55f),
                        start = Offset(paddingLeft, y),
                        end = Offset(paddingLeft + boardWidth, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // 3. Draw Strings (vertical lines with variable gauge thickness)
                for (s in 0 until stringCount) {
                    val x = paddingLeft + s * stringSpacing
                    // Low E (index 0) thicker, High e (index 5) thinner
                    val strokeWidth = (1.6f - s * 0.16f).dp.toPx()
                    drawLine(
                        color = tokens.textSecondary,
                        start = Offset(x, paddingTop),
                        end = Offset(x, paddingTop + boardHeight),
                        strokeWidth = strokeWidth
                    )
                }

                // 4. Draw X and O markers above the fretboard
                for (s in 0 until stringCount) {
                    val fretValue = chord.frets.getOrElse(s) { 0 }
                    val x = paddingLeft + s * stringSpacing
                    val y = paddingTop - 12.dp.toPx()

                    when (fretValue) {
                        -1 -> {
                            val measured = textMeasurer.measure(
                                text = "×",
                                style = TextStyle(
                                    color = tokens.textMuted,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            )
                            drawText(measured, topLeft = Offset(x - measured.size.width / 2f, y - measured.size.height / 2f))
                        }
                        0 -> {
                            val measured = textMeasurer.measure(
                                text = "○",
                                style = TextStyle(
                                    color = tokens.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            )
                            drawText(measured, topLeft = Offset(x - measured.size.width / 2f, y - measured.size.height / 2f))
                        }
                    }
                }

                // 5. Draw Base Fret Label if > 1
                if (chord.baseFret > 1) {
                    val baseFretText = textMeasurer.measure(
                        text = "${chord.baseFret} fr",
                        style = TextStyle(
                            color = tokens.accentPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    drawText(
                        baseFretText,
                        topLeft = Offset(paddingLeft - 10.dp.toPx() - baseFretText.size.width, paddingTop + fretSpacing * 0.7f - baseFretText.size.height / 2f)
                    )
                }

                // 6. Draw Barre if present
                val barre = chord.barre
                if (barre != null) {
                    val barreRelFret = barre - chord.baseFret + 1
                    if (barreRelFret in 1..fretCount) {
                        val barreY = paddingTop + (barreRelFret - 0.5f) * fretSpacing
                        val startX = paddingLeft
                        val endX = paddingLeft + boardWidth
                        drawRoundRect(
                            color = tokens.accentPrimary,
                            topLeft = Offset(startX - 8.dp.toPx(), barreY - 8.dp.toPx()),
                            size = Size(endX - startX + 16.dp.toPx(), 16.dp.toPx()),
                            cornerRadius = CornerRadius(8.dp.toPx())
                        )
                    }
                }

                // 7. Draw Pressed Frets & Finger numbers
                for (s in 0 until stringCount) {
                    val rawFret = chord.frets.getOrElse(s) { -1 }
                    if (rawFret > 0) {
                        val relFret = rawFret - chord.baseFret + 1
                        if (relFret in 1..fretCount) {
                            val x = paddingLeft + s * stringSpacing
                            val y = paddingTop + (relFret - 0.5f) * fretSpacing

                            // Pressed dot
                            drawCircle(
                                color = tokens.accentPrimary,
                                radius = 9.dp.toPx(),
                                center = Offset(x, y)
                            )
                            drawCircle(
                                color = tokens.appBackground,
                                radius = 9.dp.toPx(),
                                center = Offset(x, y),
                                style = Stroke(width = 1.dp.toPx())
                            )

                            // Finger number
                            val finger = chord.fingers.getOrNull(s)
                            if (finger != null && finger > 0) {
                                val fingerText = textMeasurer.measure(
                                    text = finger.toString(),
                                    style = TextStyle(
                                        color = tokens.appBackground,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                )
                                drawText(
                                    fingerText,
                                    topLeft = Offset(x - fingerText.size.width / 2f, y - fingerText.size.height / 2f)
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Finger Legend
        Text(
            text = "1: Указательный  2: Средний  3: Безымянный  4: Мизинец",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, textAlign = TextAlign.Center),
            color = tokens.textMuted
        )
    }
}
