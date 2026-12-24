package com.lirix.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.translations.TranslationLanguages
import com.lirix.app.ui.components.EditorialHairline
import com.lirix.app.ui.components.EditorialKicker
import com.lirix.app.ui.components.EditorialPrimaryButton
import com.lirix.app.ui.components.EditorialSheet
import com.lirix.app.ui.components.EditorialTextButton
import com.lirix.app.ui.components.EditorialType
import com.lirix.app.ui.components.editorialAccent
import com.lirix.app.ui.components.editorialInkOn
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * The three linear stages of Teach Mode (ROADMAP A4):
 * 1. [SELECT]     — navigate to a song page and pick a lyrics/chords fragment («Выберите фрагмент»).
 * 2. [SAVE]       — a valid block is selected; refine if needed and save it («Сохранить для песни»).
 * 3. [CHECK_SITE] — manual binding is already saved (AGENTS 7.3); optionally verify and remember the site («Проверить сайт»).
 */
internal enum class TeachStage { SELECT, SAVE, CHECK_SITE }

internal fun resolveTeachStage(hasSavedBinding: Boolean, hasValidSelection: Boolean): TeachStage = when {
    hasSavedBinding -> TeachStage.CHECK_SITE
    hasValidSelection -> TeachStage.SAVE
    else -> TeachStage.SELECT
}

internal data class TeachDockState(
    val isInspectorMode: Boolean,
    val hasValidSelection: Boolean,
    val hasSavedBinding: Boolean,
    val hasTargetTrack: Boolean,
    val trackTitle: String,
    val domain: String,
    val selectedLinesCount: Int,
    val strippedBlocksCount: Int,
    val canNarrow: Boolean,
    val contentType: TargetContentType,
    val isSavingBinding: Boolean,
    val bindingError: Boolean,
    val targetLanguage: String = "ru",
    val isAutoDetecting: Boolean = false,
    val canAutoDetect: Boolean = domain.isNotBlank()
) {
    val stage: TeachStage get() = resolveTeachStage(hasSavedBinding, hasValidSelection)
}

