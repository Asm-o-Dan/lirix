package com.lirix.app.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.feature.lyrics.ChordAutoscrollCalculator
import com.lirix.app.feature.lyrics.GuitarChord
import com.lirix.app.feature.lyrics.GuitarChordDialog
import com.lirix.app.feature.lyrics.GuitarChordDictionary
import com.lirix.app.feature.lyrics.KaraokeLineAnchor
import com.lirix.app.feature.lyrics.KaraokeLineAnchorResolver
import com.lirix.app.ui.components.fadingEdges
import com.lirix.app.ui.components.matteRaised
import com.lirix.app.ui.components.matteRecessed
import com.lirix.app.ui.components.softLine
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.roundToInt

private const val MAX_TRANSPOSE = 11
private val AUTOSCROLL_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/** Up to this many chords share the tray's width; more of them scroll sideways. */
private const val TILES_IN_A_ROW = 5

/**
 * Chords of the approved mockup: a tray of small fretboards, and the words with every chord standing
 * over its syllable. A tile opens the full fingering; the pill in the corner scrolls the sheet by itself.
 *
 * [showTranspose] is off where the host has its own transpose stepper (the phone's quick bar).
 */
@Composable
fun ChordsTabContent(
    chordsText: String,
    durationMs: Long = 0L,
    initialTransposeSemitones: Int = 0,
    onTransposeChange: ((Int) -> Unit)? = null,
    scrollAnchor: KaraokeLineAnchor? = null,
    fontScale: Float = 1f,
    lyricFontFamily: FontFamily = FontFamily.Default,
    showTranspose: Boolean = true,
    horizontalPadding: Dp = 17.dp,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    if (chordsText.isBlank()) {
        Column(modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(LirixStrings.message("Аккорды для трека не найдены"), color = colors.textPrimary, fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(LirixStrings.message("Поддерживается база AmDm и MyChords"), color = colors.textSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
        }
        return
    }

    var semitones by remember(chordsText, initialTransposeSemitones) { mutableIntStateOf(initialTransposeSemitones) }
    var fingering by remember { mutableStateOf<String?>(null) }
    val sheet = remember(chordsText, semitones) { parseChordSheet(chordsText, semitones) }
    val chords = remember(sheet) { sheet.playedChords() }

    Column(modifier.fillMaxSize()) {
        if (showTranspose || chords.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            if (showTranspose) TransposeStepper(semitones, chords.firstOrNull()) {
                semitones = it
                onTransposeChange?.invoke(it)
            }
            if (chords.isNotEmpty()) FretboardTray(chords, onOpen = { fingering = it }, Modifier.weight(1f))
        }
        ChordSheetView(sheet, chordsText, durationMs, scrollAnchor, fontScale, lyricFontFamily, horizontalPadding, Modifier.fillMaxWidth().weight(1f))
    }

    fingering?.let { chord ->
        GuitarChordDialog(initialChordName = chord, availableChords = chords, onDismissRequest = { fingering = null })
    }
}

@Composable
private fun ChordSheetView(
    sheet: List<ChordSheetLine>,
    chordsText: String,
    durationMs: Long,
    scrollAnchor: KaraokeLineAnchor?,
    fontScale: Float,
    lyricFontFamily: FontFamily,
    horizontalPadding: Dp,
    modifier: Modifier
) {
    val colors = LirixThemeTokens.colors
    val scroll = rememberScrollState()
    var autoscroll by remember(chordsText) { mutableStateOf(false) }
    var speed by rememberSaveable { mutableFloatStateOf(1f) }

    LaunchedEffect(autoscroll, speed, durationMs, chordsText) {
        if (!autoscroll) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (autoscroll) {
            val now = withFrameMillis { it }
            val base = ChordAutoscrollCalculator.calculateBaseSpeedPxPerSec(durationMs, sheet.size, scroll.maxValue.toFloat()).coerceAtLeast(35f)
            val step = ChordAutoscrollCalculator.calculateStepDelta(base * speed, (now - last).coerceAtLeast(0L))
            last = now
            if (step > 0f) scroll.scrollBy(step)
            if (scroll.maxValue in 1..scroll.value) autoscroll = false
        }
    }

    BoxWithConstraints(modifier) {
        val viewportPx = with(LocalDensity.current) { maxHeight.toPx() }
        val lyricSize = 18.sp * fontScale
        val chordSize = 13.sp * fontScale
        // Tablature is only readable unbroken: its longest line decides the size.
        val tabWidth = (maxWidth - horizontalPadding * 2).value
        val tabSize = remember(sheet, tabWidth, fontScale) {
            val longest = sheet.filter { it.kind == ChordLineKind.TAB }.maxOfOrNull { it.text.length } ?: 1
            (tabWidth / (longest * 0.61f)).coerceIn(6f, 13f * fontScale).sp
        }
        val density = LocalDensity.current
        val rendered = remember(sheet, colors, lyricSize, tabSize, lyricFontFamily, density.fontScale) {
            // The tablature size above is counted in dp: the system font scale must not break its lines.
            renderChordSheet(sheet, colors, lyricSize, chordSize, tabSize / density.fontScale, lyricFontFamily)
        }
        val layout = remember(rendered) { mutableStateOf<TextLayoutResult?>(null) }

        var appliedAnchor by remember(chordsText) { mutableIntStateOf(-1) }
        LaunchedEffect(scrollAnchor, layout.value, scroll.maxValue) {
            val anchor = scrollAnchor ?: return@LaunchedEffect
            val measured = layout.value ?: return@LaunchedEffect
            if (anchor.requestId == appliedAnchor) return@LaunchedEffect
            if (measured.size.height > viewportPx && scroll.maxValue == 0) return@LaunchedEffect
            val line = KaraokeLineAnchorResolver.resolveLineIndex(anchor, sheet.map { if (it.kind == ChordLineKind.LYRIC) it.text else "" })
                ?: return@LaunchedEffect
            val top = measured.getLineTop(measured.getLineForOffset(rendered.starts[line]))
            appliedAnchor = anchor.requestId
            scroll.animateScrollTo((top - viewportPx * 0.2f).roundToInt().coerceIn(0, scroll.maxValue))
        }

        val measurer = rememberTextMeasurer()
        val chordStyle = TextStyle(color = colors.accentPrimary, fontSize = chordSize, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
        val labels = remember(rendered, chordStyle, density) {
            rendered.anchors.map { it.chord }.distinct().associateWith { measurer.measure(it, chordStyle, maxLines = 1, softWrap = false) }
        }
        Box(Modifier.fillMaxSize().fadingEdges(bottom = 0.08f).verticalScroll(scroll)) {
            Text(
                text = rendered.text,
                color = colors.textPrimary,
                onTextLayout = { layout.value = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = horizontalPadding, end = horizontalPadding, top = 4.dp, bottom = 72.dp)
                    .semantics { contentDescription = rendered.spoken }
                    .drawWithCache {
                        val placed = layout.value?.let { placeChords(it, rendered.anchors, labels, lyricSize.toPx(), 5.dp.toPx()) }.orEmpty()
                        onDrawBehind { placed.forEach { (label, at) -> drawText(label, topLeft = at) } }
                    }
            )
        }
        AutoscrollPill(
            running = autoscroll, speed = speed,
            onToggle = { autoscroll = !autoscroll },
            onSpeed = { speed = AUTOSCROLL_SPEEDS[(AUTOSCROLL_SPEEDS.indexOf(speed) + 1) % AUTOSCROLL_SPEEDS.size] },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = horizontalPadding.coerceAtMost(12.dp), bottom = 6.dp)
        )
    }
}

/** The whole song as one text: one layout, one node, and the chords painted over it. */
private class RenderedChordSheet(
    val text: AnnotatedString,
    /** First character of every sheet line. */
    val starts: IntArray,
    /** Chords over the words; offsets count from the start of the song. */
    val anchors: List<ChordAnchor>,
    /** Words with their chords in reading order, for a screen reader. */
    val spoken: String
)

private fun renderChordSheet(
    sheet: List<ChordSheetLine>,
    colors: LirixColors,
    lyricSize: TextUnit,
    chordSize: TextUnit,
    tabSize: TextUnit,
    lyricFont: FontFamily
): RenderedChordSheet {
    val starts = IntArray(sheet.size)
    val anchors = ArrayList<ChordAnchor>()
    // The room for a chord is above the words, in the first line of a song too.
    val overWords = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None)
    val chordSpan = SpanStyle(color = colors.accentPrimary, fontSize = chordSize, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
    val text = buildAnnotatedString {
        sheet.forEachIndexed { index, line ->
            starts[index] = length
            when (line.kind) {
                ChordLineKind.LYRIC -> withStyle(ParagraphStyle(lineHeight = lyricSize * if (line.anchors.isEmpty()) 1.5f else 2.05f, lineHeightStyle = overWords)) {
                    line.anchors.forEach { anchors += ChordAnchor(length + it.offset, it.chord) }
                    withStyle(SpanStyle(fontSize = lyricSize, fontFamily = lyricFont)) { append(line.text) }
                }
                ChordLineKind.CHORDS -> withStyle(ParagraphStyle(lineHeight = chordSize * 1.9f, lineHeightStyle = overWords)) {
                    val start = length
                    withStyle(SpanStyle(color = colors.textSecondary, fontSize = chordSize, fontFamily = FontFamily.Monospace)) { append(line.text) }
                    line.anchors.forEach { addStyle(chordSpan, start + it.offset, start + it.offset + it.chord.length) }
                }
                ChordLineKind.LABEL -> withStyle(ParagraphStyle(lineHeight = chordSize * 1.8f, lineHeightStyle = overWords)) {
                    withStyle(SpanStyle(color = colors.textSecondary, fontSize = chordSize, fontWeight = FontWeight.Medium)) { append(line.text) }
                }
                ChordLineKind.TAB -> withStyle(ParagraphStyle(lineHeight = tabSize * 1.35f)) {
                    withStyle(SpanStyle(color = colors.textSecondary, fontSize = tabSize, fontFamily = FontFamily.Monospace)) { append(line.text) }
                }
                ChordLineKind.BLANK -> withStyle(ParagraphStyle(lineHeight = lyricSize * 0.9f)) {
                    withStyle(SpanStyle(fontSize = lyricSize * 0.5f)) { append(" ") }
                }
            }
            // A wrapped line keeps the room for chords between its rows, so lines must stand further apart than that looks.
            if (line.kind == ChordLineKind.LYRIC && sheet.getOrNull(index + 1).let { it != null && it.kind != ChordLineKind.BLANK }) {
                withStyle(ParagraphStyle(lineHeight = lyricSize * 0.45f)) {
                    withStyle(SpanStyle(fontSize = lyricSize * 0.2f)) { append(" ") }
                }
            }
        }
    }
    val spoken = sheet.filter { it.kind != ChordLineKind.BLANK && it.kind != ChordLineKind.TAB }.joinToString("\n") { line ->
        if (line.kind != ChordLineKind.LYRIC || line.anchors.isEmpty()) line.text else buildString {
            var from = 0
            line.anchors.sortedBy { it.offset }.forEach { anchor ->
                append(line.text, from, anchor.offset).append(' ').append(anchor.chord).append(' ')
                from = anchor.offset
            }
            append(line.text, from, line.text.length)
        }.replace('\u00A0', ' ').replace(Regex(" {2,}"), " ").trim()
    }
    return RenderedChordSheet(text, starts, anchors, spoken)
}

/** Every chord over its character; neighbours that would touch move apart, none leaves the sheet. */
private fun placeChords(
    layout: TextLayoutResult,
    anchors: List<ChordAnchor>,
    labels: Map<String, TextLayoutResult>,
    lyricSizePx: Float,
    gapPx: Float
): List<Pair<TextLayoutResult, Offset>> {
    var row = -1
    var free = 0f
    return anchors.mapNotNull { anchor ->
        val label = labels[anchor.chord] ?: return@mapNotNull null
        val offset = anchor.offset.coerceIn(0, layout.layoutInput.text.length)
        val line = layout.getLineForOffset(offset)
        if (line != row) {
            row = line
            free = 0f
        }
        val last = (layout.size.width - label.size.width).toFloat().coerceAtLeast(0f)
        val x = maxOf(layout.getHorizontalPosition(offset, usePrimaryDirection = true).coerceAtMost(last), free)
        free = x + label.size.width + gapPx
        label to Offset(x, layout.getLineBaseline(line) - lyricSizePx * 1.08f - label.lastBaseline)
    }
}

/** A recessed tray with a raised tile for every chord of the song. */
@Composable
private fun FretboardTray(chords: List<String>, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(13.dp) }
    if (chords.size <= TILES_IN_A_ROW) Row(
        modifier.matteRecessed(colors, shape).padding(horizontal = 10.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        chords.forEach { FretTile(it, onOpen, Modifier.weight(1f)) }
    } else LazyRow(
        modifier.matteRecessed(colors, shape),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        items(chords, key = { it }) { FretTile(it, onOpen, Modifier.width(60.dp)) }
    }
}

@Composable
private fun FretTile(chord: String, onOpen: (String) -> Unit, modifier: Modifier) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(8.dp) }
    val shapeOfChord = remember(chord) { GuitarChordDictionary.getChord(chord) }
    Column(
        modifier.matteRaised(colors, shape, elevation = 2.dp).clip(shape)
            .clickable(role = Role.Button) { onOpen(chord) }
            .padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(chord, color = colors.accentPrimary, fontSize = 12.5.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        if (shapeOfChord != null) MiniFretboard(shapeOfChord, colors.textPrimary)
    }
}

/** Six strings, three frets, open and muted strings above the nut; a high position shows its fret number. */
@Composable
private fun MiniFretboard(chord: GuitarChord, ink: Color) {
    val measurer = rememberTextMeasurer(cacheSize = 2)
    val fixed = 7.5.sp / LocalDensity.current.fontScale
    Canvas(Modifier.size(width = 43.dp, height = 38.dp)) {
        val unit = size.width / 40f
        val frets = 3
        val nut = 9f * unit
        val left = 6f * unit
        val strings = 5.6f * unit
        val step = 8f * unit
        // Open chords are drawn from the nut; everything that does not fit there, from its lowest fret.
        val pressed = chord.frets.filter { it > 0 }
        val first = if ((pressed.maxOrNull() ?: 0) <= frets) 1 else pressed.min()
        val wire = ink.copy(alpha = 0.32f)
        for (fret in 1..frets) drawLine(wire, Offset(left, nut + fret * step), Offset(left + 5 * strings, nut + fret * step), unit)
        for (string in 0..5) drawLine(wire, Offset(left + string * strings, nut), Offset(left + string * strings, nut + frets * step), unit)
        drawLine(if (first == 1) ink else wire, Offset(left, nut), Offset(left + 5 * strings, nut), if (first == 1) 2f * unit else unit)
        if (first > 1) {
            val number = measurer.measure("$first", TextStyle(color = ink.copy(alpha = 0.75f), fontSize = fixed, fontWeight = FontWeight.SemiBold))
            drawText(number, topLeft = Offset(-0.5f * unit, nut + step / 2 - number.size.height / 2f))
        }
        for (string in 0..5) {
            val x = left + string * strings
            when (val fret = chord.frets.getOrElse(string) { -1 }) {
                -1 -> {
                    val arm = 1.7f * unit
                    val mark = ink.copy(alpha = 0.72f)
                    drawLine(mark, Offset(x - arm, 4 * unit - arm), Offset(x + arm, 4 * unit + arm), unit, StrokeCap.Round)
                    drawLine(mark, Offset(x - arm, 4 * unit + arm), Offset(x + arm, 4 * unit - arm), unit, StrokeCap.Round)
                }
                0 -> drawCircle(ink.copy(alpha = 0.75f), 1.9f * unit, Offset(x, 4 * unit), style = Stroke(unit))
                else -> if (fret - first in 0 until frets) drawCircle(ink, 2.5f * unit, Offset(x, nut + (fret - first + 0.5f) * step))
            }
        }
    }
}

@Composable
private fun TransposeStepper(semitones: Int, key: String?, onChange: (Int) -> Unit) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(13.dp) }
    Row(Modifier.height(48.dp).matteRecessed(colors, shape), verticalAlignment = Alignment.CenterVertically) {
        StepKey("♭", semitones > -MAX_TRANSPOSE) { onChange(semitones - 1) }
        val shift = when {
            semitones > 0 -> "+$semitones"
            semitones < 0 -> "−${-semitones}"
            else -> null
        }
        Box(Modifier.height(48.dp).width(64.dp).clickable(enabled = semitones != 0) { onChange(0) }, contentAlignment = Alignment.Center) {
            Text(listOfNotNull(key, shift).joinToString(" ").ifEmpty { "0" }, fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                color = if (semitones != 0) colors.accentPrimary else colors.textPrimary, maxLines = 1, softWrap = false)
        }
        StepKey("♯", semitones < MAX_TRANSPOSE) { onChange(semitones + 1) }
    }
}

