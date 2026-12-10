package com.lirix.app.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Tier B rule dialog (R2, R9, R10): the search template is pre-filled only from the user's
 * own site search; "Turn rule on" is available only after a successful check of exactly the
 * current parameters (locked during the run). Everything else is saved as a non-executing draft.
 */
@Composable
fun SaveRuleDialog(
    domain: String,
    contentSelector: String,
    stripSelectors: List<String>,
    contentType: TargetContentType,
    detectedTemplate: String?,
    initialLinkSelector: String,
    targetTrack: TrackEntity?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (CustomLyricsRuleEntity) -> Unit,
    saveFailedActivation: Boolean? = null,
    targetLanguage: String? = null
) {
    val tokens = LirixThemeTokens.colors
    val onAccent = tokens.appBackground
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchTemplate by remember { mutableStateOf(detectedTemplate.orEmpty()) }
    var linkSelector by remember { mutableStateOf(initialLinkSelector) }
    var validation by remember { mutableStateOf<RuleValidationState>(RuleValidationState.Idle) }
    val ruleId = remember { TeachRuleFactory.newRuleId(domain) }

    val currentParams = SaveRuleValidationLogic.captureParams(
        template = searchTemplate,
        linkSelector = linkSelector,
        contentType = contentType,
        contentSelector = contentSelector,
        stripSelectors = stripSelectors
    )
    val template = currentParams.template
    val templateError = template.isNotBlank() && CustomRuleLyricsProvider.validateSearchTemplate(template, domain) != null
    val canEdit = SaveRuleValidationLogic.canEditFields(validation, isSaving)
    val activeDone = SaveRuleValidationLogic.matchingDone(validation, currentParams)
    val validated = SaveRuleValidationLogic.validatedForActivation(validation, currentParams)

    fun build(activate: Boolean, params: RuleValidationParams = currentParams) = TeachRuleFactory.buildRule(
        renderTimeoutMs = if (activate) TeachRuleFactory.renderTimeoutFor(validated?.outcome) else null,
        id = ruleId,
        domain = domain,
        contentSelector = params.contentSelector,
        stripSelectors = params.stripSelectors,
        contentType = params.contentType,
        searchTemplate = params.template.takeIf { it.isNotBlank() && !templateError },
        resultSelector = params.linkSelector,
        activate = activate,
        targetLanguage = targetLanguage
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.teach_rule_title, domain),
                style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = tokens.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(stringResource(R.string.teach_rule_search_template), style = LirixMobileTypography.labelMedium, color = tokens.textSecondary)
                OutlinedTextField(
                    value = searchTemplate,
                    onValueChange = {
                        if (canEdit) {
                            searchTemplate = it
                            if (validation is RuleValidationState.Done) validation = RuleValidationState.Idle
                        }
                    },
                    enabled = canEdit,
                    textStyle = LirixMobileTypography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = tokens.textPrimary),
                    singleLine = true,
                    isError = templateError,
                    placeholder = { Text("https://$domain/…{query}", style = LirixMobileTypography.bodySmall, color = tokens.textMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = tokens.accentPrimary,
                        unfocusedBorderColor = tokens.borderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = when {
                        templateError -> stringResource(R.string.teach_rule_template_invalid, domain)
                        template.isBlank() -> stringResource(R.string.teach_rule_template_missing)
                        template == detectedTemplate -> stringResource(R.string.teach_rule_template_detected)
                        else -> ""
                    },
                    style = LirixMobileTypography.bodySmall,
                    color = if (templateError) tokens.clipIndicator else tokens.textSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(modifier = Modifier.size(8.dp))
                Text(stringResource(R.string.teach_rule_link_selector), style = LirixMobileTypography.labelMedium, color = tokens.textSecondary)
                OutlinedTextField(
                    value = linkSelector,
                    onValueChange = {
                        if (canEdit) {
                            linkSelector = it
                            if (validation is RuleValidationState.Done) validation = RuleValidationState.Idle
                        }
                    },
                    enabled = canEdit,
                    placeholder = { Text("a[href*='/song/']", style = LirixMobileTypography.bodySmall, color = tokens.textMuted) },
                    textStyle = LirixMobileTypography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = tokens.textPrimary),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = tokens.accentPrimary,
                        unfocusedBorderColor = tokens.borderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.size(8.dp))
                Text(stringResource(R.string.teach_rule_content_selector, contentSelector), style = LirixMobileTypography.bodySmall, color = tokens.textSecondary)
                Text(
                    stringResource(
                        R.string.teach_rule_mode,
                        stringResource(contentType.typeName())
                    ),
                    style = LirixMobileTypography.bodySmall,
                    color = tokens.textSecondary
                )

                Spacer(modifier = Modifier.size(8.dp))
                OutlinedButton(
                    onClick = {
                        val track = targetTrack
                        if (track == null) {
                            Toast.makeText(context, R.string.teach_rule_need_track, Toast.LENGTH_SHORT).show()
                            return@OutlinedButton
                        }
                        val checkedParams = currentParams
                        val candidate = build(activate = false, params = checkedParams)
                        validation = RuleValidationState.Running(checkedParams)
                        scope.launch {
                            val outcome = try {
                                CustomRuleLyricsProvider(
                                    candidate,
                                    explicitRenderer = RuleWebViewRenderer(context, domain)
                                ).resolve(track, allowDraft = true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Timber.e(e, "TeachMode: rule check failed unexpectedly")
                                RuleOutcome.NetworkFailure(checkedParams.template, null)
                            }
                            validation = RuleValidationState.Done(outcome, checkedParams)
                        }
                    },
                    enabled = SaveRuleValidationLogic.canStartValidation(validation, template, templateError, isSaving),
                    border = BorderStroke(1.dp, tokens.accentPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    if (validation is RuleValidationState.Running) {
                        CircularProgressIndicator(color = tokens.accentPrimary, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.teach_rule_validating), color = tokens.accentPrimary)
                    } else {
                        Text(stringResource(R.string.teach_rule_validate), color = tokens.accentPrimary)
                    }
                }

                activeDone?.let { done ->
                    Spacer(modifier = Modifier.size(8.dp))
                    RulePreview(done.outcome)
                }
                if (saveFailedActivation != null) {
                    Text(stringResource(R.string.teach_rule_save_failed), color = MaterialTheme.colorScheme.error)
                }
                val webViewOnly = (activeDone?.outcome as? RuleOutcome.Success)?.usedWebView == true
                if (validated == null || webViewOnly) {
                    Text(
                        stringResource(if (webViewOnly) R.string.teach_rule_webview_only_hint else R.string.teach_rule_activate_hint),
                        style = LirixMobileTypography.bodySmall,
                        color = tokens.textMuted,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ready = validated ?: return@Button
                    if (!isSaving) onSave(build(activate = true, params = ready.params))
                },
                enabled = !isSaving && validated != null,
                colors = ButtonDefaults.buttonColors(containerColor = tokens.accentPrimary, contentColor = onAccent),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(color = onAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Text(stringResource(if (saveFailedActivation == true) R.string.lookup_retry else R.string.teach_rule_activate), color = onAccent)
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss, enabled = !isSaving, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.teach_cancel), color = tokens.textSecondary)
                }
                TextButton(onClick = { if (!isSaving) onSave(build(activate = false)) }, enabled = !isSaving, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(if (saveFailedActivation == false) R.string.lookup_retry else R.string.teach_rule_save_draft), color = tokens.textPrimary)
                }
            }
        },
        containerColor = tokens.surfaceElevated
    )
}

