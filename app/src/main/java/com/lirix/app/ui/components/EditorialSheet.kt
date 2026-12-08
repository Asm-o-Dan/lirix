package com.lirix.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.wrapped.DotLeader
import com.lirix.app.ui.wrapped.HairlineRule
import com.lirix.app.ui.wrapped.WrappedKicker
import com.lirix.app.ui.wrapped.WrappedType
import com.lirix.app.ui.wrapped.onAccent

/**
 * A dialog in the editorial type system of Wrapped: accent kicker, serif title, an optional lead,
 * a hairline-framed body and one row of actions. No backdrop, glow or artwork: the hierarchy is
 * carried by type and rules alone. Body scrolls; the title and actions stay put.
 *
 * A full-width [Dialog] rather than `AlertDialog`: the body can hold a text field, which an
 * `AlertDialog` never lets settle under Robolectric UI tests.
 */
@Composable
internal fun EditorialSheet(
    onDismiss: () -> Unit,
    kicker: String,
    title: String,
    modifier: Modifier = Modifier,
    lead: String? = null,
    dismissible: Boolean = true,
    actions: @Composable RowScope.() -> Unit,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.cardCornerRadius.coerceIn(12.dp, 28.dp))
    Dialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = dismissible, dismissOnClickOutside = dismissible)
    ) {
        Column(
            modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp).widthIn(max = 520.dp)
                .clip(shape).background(colors.surfaceCard).border(1.dp, colors.borderSubtle, shape)
                .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 8.dp)
        ) {
            WrappedKicker(kicker)
            Spacer(Modifier.height(10.dp))
            Text(title, style = WrappedType.serif(24.sp), color = colors.textPrimary, modifier = Modifier.semantics { heading() })
            lead?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = LirixMobileTypography.bodyMedium, color = colors.textSecondary)
            }
            Spacer(Modifier.height(16.dp))
            if (content != null) {
                HairlineRule(color = colors.borderSubtle)
                Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
            }
            HairlineRule(color = colors.borderSubtle)
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = actions
            )
        }
    }
}

/** Uppercase micro label that opens a section of an [EditorialSheet]; a heading for TalkBack. */
@Composable
internal fun EditorialLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = WrappedType.micro, color = LirixThemeTokens.colors.textPrimary,
        modifier = modifier.padding(top = 18.dp, bottom = 6.dp).semantics { heading() })
}

/** Sans type for controls inside a sheet (switch labels, options, fields); serif stays for titles. */
internal object EditorialText {
    val control = TextStyle(fontFamily = GolosTextFontFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp)
    val field = TextStyle(fontFamily = GolosTextFontFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp)
}

/**
 * `label ········ value`, read as one phrase. The label is never cut: it takes its natural width,
 * the value takes what is left (wrapping if it must) and the dotted leader fills the gap.
 */
@Composable
internal fun EditorialLedgerRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueStyle: TextStyle = LirixMobileTypography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
) {
    val colors = LirixThemeTokens.colors
    Row(modifier.fillMaxWidth().heightIn(min = 32.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = LirixMobileTypography.bodyMedium, color = colors.textSecondary, maxLines = 1)
        DotLeader(Modifier.weight(1f).padding(horizontal = 8.dp))
        Text(value, style = valueStyle, color = colors.textPrimary, maxLines = 2, textAlign = TextAlign.End)
    }
}

/** The one filled action of a sheet: accent block with its own on-accent ink, ≥ 48 dp. */
@Composable
internal fun EditorialPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = LirixThemeTokens.colors
    val shape = RoundedCornerShape(colors.pillCornerRadius.coerceAtMost(24.dp))
    Box(
        modifier.heightIn(min = 48.dp).clip(shape).background(if (enabled) colors.accentPrimary else colors.surfaceElevated)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = LirixMobileTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) colors.onAccent() else colors.textSecondary, maxLines = 1)
    }
}

/** A quiet action of a sheet (cancel, secondary steps), in body ink rather than accent. */
@Composable
internal fun EditorialTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = LirixThemeTokens.colors.textPrimary)) {
        Text(text, style = LirixMobileTypography.labelLarge, maxLines = 1)
    }
}