/**
 * Staged bottom command dock for Teach Mode (ROADMAP A4, `LIRIX_LIBRARY_TEACH_20261107.md`).
 *
 * Shows one primary command per stage («Выберите фрагмент» -> «Сохранить для песни» -> «Проверить сайт»).
 * Selection refinement controls («Сузить / Расширить / Убрать лишнее / Сброс») stay tucked inside
 * the collapsible «Изменить выделение» panel so the primary flow remains uncluttered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeachStageDock(
    state: TeachDockState,
    onStartSelection: () -> Unit,
    onStopSelection: () -> Unit,
    onContentTypeSelected: (TargetContentType) -> Unit,
    onNarrow: () -> Unit,
    onExpand: () -> Unit,
    onEnterStripMode: () -> Unit,
    onResetSelection: () -> Unit,
    onOpenPreview: () -> Unit,
    onSaveForTrack: () -> Unit,
    onCheckSite: () -> Unit,
    onFinishWithoutSiteCheck: () -> Unit,
    modifier: Modifier = Modifier,
    onTargetLanguageSelected: (String) -> Unit = {},
    onAutoDetect: () -> Unit = {}
) {
    val tokens = LirixThemeTokens.colors
    val accent = editorialAccent(tokens)
    val onAccent = editorialInkOn(tokens.accentPrimary)
    var selectionToolsExpanded by rememberSaveable(state.hasValidSelection) { mutableStateOf(false) }
    var stripHintVisible by rememberSaveable(state.hasValidSelection) { mutableStateOf(false) }

    Surface(
        color = tokens.surfaceCard,
        border = BorderStroke(1.dp, tokens.borderSubtle),
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        modifier = modifier.fillMaxWidth().testTag("teach-stage-dock")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (state.stage) {
                TeachStage.SELECT -> {
                    EditorialKicker(stringResource(R.string.teach_stage_select_kicker), modifier = Modifier.testTag("teach-stage-kicker"))
                    if (!state.isInspectorMode) {
                        Text(
                            text = stringResource(R.string.teach_stage_select_hint),
                            style = EditorialType.caption,
                            color = tokens.textSecondary
                        )
                        Button(
                            onClick = onStartSelection,
                            enabled = !state.isAutoDetecting,
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accentPrimary, contentColor = onAccent),
                            shape = RoundedCornerShape(tokens.pillCornerRadius.coerceAtMost(24.dp)),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("teach-primary-action")
                        ) {
                            Icon(Icons.Default.TouchApp, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.teach_stage_select_cta),
                                style = EditorialType.label,
                                color = onAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onAutoDetect,
                            enabled = state.canAutoDetect && !state.isAutoDetecting,
                            shape = RoundedCornerShape(tokens.pillCornerRadius.coerceAtMost(24.dp)),
                            border = BorderStroke(
                                1.dp,
                                if (state.canAutoDetect && !state.isAutoDetecting) accent else tokens.borderSubtle
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = tokens.surfaceElevated,
                                contentColor = tokens.textPrimary
                            ),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("teach-auto-detect-button")
                        ) {
                            if (state.isAutoDetecting) {
                                CircularProgressIndicator(
                                    color = accent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp).testTag("teach-auto-detect-progress")
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.teach_auto_detect_running),
                                    style = EditorialType.label,
                                    color = tokens.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = if (state.canAutoDetect) accent else tokens.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.teach_auto_detect_cta),
                                    style = EditorialType.label,
                                    color = if (state.canAutoDetect) tokens.textPrimary else tokens.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(tokens.surfaceElevated)
                                .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                                .testTag("teach-picking-banner"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.TouchApp, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.teach_stage_picking_hint),
                                style = EditorialType.body,
                                color = tokens.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            EditorialTextButton(
                                text = stringResource(R.string.teach_mode_surf),
                                onClick = onStopSelection,
                                modifier = Modifier.testTag("teach-switch-browse")
                            )
                        }
                    }
                }

                TeachStage.SAVE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            EditorialKicker(stringResource(R.string.teach_stage_save_kicker), modifier = Modifier.testTag("teach-stage-kicker"))
                            val linesText = pluralStringResource(R.plurals.teach_lines_count, state.selectedLinesCount, state.selectedLinesCount)
                            val metaText = if (state.strippedBlocksCount > 0) {
                                "$linesText · " + pluralStringResource(R.plurals.teach_stripped_count, state.strippedBlocksCount, state.strippedBlocksCount)
                            } else linesText
                            Text(metaText, style = EditorialType.caption, color = tokens.textSecondary, modifier = Modifier.testTag("teach-selection-meta"))
                        }
                        EditorialTextButton(
                            text = stringResource(R.string.teach_preview_selection),
                            onClick = onOpenPreview,
                            enabled = !state.isSavingBinding,
                            modifier = Modifier.testTag("teach-preview-button")
                        )
                    }

                    // Content type selector (Lyrics / Chords / LRC)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TeachContentTypeChip(
                            selected = state.contentType == TargetContentType.LYRICS,
                            label = stringResource(R.string.teach_type_lyrics),
                            icon = { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            onClick = { onContentTypeSelected(TargetContentType.LYRICS) },
                            modifier = Modifier.testTag("teach-type-lyrics")
                        )
                        TeachContentTypeChip(
                            selected = state.contentType == TargetContentType.CHORDS,
                            label = stringResource(R.string.teach_type_chords),
                            icon = { Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            onClick = { onContentTypeSelected(TargetContentType.CHORDS) },
                            modifier = Modifier.testTag("teach-type-chords")
                        )
                        TeachContentTypeChip(
                            selected = state.contentType == TargetContentType.SYNCED,
                            label = stringResource(R.string.teach_type_synced_short),
                            icon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            onClick = { onContentTypeSelected(TargetContentType.SYNCED) },
                            modifier = Modifier.testTag("teach-type-synced")
                        )
                        TeachContentTypeChip(
                            selected = state.contentType == TargetContentType.TRANSLATION,
                            label = stringResource(R.string.teach_type_translation),
                            icon = { Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            onClick = { onContentTypeSelected(TargetContentType.TRANSLATION) },
                            modifier = Modifier.testTag("teach-type-translation")
                        )
                    }

                    if (state.contentType == TargetContentType.TRANSLATION) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.teach_translation_lang_label),
                                style = EditorialType.caption,
                                color = tokens.textSecondary
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().testTag("teach-translation-languages"),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val activeLang = TranslationLanguages.validated(state.targetLanguage)
                                TranslationLanguages.shortList(activeLang).forEach { (code, label) ->
                                    FilterChip(
                                        selected = code == activeLang,
                                        onClick = { onTargetLanguageSelected(code) },
                                        label = { Text(label, style = LirixMobileTypography.labelMedium) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = tokens.surfaceElevated,
                                            labelColor = tokens.textSecondary,
                                            selectedContainerColor = accent.copy(alpha = 0.18f),
                                            selectedLabelColor = accent
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = code == activeLang,
                                            borderColor = tokens.borderSubtle,
                                            selectedBorderColor = accent
                                        ),
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("teach-lang-$code")
                                    )
                                }
                            }
                        }
                    }

                    // Collapsible «Изменить выделение» block: «Сузить / Расширить / Убрать лишнее / Сброс»
                    EditorialHairline(color = tokens.borderSubtle)
                    val toggleLabel = stringResource(R.string.teach_change_selection)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(enabled = !state.isSavingBinding, role = Role.Button) {
                                selectionToolsExpanded = !selectionToolsExpanded
                            }
                            .semantics {
                                stateDescription = if (selectionToolsExpanded) "expanded" else "collapsed"
                            }
                            .testTag("teach-selection-tools-toggle"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = toggleLabel,
                            style = EditorialType.label,
                            color = tokens.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (selectionToolsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = tokens.textSecondary
                        )
                    }

                    AnimatedVisibility(visible = selectionToolsExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth().testTag("teach-selection-tools-panel"),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ToolButton(
                                    label = stringResource(R.string.teach_narrow),
                                    enabled = state.canNarrow && !state.isSavingBinding,
                                    onClick = onNarrow,
                                    modifier = Modifier.testTag("teach-tool-narrow")
                                )
                                ToolButton(
                                    label = stringResource(R.string.teach_expand),
                                    enabled = !state.isSavingBinding,
                                    onClick = onExpand,
                                    modifier = Modifier.testTag("teach-tool-expand")
                                )
                                ToolButton(
                                    label = stringResource(R.string.teach_strip_extra),
                                    enabled = !state.isSavingBinding,
                                    highlighted = stripHintVisible,
                                    onClick = {
                                        stripHintVisible = !stripHintVisible
                                        if (stripHintVisible) onEnterStripMode()
                                    },
                                    modifier = Modifier.testTag("teach-tool-strip")
                                )
                                ToolButton(
                                    label = stringResource(R.string.teach_reset),
                                    enabled = !state.isSavingBinding,
                                    onClick = {
                                        stripHintVisible = false
                                        selectionToolsExpanded = false
                                        onResetSelection()
                                    },
                                    modifier = Modifier.testTag("teach-tool-reset")
                                )
                            }
                            if (stripHintVisible) {
                                Text(
                                    text = stringResource(R.string.teach_strip_hint),
                                    style = EditorialType.caption,
                                    color = accent,
                                    modifier = Modifier.testTag("teach-strip-hint")
                                )
                            }
                        }
                    }

                    if (state.bindingError) {
                        Text(
                            text = stringResource(R.string.teach_bind_failed),
                            style = EditorialType.caption,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("teach-bind-error")
                        )
                    }

                    val primaryText = when {
                        !state.hasTargetTrack -> stringResource(R.string.teach_stage_check_cta)
                        state.bindingError -> stringResource(R.string.lookup_retry)
                        else -> stringResource(R.string.teach_save_selection)
                    }
                    Button(
                        onClick = if (state.hasTargetTrack) onSaveForTrack else onCheckSite,
                        enabled = !state.isSavingBinding,
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accentPrimary, contentColor = onAccent),
                        shape = RoundedCornerShape(tokens.pillCornerRadius.coerceAtMost(24.dp)),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("teach-primary-action")
                    ) {
                        if (state.isSavingBinding) {
                            CircularProgressIndicator(color = onAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        } else {
                            Text(
                                text = primaryText,
                                style = EditorialType.label,
                                color = onAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                TeachStage.CHECK_SITE -> {
                    EditorialKicker(stringResource(R.string.teach_stage_check_kicker), modifier = Modifier.testTag("teach-stage-kicker"))
                    val checkSummary = if (state.contentType == TargetContentType.TRANSLATION) {
                        val langLabel = TranslationLanguages.labels[TranslationLanguages.validated(state.targetLanguage)] ?: state.targetLanguage
                        stringResource(R.string.teach_stage_check_translation_summary, langLabel, state.trackTitle, state.domain)
                    } else {
                        stringResource(R.string.teach_stage_check_summary, state.trackTitle, state.domain)
                    }
                    Text(
                        text = checkSummary,
                        style = EditorialType.body,
                        color = tokens.textPrimary,
                        modifier = Modifier.testTag("teach-check-summary")
                    )
                    Text(
                        text = stringResource(R.string.teach_stage_check_privacy),
                        style = EditorialType.caption,
                        color = tokens.textSecondary,
                        modifier = Modifier.testTag("teach-check-privacy")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EditorialTextButton(
                            text = stringResource(R.string.teach_stage_done),
                            onClick = onFinishWithoutSiteCheck,
                            modifier = Modifier.testTag("teach-done-without-rule")
                        )
                        Button(
                            onClick = onCheckSite,
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accentPrimary, contentColor = onAccent),
                            shape = RoundedCornerShape(tokens.pillCornerRadius.coerceAtMost(24.dp)),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("teach-primary-action")
                        ) {
                            Text(
                                text = stringResource(R.string.teach_stage_check_cta),
                                style = EditorialType.label,
                                color = onAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Separate editorial sheet for previewing the selected text without cluttering the bottom dock. */
