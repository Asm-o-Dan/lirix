package com.lirix.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.ui.LibrarySearchField
import com.lirix.app.ui.LibrarySearchScope
import com.lirix.app.ui.librarySearchScope
import com.lirix.app.ui.theme.LirixThemeTokens

internal fun LibrarySearchField.labelRes(): Int = when (this) {
    LibrarySearchField.TITLE -> R.string.library_search_field_title
    LibrarySearchField.ARTIST -> R.string.library_search_field_artist
    LibrarySearchField.TEXT -> R.string.library_search_field_text
    LibrarySearchField.CHORDS -> R.string.library_search_field_chords
}

/** Text of the scope chip: «Всё», the one selected field, or «Название +N» (first field in menu order). */
@Composable
internal fun librarySearchScopeLabel(selected: Set<LibrarySearchField>): String = when (val scope = librarySearchScope(selected)) {
    LibrarySearchScope.All -> stringResource(R.string.library_search_scope_all)
    is LibrarySearchScope.Single -> stringResource(scope.field.labelRes())
    is LibrarySearchScope.FirstPlus -> stringResource(R.string.library_search_scope_more, stringResource(scope.first.labelRes()), scope.more)
}

/**
 * The scope pill inside the library search field (`.sdd/intake/LIRIX_LIBRARY_TEACH_20261107.md` §1):
 * a hairline pill with the current scope and a menu of field checkboxes. Selection applies at once;
 * the last selected field cannot be cleared; «Выбрать всё» stays available. The pill is drawn small
 * but answers a ≥ 48 dp touch area, and TalkBack reads it as «Где искать: …».
 */
@Composable
internal fun LibrarySearchFields(selected: Set<LibrarySearchField>, onChange: (Set<LibrarySearchField>) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = LirixThemeTokens.colors
    val pill = RoundedCornerShape(colors.pillCornerRadius.coerceAtMost(14.dp))
    val label = librarySearchScopeLabel(selected)
    val spoken = stringResource(R.string.library_search_scope_a11y, label)
    Box {
        Box(
            Modifier.testTag("library-search-scope")
                .heightIn(min = 48.dp).widthIn(min = 48.dp, max = 136.dp)
                .clip(pill)
                .clickable(role = Role.Button) { expanded = !expanded }
                .clearAndSetSemantics { contentDescription = spoken }
                .padding(start = 2.dp, end = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                Modifier.border(1.dp, colors.borderSubtle, pill).padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, style = EditorialType.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
        DropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false },
            containerColor = colors.surfaceCard,
            border = BorderStroke(1.dp, colors.borderSubtle),
            shape = RoundedCornerShape(colors.cardCornerRadius.coerceIn(8.dp, 14.dp))
        ) {
            val all = selected.size == LibrarySearchField.entries.size
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_search_fields_select_all), style = EditorialText.control, color = colors.textPrimary) },
                onClick = { onChange(LibrarySearchField.entries.toSet()) },
                trailingIcon = { if (all) Icon(Icons.Default.Check, contentDescription = null, tint = editorialAccent(colors)) },
                modifier = Modifier.heightIn(min = 48.dp)
            )
            EditorialHairline(color = colors.borderSubtle)
            LibrarySearchField.entries.forEach { field ->
                DropdownMenuItem(
                    text = {
                        Surface(shape = pill, color = colors.surfaceElevated, border = BorderStroke(1.dp, colors.borderSubtle)) {
                            Text(stringResource(field.labelRes()), modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                style = EditorialType.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.textPrimary)
                        }
                    },
                    leadingIcon = {
                        Checkbox(checked = field in selected, onCheckedChange = null,
                            colors = CheckboxDefaults.colors(checkedColor = editorialAccent(colors), checkmarkColor = editorialInkOn(editorialAccent(colors))))
                    },
                    enabled = selected.size > 1 || field !in selected,
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { onChange(if (field in selected) selected - field else selected + field) }
                )
            }
        }
    }
}
