package com.lirix.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LiterataFontFamily
import com.lirix.app.ui.theme.ContrastClampHelper
import com.lirix.app.ui.theme.LirixColors
import com.lirix.app.ui.theme.LirixThemeTokens

/*
 * The editorial type system of Lirix sheets (Wrapped, LRC Hub, track info), shared by Android and
 * Desktop: an accent kicker, a serif title, hairline rules, dotted ledgers and one filled action.
 * No backdrop or glow: hierarchy is carried by type and rules alone. The only picture a sheet may
 * carry is the subject's own artwork (an album cover above the kicker, see [EditorialSheet]).
 */

/** Editorial type scale: heavy tabular numerals, uppercase micro labels, serif titles, sans body. */
object EditorialType {
    /** Literata. */
    val serifFamily: FontFamily = LiterataFontFamily
    /** Golos Text. */
    val sansFamily: FontFamily = GolosTextFontFamily

    fun numeral(size: TextUnit): TextStyle = TextStyle(
        fontFamily = sansFamily, fontWeight = FontWeight.Black, fontSize = size,
        lineHeight = size * 1.04f, letterSpacing = (-0.035).em, fontFeatureSettings = "tnum"
    )

    val micro = TextStyle(fontFamily = sansFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp, lineHeight = 13.sp, letterSpacing = 1.3.sp)

    val kicker = TextStyle(fontFamily = sansFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 15.sp, letterSpacing = 2.sp)

    fun serif(size: TextUnit, weight: FontWeight = FontWeight.Bold): TextStyle =
        TextStyle(fontFamily = serifFamily, fontWeight = weight, fontSize = size, lineHeight = size * 1.16f)

    /** Body and ledger text. */
    val body = TextStyle(fontFamily = sansFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 18.sp)
    /** A ledger value or an emphasised body phrase. */
    val bodyStrong = body.copy(fontWeight = FontWeight.SemiBold)
    /** Button captions. */
    val label = TextStyle(fontFamily = sansFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp)
    /** Notes and secondary lines; tabular so counts do not jitter. */
    val caption = TextStyle(fontFamily = sansFamily, fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 17.sp,
        fontFeatureSettings = "tnum")
}

/** Sans type for controls inside a sheet (switch labels, options, fields); serif stays for titles. */
object EditorialText {
    val control = TextStyle(fontFamily = EditorialType.sansFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp)
    val field = TextStyle(fontFamily = EditorialType.sansFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp)
}

private val InkDark = Color(0xFF111215)
private val InkLight = Color(0xFFFFFFFF)

/** Text colour on a solid [background] fill: the darker or the lighter ink, whichever contrasts more. */
fun editorialInkOn(background: Color): Color {
    val opaque = background.copy(alpha = 1f)
    return if (ContrastClampHelper.calculateContrastRatio(InkDark, opaque) >= ContrastClampHelper.calculateContrastRatio(InkLight, opaque)) InkDark else InkLight
}

/**
 * The theme accent as a mark on the sheet surface (kicker rule, meter fill, link glyph): the
 * contrast-clamped accent, moved in lightness until it stands 3:1 off [LirixColors.surfaceCard].
 */
fun editorialAccent(colors: LirixColors): Color {
    val surface = colors.surfaceCard.copy(alpha = 1f)
    val start = ContrastClampHelper.clampAccentContrast(colors.accentPrimary, colors.isDark).copy(alpha = 1f)
    if (ContrastClampHelper.calculateContrastRatio(start, surface) >= 3.0) return start
    val hsl = ContrastClampHelper.rgbToHsl(start)
    var lightness = hsl[2]
    repeat(50) {
        lightness = if (colors.isDark) (lightness + 0.02f).coerceAtMost(1f) else (lightness - 0.02f).coerceAtLeast(0f)
        val candidate = ContrastClampHelper.hslToRgb(hsl[0], hsl[1], lightness)
        if (ContrastClampHelper.calculateContrastRatio(candidate, surface) >= 3.0) return candidate
    }
    return colors.textPrimary
}

/** Section kicker: a short accent rule and spaced uppercase type; a heading for TalkBack. */
@Composable
fun EditorialKicker(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LirixThemeTokens.colors.textPrimary,
    accent: Color = editorialAccent(LirixThemeTokens.colors)
) {
    Row(modifier.semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 18.dp, height = 3.dp).background(accent))
        Spacer(Modifier.width(10.dp))
        Text(text.uppercase(), style = EditorialType.kicker, color = color, maxLines = 2)
    }
}