@Composable
private fun StepKey(label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = LirixThemeTokens.colors
    Box(Modifier.size(48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) colors.textPrimary else colors.textMuted)
    }
}

/** Speed and start of the self-scrolling sheet; one size in every state. */
@Composable
private fun AutoscrollPill(running: Boolean, speed: Float, onToggle: () -> Unit, onSpeed: () -> Unit, modifier: Modifier) {
    val colors = LirixThemeTokens.colors
    val shape = remember { RoundedCornerShape(24.dp) }
    val scrollLabel = LirixStrings.message(if (running) "Остановить автопрокрутку" else "Автопрокрутка")
    val speedLabel = LirixStrings.message("Скорость автопрокрутки")
    val speedText = "×" + if (speed % 1f == 0f) "${speed.toInt()}" else "$speed"
    Row(modifier.height(48.dp).matteRaised(colors, shape, elevation = 6.dp).clip(shape), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(56.dp).height(48.dp).clickable(role = Role.Button, onClick = onSpeed)
                .semantics(mergeDescendants = true) { contentDescription = speedLabel; stateDescription = speedText },
            contentAlignment = Alignment.Center
        ) {
            Text(speedText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.textSecondary, maxLines = 1, softWrap = false)
        }
        Box(Modifier.width(1.dp).height(20.dp).clip(shape)) { Canvas(Modifier.fillMaxSize()) { drawRect(colors.softLine) } }
        Box(
            Modifier.size(52.dp, 48.dp).clickable(role = Role.Button, onClick = onToggle).semantics { contentDescription = scrollLabel },
            contentAlignment = Alignment.Center
        ) {
            val tint = if (running) colors.accentPrimary else colors.textPrimary
            Canvas(Modifier.size(16.dp)) {
                val side = size.minDimension
                if (running) {
                    drawRect(tint, Offset(side * 0.16f, side * 0.1f), Size(side * 0.22f, side * 0.8f))
                    drawRect(tint, Offset(side * 0.62f, side * 0.1f), Size(side * 0.22f, side * 0.8f))
                } else {
                    // A page moving down: two lines and an arrow.
                    val stroke = side * 0.11f
                    drawLine(tint, Offset(side * 0.1f, side * 0.1f), Offset(side * 0.9f, side * 0.1f), stroke, StrokeCap.Round)
                    drawLine(tint, Offset(side * 0.5f, side * 0.34f), Offset(side * 0.5f, side * 0.92f), stroke, StrokeCap.Round)
                    drawLine(tint, Offset(side * 0.24f, side * 0.66f), Offset(side * 0.5f, side * 0.92f), stroke, StrokeCap.Round)
                    drawLine(tint, Offset(side * 0.76f, side * 0.66f), Offset(side * 0.5f, side * 0.92f), stroke, StrokeCap.Round)
                }
            }
        }
    }
}
