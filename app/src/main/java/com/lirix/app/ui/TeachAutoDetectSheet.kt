package com.lirix.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.AutoDetectRejection
import com.lirix.app.feature.lyrics.ContentBlockAutoDetector
import com.lirix.app.feature.lyrics.ContentBlockDetection
import com.lirix.app.translations.TranslationLanguages
import com.lirix.app.ui.components.EditorialHairline
import com.lirix.app.ui.components.EditorialLabel
import com.lirix.app.ui.components.EditorialLedgerRow
import com.lirix.app.ui.components.EditorialPrimaryButton
import com.lirix.app.ui.components.EditorialSheet
import com.lirix.app.ui.components.EditorialTextButton
import com.lirix.app.ui.components.EditorialType
import com.lirix.app.ui.components.editorialAccent
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import org.json.JSONArray
import kotlin.math.roundToInt

/** Captured page snapshot + detector outcome for the Teach Mode auto-detect preview (ROADMAP Н2). */
internal data class TeachAutoDetectSession(
    val pageHtml: String,
    val domain: String,
    val contentType: TargetContentType,
    val detection: ContentBlockDetection
)

/** Runs pure Jsoup [ContentBlockAutoDetector] for the selected Teach Mode content type (zero network). */
internal fun detectContentBlockForTeach(
    html: String,
    contentType: TargetContentType,
    trackTitle: String?,
    trackArtist: String?
): ContentBlockDetection = ContentBlockAutoDetector.detect(
    html = html,
    mode = contentType.ruleMode,
    trackTitle = trackTitle,
    trackArtist = trackArtist
)

/** Encodes auto-detected strip selectors into the JSON array format used by TeachModeScreen. */
internal fun encodeStripSelectorsJson(stripSelectors: List<String>): String =
    JSONArray(stripSelectors).toString()

/** Maps every [AutoDetectRejection] to a clear, localized explanation (SPEC-TEACH-H2-01, AGENTS 7.4). */
@StringRes
internal fun autoDetectRejectionStringRes(reason: AutoDetectRejection): Int = when (reason) {
    AutoDetectRejection.EMPTY_PAGE -> R.string.teach_auto_detect_reject_empty
    AutoDetectRejection.TITLE_MISMATCH -> R.string.teach_auto_detect_reject_title_mismatch
    AutoDetectRejection.SONG_LIST_PAGE -> R.string.teach_auto_detect_reject_song_list
    AutoDetectRejection.COMMENTS_DOMINANT -> R.string.teach_auto_detect_reject_comments
    AutoDetectRejection.BILINGUAL_AMBIGUOUS -> R.string.teach_auto_detect_reject_bilingual
    AutoDetectRejection.NO_CHORDS_FOUND -> R.string.teach_auto_detect_reject_no_chords
    AutoDetectRejection.NO_SYNCED_LRC_FOUND -> R.string.teach_auto_detect_reject_no_synced
    AutoDetectRejection.UNSTABLE_SELECTOR -> R.string.teach_auto_detect_reject_unstable
    AutoDetectRejection.LOW_CONFIDENCE -> R.string.teach_auto_detect_reject_low_confidence
}