/** Full-width 1 dp rule. */
@Composable
fun EditorialHairline(modifier: Modifier = Modifier, color: Color = LirixThemeTokens.colors.textPrimary.copy(alpha = 0.22f)) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

/** Dotted leader between a name and its value, like a table of contents. */
@Composable
fun EditorialDotLeader(modifier: Modifier = Modifier, color: Color = LirixThemeTokens.colors.textPrimary.copy(alpha = 0.35f)) {
    Canvas(modifier.height(8.dp)) {
        drawLine(
            color, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1.4.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.4.dp.toPx(), 4.dp.toPx())), cap = StrokeCap.Round
        )
    }
}

/**
 * A dialog in the editorial type system: accent kicker, serif title, an optional lead, a
 * hairline-framed body and one row of actions. Body scrolls; the actions always stay put, and the
 * heading too unless the window is short (then it scrolls with the body).
 *
 * A full-width [Dialog] (at most 520 dp) rather than `AlertDialog`: the body can hold a text
 * field, which an `AlertDialog` never lets settle under Robolectric UI tests.
 *
 * [artwork] (the subject's own picture, e.g. an album cover) sits above the kicker. A sheet with
 * artwork always scrolls its heading with the body, so on a short window or at a large font the
 * picture never pushes the actions out of the sheet.
 */
@Composable
fun EditorialSheet(
    onDismiss: () -> Unit,
    kicker: String,
    title: String,
    modifier: Modifier = Modifier,
    lead: String? = null,
    dismissible: Boolean = true,
    titleModifier: Modifier = Modifier,
    leadModifier: Modifier = Modifier,
    artwork: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.cardCornerRadius.coerceIn(12.dp, 28.dp))
    Dialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = dismissible, dismissOnClickOutside = dismissible, usePlatformDefaultWidth = false)
    ) {
        BoxWithConstraints(Modifier.padding(horizontal = 20.dp, vertical = 24.dp).widthIn(max = 520.dp).fillMaxWidth()) {
            // A short window (landscape phone, large font) scrolls the heading with the body so the
            // actions are never pushed out of the sheet; otherwise the heading stays put. Decided once
            // per sheet: the keyboard shrinking the window must not re-parent a field being typed in.
            // Artwork that arrives later (a cover decoded off the main thread) switches the mode once.
            val hasArtwork = artwork != null
            val headerScrolls = remember(hasArtwork) { hasArtwork || maxHeight < COMPACT_SHEET_HEIGHT }
            val header: @Composable ColumnScope.() -> Unit = {
                artwork?.let {
                    it()
                    Spacer(Modifier.height(20.dp))
                }
                EditorialKicker(kicker)
                Spacer(Modifier.height(10.dp))
                Text(title, style = EditorialType.serif(24.sp), color = colors.textPrimary, modifier = titleModifier.semantics { heading() })
                lead?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = EditorialType.body, color = colors.textSecondary, modifier = leadModifier)
                }
                Spacer(Modifier.height(16.dp))
            }
            Column(
                modifier.fillMaxWidth().clip(shape).background(colors.surfaceCard).border(1.dp, colors.borderSubtle, shape)
                    .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 8.dp)
            ) {
                if (!headerScrolls) header()
                if (content != null || headerScrolls) {
                    if (!headerScrolls) EditorialHairline(color = colors.borderSubtle)
                    Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        if (headerScrolls) {
                            header()
                            if (content != null) EditorialHairline(color = colors.borderSubtle)
                        }
                        content?.invoke(this)
                    }
                }
                EditorialHairline(color = colors.borderSubtle)
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    content = actions
                )
            }
        }
    }
}

/** Below this height an [EditorialSheet] scrolls its heading together with its body. */
private val COMPACT_SHEET_HEIGHT = 440.dp

/** Uppercase micro label that opens a section of an [EditorialSheet]; a heading for TalkBack. */
@Composable
fun EditorialLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = EditorialType.micro, color = LirixThemeTokens.colors.textPrimary,
        modifier = modifier.padding(top = 18.dp, bottom = 6.dp).semantics { heading() })
}

/**
 * `label ········ value`, read as one phrase ([spoken] when given). The label keeps its natural
 * width (it is never cut); the value takes what is left, right-aligned and wrapping onto further
 * lines if it must, and the dotted leader runs along the first line between them.
 */