@Composable
internal fun TeachSelectionPreviewSheet(
    selectedText: String,
    linesCount: Int,
    canSave: Boolean,
    isSaving: Boolean,
    bindingError: Boolean,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    translationLanguage: String? = null,
    sourceDomain: String? = null
) {
    val tokens = LirixThemeTokens.colors
    val linesLabel = pluralStringResource(R.plurals.teach_lines_count, linesCount, linesCount)
    val lead = if (translationLanguage != null) {
        val langLabel = TranslationLanguages.labels[TranslationLanguages.validated(translationLanguage)] ?: translationLanguage
        val source = sourceDomain?.takeIf { it.isNotBlank() } ?: "Teach Mode"
        stringResource(R.string.teach_preview_translation_meta, langLabel, source, linesLabel)
    } else linesLabel
    EditorialSheet(
        onDismiss = onDismiss,
        dismissible = !isSaving,
        kicker = stringResource(R.string.teach_stage_save_kicker),
        title = stringResource(R.string.teach_preview_selection),
        lead = lead,
        modifier = Modifier.testTag("teach-preview-sheet"),
        actions = {
            EditorialTextButton(
                text = stringResource(R.string.teach_change_selection),
                onClick = onDismiss,
                enabled = !isSaving,
                modifier = Modifier.testTag("teach-preview-back")
            )
            if (canSave) {
                EditorialPrimaryButton(
                    text = stringResource(if (bindingError) R.string.lookup_retry else R.string.teach_save_selection),
                    onClick = onSave,
                    enabled = !isSaving && selectedText.isNotBlank(),
                    modifier = Modifier.testTag("teach-preview-save")
                )
            }
        }
    ) {
        Spacer(Modifier.height(12.dp))
        Text(selectedText, style = EditorialType.body, color = tokens.textPrimary)
        if (bindingError) {
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.teach_bind_failed), style = EditorialType.caption, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ToolButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val tokens = LirixThemeTokens.colors
    val accent = editorialAccent(tokens)
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (highlighted) accent else tokens.borderSubtle),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (highlighted) accent.copy(alpha = 0.14f) else tokens.surfaceElevated,
            contentColor = if (highlighted) accent else tokens.textPrimary
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Text(label, style = EditorialType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun TeachContentTypeChip(
    selected: Boolean,
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LirixThemeTokens.colors
    val accent = editorialAccent(tokens)
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = LirixMobileTypography.labelMedium) },
        leadingIcon = icon,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = tokens.surfaceElevated,
            labelColor = tokens.textSecondary,
            iconColor = tokens.textSecondary,
            selectedContainerColor = accent.copy(alpha = 0.18f),
            selectedLabelColor = accent,
            selectedLeadingIconColor = accent
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = tokens.borderSubtle,
            selectedBorderColor = accent
        ),
        modifier = modifier.heightIn(min = 48.dp)
    )
}
