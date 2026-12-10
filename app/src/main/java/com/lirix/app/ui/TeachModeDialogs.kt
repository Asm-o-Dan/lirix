package com.lirix.app.ui

import android.content.Context
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.lirix.app.R
import com.lirix.app.feature.lyrics.ContentBlockDetection
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.translations.TranslationLanguages
import com.lirix.app.ui.components.ExportRuleDialog
import com.lirix.app.ui.components.ImportRuleDialog
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.coroutines.resume

internal data class PendingReplace(
    val text: String,
    val oldLines: Int,
    val newLines: Int,
    val targetLanguage: String = "ru"
)

/**
 * Modal dialogs and preview sheets hosted by [TeachModeScreen].
 */
@Composable
internal fun TeachModeDialogs(
    db: AppDatabase,
    boundTrack: TrackEntity?,
    contentDomain: () -> String,
    selectedSelector: String,
    stripSelectorsJson: String,
    selectedText: String,
    selectedLinesCount: Int,
    contentType: TargetContentType,
    onContentTypeSelected: (TargetContentType) -> Unit,
    targetLanguage: String,
    onTargetLanguageSelected: (String) -> Unit,
    showBindingPreview: Boolean,
    onDismissBindingPreview: () -> Unit,
    isSavingBinding: Boolean,
    bindingError: Boolean,
    onRequestBinding: () -> Unit,
    autoDetectSession: TeachAutoDetectSession?,
    onAutoDetectSessionChange: (TeachAutoDetectSession?) -> Unit,
    onApplyAutoDetection: (ContentBlockDetection.Detected, TargetContentType) -> Unit,
    onEnableInspector: () -> Unit,
    pendingReplace: PendingReplace?,
    onDismissPendingReplace: () -> Unit,
    onConfirmReplace: (TrackEntity, PendingReplace) -> Unit,
    showSaveRuleDialog: Boolean,
    onDismissSaveRule: () -> Unit,
    detectTemplate: (String) -> DetectedSearchTemplate?,
    linkSelectorFor: (DetectedSearchTemplate?) -> String,
    isSavingRule: Boolean,
    onIsSavingRuleChange: (Boolean) -> Unit,
    failedRuleActivation: Boolean?,
    onFailedRuleActivationChange: (Boolean?) -> Unit,
    onRuleSaved: (CustomLyricsRuleEntity) -> Unit,
    showExportDialog: Boolean,
    ruleToExport: CustomLyricsRuleEntity?,
    onDismissExport: () -> Unit,
    showImportDialog: Boolean,
    onDismissImport: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LirixThemeTokens.colors

    if (showBindingPreview && pendingReplace == null) {
        TeachSelectionPreviewSheet(
            selectedText = selectedText,
            linesCount = selectedLinesCount,
            canSave = boundTrack != null,
            isSaving = isSavingBinding,
            bindingError = bindingError,
            onSave = onRequestBinding,
            onDismiss = { if (!isSavingBinding) onDismissBindingPreview() },
            translationLanguage = targetLanguage.takeIf { contentType == TargetContentType.TRANSLATION },
            sourceDomain = contentDomain().takeIf { it.isNotBlank() }
        )
    }

    autoDetectSession?.let { session ->
        if (pendingReplace == null) {
            TeachAutoDetectPreviewSheet(
                session = session,
                canSave = boundTrack != null,
                isSaving = isSavingBinding,
                bindingError = bindingError,
                targetLanguage = targetLanguage,
                onContentTypeSelected = { newType ->
                    onContentTypeSelected(newType)
                    val track = boundTrack
                    scope.launch {
                        val updated = withContext(Dispatchers.Default) {
                            detectContentBlockForTeach(session.pageHtml, newType, track?.title, track?.artist)
                        }
                        onAutoDetectSessionChange(session.copy(contentType = newType, detection = updated))
                    }
                },
                onTargetLanguageSelected = { onTargetLanguageSelected(TranslationLanguages.validated(it)) },
                onApplyAndSave = { detected ->
                    onApplyAutoDetection(detected, session.contentType)
                    if (boundTrack != null) {
                        onRequestBinding()
                    } else {
                        onAutoDetectSessionChange(null)
                    }
                },
                onEditSelection = { detected ->
                    onApplyAutoDetection(detected, session.contentType)
                    onAutoDetectSessionChange(null)
                },
                onSelectManually = {
                    onAutoDetectSessionChange(null)
                    onEnableInspector()
                },
                onDismiss = { if (!isSavingBinding) onAutoDetectSessionChange(null) }
            )
        }
    }

    pendingReplace?.let { pending ->
        AlertDialog(
            onDismissRequest = onDismissPendingReplace,
            title = {
                Text(stringResource(R.string.teach_replace_title), style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.Bold), color = tokens.textPrimary)
            },
            text = {
                Text(
                    stringResource(
                        R.string.teach_replace_message,
                        pluralStringResource(R.plurals.teach_lines_count, pending.oldLines, pending.oldLines),
                        pluralStringResource(R.plurals.teach_lines_count, pending.newLines, pending.newLines)
                    ),
                    style = LirixMobileTypography.bodyMedium,
                    color = tokens.textPrimary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onDismissPendingReplace()
                    boundTrack?.let { onConfirmReplace(it, pending) }
                }) {
                    Text(stringResource(R.string.teach_replace_confirm), color = tokens.accentPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissPendingReplace) {
                    Text(stringResource(R.string.teach_cancel), color = tokens.textSecondary)
                }
            },
            containerColor = tokens.surfaceElevated
        )
    }

    if (showSaveRuleDialog) {
        val domain = contentDomain()
        val detected = remember(showSaveRuleDialog) { detectTemplate(domain) }
        SaveRuleDialog(
            domain = domain,
            contentSelector = selectedSelector,
            stripSelectors = TeachRuleFactory.parseStripSelectors(stripSelectorsJson),
            contentType = contentType,
            detectedTemplate = detected?.template,
            initialLinkSelector = linkSelectorFor(detected),
            targetTrack = boundTrack,
            isSaving = isSavingRule,
            saveFailedActivation = failedRuleActivation,
            targetLanguage = targetLanguage.takeIf { contentType == TargetContentType.TRANSLATION },
            onDismiss = { if (!isSavingRule) onDismissSaveRule() },
            onSave = { entity ->
                if (isSavingRule) return@SaveRuleDialog
                onIsSavingRuleChange(true)
                onFailedRuleActivationChange(null)
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { db.lyricsDao().saveRule(entity) }
                        onIsSavingRuleChange(false)
                        onRuleSaved(entity)
                        val message = context.getString(
                            if (entity.isEnabled) R.string.teach_rule_saved_active else R.string.teach_rule_saved_draft,
                            domain
                        )
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        onDismissSaveRule()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.e(e, "TeachMode: failed to save rule")
                        onIsSavingRuleChange(false)
                        onFailedRuleActivationChange(entity.isEnabled)
                    }
                }
            }
        )
    }

    if (showExportDialog && ruleToExport != null) {
        ExportRuleDialog(
            rule = ruleToExport,
            onDismiss = onDismissExport
        )
    }

    if (showImportDialog) {
        ImportRuleDialog(
            onDismiss = onDismissImport,
            onRuleImported = { importedRule -> onRuleSaved(importedRule) },
            validationTrack = boundTrack
        )
    }
}

internal suspend fun safePageHtml(webView: WebView): String? = try {
    readPageHtml(webView)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Timber.w(e, "TeachMode: page HTML not read")
    null
}

/** Rendered HTML of the open page, or null when it is too large or the page does not answer. */
private suspend fun readPageHtml(webView: WebView): String? = withTimeoutOrNull(1_500L) {
    val raw = suspendCancellableCoroutine<String?> { cont ->
        webView.evaluateJavascript("document.documentElement.outerHTML") { value -> if (cont.isActive) cont.resume(value) }
    }
    if (raw == null || raw == "null" || raw.length > 3_000_000) null
    else runCatching { org.json.JSONArray("[$raw]").getString(0) }.getOrNull()
}

internal fun injectInspector(context: Context, view: WebView?, inspectorEnabled: Boolean) {
    try {
        val script = context.assets.open("teach_inspector.js").bufferedReader().use { it.readText() }
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        view?.evaluateJavascript(script) {
            view.evaluateJavascript("window.setTeachMode($inspectorEnabled);", null)
            view.evaluateJavascript("if (window.setTouchSlop) window.setTouchSlop($touchSlop);", null)
        }
    } catch (e: Exception) {
        Timber.e(e, "Failed to inject teach_inspector.js")
    }
}