@Composable
fun EditorialLedgerRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueStyle: TextStyle = EditorialType.bodyStrong,
    spoken: String? = null,
    maxValueLines: Int = 3
) {
    val colors = LirixThemeTokens.colors
    val semantics = if (spoken != null) Modifier.clearAndSetSemantics { contentDescription = spoken }
    else Modifier.semantics(mergeDescendants = true) {}
    Layout(
        content = {
            Text(label, style = EditorialType.body, color = colors.textSecondary, maxLines = 1, softWrap = false)
            EditorialDotLeader()
            Text(value, style = valueStyle, color = colors.textPrimary, maxLines = maxValueLines, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End)
        },
        modifier = modifier.fillMaxWidth().heightIn(min = 32.dp).then(semantics)
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val minLeader = 16.dp.roundToPx()
        val label = measurables[0].measure(Constraints(maxWidth = width))
        val valueRoom = (width - label.width - gap * 2 - minLeader).coerceAtLeast(width / 3)
        val value = measurables[2].measure(Constraints(maxWidth = valueRoom))
        val leaderWidth = (width - label.width - value.width - gap * 2).coerceAtLeast(0)
        val leader = measurables[1].measure(Constraints.fixedWidth(leaderWidth))
        // A one-line row stays 32 dp; a wrapped value keeps the same breathing room above and below
        // instead of touching its neighbours.
        val pad = 7.dp.roundToPx()
        val height = (maxOf(label.height, value.height) + pad * 2).coerceAtLeast(constraints.minHeight)
        val wrapped = value.height > label.height * 1.5f
        layout(width, height) {
            if (wrapped) {
                // Label and leader sit on the value's first line.
                val top = (height - value.height) / 2
                label.placeRelative(0, top)
                leader.placeRelative(label.width + gap, top + (label.height - leader.height) / 2)
                value.placeRelative(width - value.width, top)
            } else {
                label.placeRelative(0, (height - label.height) / 2)
                leader.placeRelative(label.width + gap, (height - leader.height) / 2)
                value.placeRelative(width - value.width, (height - value.height) / 2)
            }
        }
    }
}

/**
 * A labelled share as an editorial meter: label and tabular figure on one line, a 3 dp rule
 * filled to [percent] beneath. Read by TalkBack as [spoken].
 */
@Composable
fun EditorialMeter(label: String, percent: Int, spoken: String, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val value = percent.coerceIn(0, 100)
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp).clearAndSetSemantics { contentDescription = spoken },
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(label, style = EditorialType.body, color = colors.textSecondary, modifier = Modifier.weight(1f), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(12.dp))
            Text("$value", style = EditorialType.numeral(17.sp), color = colors.textPrimary, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().height(3.dp).background(colors.textPrimary.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(value / 100f).fillMaxHeight().background(editorialAccent(colors)))
        }
    }
}

/**
 * A quiet outlined link to an outside page: [title] over the single-line [detail] (an address
 * without scheme, cut at the end rather than broken), with an "opens elsewhere" glyph. ≥ 48 dp,
 * read by TalkBack as [spoken].
 */
@Composable
fun EditorialLinkRow(title: String, detail: String, spoken: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.cardCornerRadius.coerceIn(8.dp, 14.dp))
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).border(1.dp, colors.borderSubtle, shape)
            .clickable(role = Role.Button, onClickLabel = title, onClick = onClick)
            .clearAndSetSemantics { contentDescription = spoken }
            .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = EditorialType.label, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = EditorialType.caption, color = colors.textSecondary, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = editorialAccent(colors), modifier = Modifier.size(18.dp))
    }
}

/** The one filled action of a sheet: accent block with its own on-accent ink, ≥ 48 dp. */
@Composable
fun EditorialPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.pillCornerRadius.coerceAtMost(24.dp))
    Box(
        modifier.heightIn(min = 48.dp).clip(shape).background(if (enabled) colors.accentPrimary else colors.surfaceElevated)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = EditorialType.label, color = if (enabled) editorialInkOn(colors.accentPrimary) else colors.textSecondary, maxLines = 1)
    }
}

/** A quiet action of a sheet (cancel, secondary steps), in body ink rather than accent. */
@Composable
fun EditorialTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = LirixThemeTokens.colors.textPrimary)) {
        Text(text, style = EditorialType.label, maxLines = 1)
    }
}