/**
 * Editorial preview sheet for Teach Mode automatic block detection (ROADMAP Н2, slice 2).
 *
 * Allows switching content type (Lyrics / Chords / LRC / Translation) on the already-captured HTML
 * with zero extra network calls, shows the synthesized CSS selector, stripped clutter count, and
 * extracted text preview, or explains transparently why the page was rejected and offers one-tap
 * fallback to manual selection.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TeachAutoDetectPreviewSheet(
    session: TeachAutoDetectSession,
    canSave: Boolean,
    isSaving: Boolean,
    bindingError: Boolean,
    targetLanguage: String,
    onContentTypeSelected: (TargetContentType) -> Unit,
    onTargetLanguageSelected: (String) -> Unit,
    onApplyAndSave: (ContentBlockDetection.Detected) -> Unit,
    onEditSelection: (ContentBlockDetection.Detected) -> Unit,
    onSelectManually: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LirixThemeTokens.colors
    val accent = editorialAccent(tokens)
    val detection = session.detection
    val detected = detection as? ContentBlockDetection.Detected
    val rejected = detection as? ContentBlockDetection.Rejected
    val confidencePercent = detected?.let { (it.confidence * 100f).roundToInt().coerceIn(0, 100) } ?: 0

    val lead = if (detected != null) {
        val linesLabel = pluralStringResource(R.plurals.teach_lines_count, detected.lineCount, detected.lineCount)
        val site = session.domain.ifBlank { "Teach Mode" }
        if (session.contentType == TargetContentType.TRANSLATION) {
            val langLabel = TranslationLanguages.labels[TranslationLanguages.validated(targetLanguage)] ?: targetLanguage
            stringResource(R.string.teach_preview_translation_meta, langLabel, site, linesLabel)
        } else {
            stringResource(R.string.teach_auto_detect_meta, site, linesLabel, confidencePercent)
        }
    } else {
        session.domain.takeIf { it.isNotBlank() }
    }

    EditorialSheet(
        onDismiss = onDismiss,
        dismissible = !isSaving,
        kicker = stringResource(R.string.teach_auto_detect_kicker),
        title = stringResource(
            if (detected != null) R.string.teach_auto_detect_found_title
            else R.string.teach_auto_detect_rejected_title
        ),
        lead = lead,
        modifier = Modifier.testTag("teach-autodetect-sheet"),
        actions = {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (detected != null) {
                    EditorialTextButton(
                        text = stringResource(R.string.teach_auto_detect_edit_manual),
                        onClick = { onEditSelection(detected) },
                        enabled = !isSaving,
                        modifier = Modifier.testTag("teach-autodetect-edit")
                    )
                    val primaryLabel = when {
                        !canSave -> stringResource(R.string.teach_auto_detect_use_block)
                        bindingError -> stringResource(R.string.lookup_retry)
                        else -> stringResource(R.string.teach_save_selection)
                    }
                    EditorialPrimaryButton(
                        text = primaryLabel,
                        onClick = { onApplyAndSave(detected) },
                        enabled = !isSaving && detected.extractedText.isNotBlank(),
                        modifier = Modifier.testTag("teach-autodetect-apply")
                    )
                } else {
                    EditorialTextButton(
                        text = stringResource(R.string.teach_close),
                        onClick = onDismiss,
                        enabled = !isSaving,
                        modifier = Modifier.testTag("teach-autodetect-close")
                    )
                    EditorialPrimaryButton(
                        text = stringResource(R.string.teach_auto_detect_pick_manual),
                        onClick = onSelectManually,
                        enabled = !isSaving,
                        modifier = Modifier.testTag("teach-autodetect-manual")
                    )
                }
            }
        }
    ) {
        Spacer(Modifier.height(12.dp))
        // Mode chips let the user switch type on the same captured HTML (e.g. LYRICS -> TRANSLATION or CHORDS -> LYRICS).
        FlowRow(
            modifier = Modifier.fillMaxWidth().testTag("teach-autodetect-modes"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TeachContentTypeChip(
                selected = session.contentType == TargetContentType.LYRICS,
                label = stringResource(R.string.teach_type_lyrics),
                icon = { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp)) },
                onClick = { if (!isSaving) onContentTypeSelected(TargetContentType.LYRICS) },
                modifier = Modifier.testTag("teach-autodetect-type-lyrics")
            )
            TeachContentTypeChip(
                selected = session.contentType == TargetContentType.CHORDS,
                label = stringResource(R.string.teach_type_chords),
                icon = { Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp)) },
                onClick = { if (!isSaving) onContentTypeSelected(TargetContentType.CHORDS) },
                modifier = Modifier.testTag("teach-autodetect-type-chords")
            )
            TeachContentTypeChip(
                selected = session.contentType == TargetContentType.SYNCED,
                label = stringResource(R.string.teach_type_synced_short),
                icon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp)) },
                onClick = { if (!isSaving) onContentTypeSelected(TargetContentType.SYNCED) },
                modifier = Modifier.testTag("teach-autodetect-type-synced")
            )
            TeachContentTypeChip(
                selected = session.contentType == TargetContentType.TRANSLATION,
                label = stringResource(R.string.teach_type_translation),
                icon = { Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp)) },
                onClick = { if (!isSaving) onContentTypeSelected(TargetContentType.TRANSLATION) },
                modifier = Modifier.testTag("teach-autodetect-type-translation")
            )
        }

        if (session.contentType == TargetContentType.TRANSLATION) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.teach_translation_lang_label),
                    style = EditorialType.caption,
                    color = tokens.textSecondary
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth().testTag("teach-autodetect-languages"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val activeLang = TranslationLanguages.validated(targetLanguage)
                    TranslationLanguages.shortList(activeLang).forEach { (code, label) ->
                        FilterChip(
                            selected = code == activeLang,
                            onClick = { if (!isSaving) onTargetLanguageSelected(code) },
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
                            modifier = Modifier.heightIn(min = 48.dp).testTag("teach-autodetect-lang-$code")
                        )
                    }
                }
            }
        }

        if (detected != null) {
            Spacer(Modifier.height(10.dp))
            EditorialHairline(color = tokens.borderSubtle)
            Spacer(Modifier.height(4.dp))
            EditorialLedgerRow(
                label = stringResource(R.string.teach_auto_detect_selector_label),
                value = detected.contentSelector,
                valueStyle = EditorialType.caption.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.testTag("teach-autodetect-selector")
            )
            EditorialLedgerRow(
                label = stringResource(R.string.teach_auto_detect_confidence_label),
                value = stringResource(R.string.wrapped_percent, confidencePercent),
                modifier = Modifier.testTag("teach-autodetect-confidence")
            )
            if (detected.stripSelectors.isNotEmpty()) {
                val strippedSummary = pluralStringResource(
                    R.plurals.teach_stripped_count,
                    detected.stripSelectors.size,
                    detected.stripSelectors.size
                )
                EditorialLedgerRow(
                    label = stringResource(R.string.teach_auto_detect_stripped_label),
                    value = strippedSummary,
                    modifier = Modifier.testTag("teach-autodetect-stripped")
                )
            }

            EditorialLabel(stringResource(R.string.teach_auto_detect_preview_label))
            val previewStyle = if (
                session.contentType == TargetContentType.CHORDS ||
                session.contentType == TargetContentType.SYNCED
            ) {
                EditorialType.body.copy(fontFamily = FontFamily.Monospace)
            } else {
                EditorialType.body
            }
            Text(
                text = detected.extractedText,
                style = previewStyle,
                color = tokens.textPrimary,
                modifier = Modifier.testTag("teach-autodetect-preview-text")
            )
            if (bindingError) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.teach_bind_failed),
                    style = EditorialType.caption,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("teach-autodetect-bind-error")
                )
            }
        } else if (rejected != null) {
            Spacer(Modifier.height(12.dp))
            EditorialHairline(color = tokens.borderSubtle)
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(autoDetectRejectionStringRes(rejected.reason)),
                style = EditorialType.body,
                color = tokens.textPrimary,
                modifier = Modifier.testTag("teach-autodetect-rejection")
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}