@Composable
private fun RulePreview(outcome: RuleOutcome) {
    val tokens = LirixThemeTokens.colors
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = tokens.surfaceCard,
        border = BorderStroke(1.dp, if (outcome is RuleOutcome.Success) tokens.accentPrimary else tokens.clipIndicator.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = outcomeMessage(outcome),
                style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (outcome is RuleOutcome.Success) tokens.accentPrimary else tokens.clipIndicator
            )
            val query = when (outcome) {
                is RuleOutcome.Success -> outcome.query
                is RuleOutcome.NotFound -> outcome.query
                is RuleOutcome.LowConfidence -> outcome.query
                is RuleOutcome.AmbiguousMatch -> outcome.query
                else -> null
            }
            query?.let { Text(stringResource(R.string.teach_preview_query, it), style = LirixMobileTypography.bodySmall, color = tokens.textSecondary) }
            when (outcome) {
                is RuleOutcome.Success -> {
                    Text(stringResource(R.string.teach_preview_url, outcome.songUrl), style = LirixMobileTypography.bodySmall, color = tokens.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    outcome.confidence?.let {
                        Text(stringResource(R.string.teach_preview_confidence, (it * 100).toInt()), style = LirixMobileTypography.bodySmall, color = tokens.textSecondary)
                    }
                    if (outcome.usedWebView) {
                        Text(stringResource(R.string.teach_preview_webview), style = LirixMobileTypography.bodySmall, color = tokens.textSecondary)
                    }
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = outcome.text.lineSequence().take(8).joinToString("\n"),
                        style = LirixMobileTypography.bodySmall.copy(fontFamily = if (outcome.mode == "LYRICS") FontFamily.Default else FontFamily.Monospace),
                        color = tokens.textPrimary
                    )
                }
                is RuleOutcome.AmbiguousMatch -> outcome.candidates.take(3).forEach {
                    Text("• ${it.label.ifBlank { it.url }}", style = LirixMobileTypography.bodySmall, color = tokens.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun outcomeMessage(outcome: RuleOutcome): String = when (outcome) {
    is RuleOutcome.Success -> stringResource(R.string.teach_preview_ok)
    RuleOutcome.Draft -> stringResource(R.string.teach_outcome_draft)
    is RuleOutcome.NotFound -> stringResource(R.string.teach_outcome_not_found)
    is RuleOutcome.LowConfidence -> outcome.best?.let { stringResource(R.string.teach_outcome_low_confidence_best, (it.score * 100).toInt()) }
        ?: stringResource(R.string.teach_outcome_low_confidence)
    is RuleOutcome.AmbiguousMatch -> stringResource(R.string.teach_outcome_ambiguous)
    is RuleOutcome.Blocked -> stringResource(R.string.teach_outcome_blocked)
    is RuleOutcome.Timeout -> stringResource(R.string.teach_outcome_timeout)
    is RuleOutcome.NetworkFailure -> stringResource(R.string.teach_outcome_network)
    is RuleOutcome.InvalidRule -> stringResource(R.string.teach_outcome_invalid_rule)
    is RuleOutcome.InvalidSelector -> stringResource(R.string.teach_outcome_invalid_selector, outcome.selector)
    is RuleOutcome.UnsupportedDynamicContent -> stringResource(R.string.teach_outcome_dynamic)
    is RuleOutcome.WebViewUnavailable -> stringResource(R.string.teach_outcome_webview_unavailable)
    is RuleOutcome.SelectorNotMatched -> stringResource(R.string.teach_outcome_selector_not_matched)
    is RuleOutcome.EmptyContent -> stringResource(R.string.teach_outcome_empty)
    RuleOutcome.Cancelled -> stringResource(R.string.teach_outcome_cancelled)
}

private fun TargetContentType.typeName(): Int = when (this) {
    TargetContentType.LYRICS -> R.string.teach_type_lyrics
    TargetContentType.CHORDS -> R.string.teach_type_chords
    TargetContentType.SYNCED -> R.string.teach_type_synced
    TargetContentType.TRANSLATION -> R.string.teach_type_translation
}
