package com.lirix.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.ui.components.matteRecessed
import com.lirix.app.ui.components.softLine
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * Personal notes of the current song. The corner shows one thing at a time: «Done» while the
 * keyboard is up (the quick bar with «Save» is hidden then), the saved state otherwise.
 */
@Composable
internal fun NotesPane(
    text: String,
    onTextChange: (String) -> Unit,
    dirty: Boolean,
    onSave: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    fontScale: Float,
    modifier: Modifier = Modifier
) {
    val colors = LirixThemeTokens.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val title = stringResource(R.string.notes_title)
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp)

    Column(modifier.fillMaxSize().padding(bottom = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = labelStyle, color = colors.textSecondary, modifier = Modifier.weight(1f))
            if (focused) {
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) {
                            keyboard?.hide()
                            focusManager.clearFocus()
                            onFocusChange(false)
                            onSave()
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(stringResource(R.string.action_done), style = labelStyle.copy(fontWeight = FontWeight.SemiBold), color = colors.accentPrimary)
                }
            } else if (dirty || text.isNotBlank()) {
                Text(
                    stringResource(if (dirty) R.string.notes_status_changed else R.string.notes_status_saved),
                    style = labelStyle,
                    color = colors.accentPrimary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }
        val shape = remember { RoundedCornerShape(14.dp) }
        val textStyle = MaterialTheme.typography.bodyMedium.copy(
            fontSize = (16 * fontScale).sp, lineHeight = (23 * fontScale).sp, color = colors.textPrimary
        )
        BasicTextField(
            value = text,
            onValueChange = onTextChange,
            interactionSource = source,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.accentPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("notes-editor")
                .semantics { contentDescription = title }
                .onFocusChanged { onFocusChange(it.isFocused) },
            decorationBox = { field ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .matteRecessed(colors, shape)
                        .border(if (focused) 1.5.dp else 1.dp, if (focused) colors.accentPrimary else colors.softLine, shape)
                        .padding(horizontal = 14.dp, vertical = 13.dp)
                ) {
                    if (text.isEmpty()) Text(stringResource(R.string.notes_examples_hint), style = textStyle, color = colors.textMuted)
                    field()
                }
            }
        )
    }
}
