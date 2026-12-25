package com.lirix.app.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.lirix.app.R
import com.lirix.app.diagnostics.DiagnosticEnvironment
import com.lirix.app.diagnostics.DiagnosticLog
import com.lirix.app.ui.components.EditorialLabel
import com.lirix.app.ui.components.EditorialLedgerRow
import com.lirix.app.ui.components.EditorialPrimaryButton
import com.lirix.app.ui.components.EditorialSheet
import com.lirix.app.ui.components.EditorialTextButton
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.wrapped.HairlineRule
import java.io.File
import java.util.Locale

/** Writes and shares the redacted local diagnostic report only when the user explicitly requests it. */
object DiagnosticsReportExporter {
    private const val DIR_NAME = "diagnostics"
    const val FILE_NAME = "lirix-diagnostics-report.txt"

    fun environment(context: Context): DiagnosticEnvironment {
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("unknown").ifBlank { "unknown" }
        return DiagnosticEnvironment(
            platform = "Android",
            appVersion = version,
            osVersion = "Android ${Build.VERSION.RELEASE ?: "unknown"} (API ${Build.VERSION.SDK_INT})",
            locale = Locale.getDefault().toLanguageTag()
        )
    }

    fun writeReportFile(context: Context, reportText: String): File {
        val dir = File(context.cacheDir, DIR_NAME).apply { mkdirs() }
        return File(dir, FILE_NAME).apply { writeText(reportText, Charsets.UTF_8) }
    }

    fun shareReport(context: Context, reportText: String): Boolean = runCatching {
        val file = writeReportFile(context, reportText)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.diagnostics_share_chooser))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, context.getString(R.string.diagnostics_share_chooser)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
}

/**
 * Settings → Diagnostics (ROADMAP B7).
 * Shows the local redacted error ring-buffer summary and lets the user manually share or clear it.
 */
@Composable
fun DiagnosticsDialog(
    onDismiss: () -> Unit,
    onShare: ((String) -> Boolean)? = null
) {
    val context = LocalContext.current
    val colors = LirixThemeTokens.colors
    val count by DiagnosticLog.countFlow.collectAsState()
    var status by remember { mutableStateOf<String?>(null) }

    EditorialSheet(
        onDismiss = onDismiss,
        kicker = stringResource(R.string.diagnostics_kicker),
        title = stringResource(R.string.diagnostics_sheet_title),
        lead = stringResource(R.string.diagnostics_lead),
        modifier = Modifier.testTag("diagnostics-dialog"),
        actions = {
            EditorialTextButton(
                text = stringResource(R.string.action_close),
                onClick = onDismiss,
                modifier = Modifier.testTag("diagnostics-close")
            )
            EditorialPrimaryButton(
                text = stringResource(R.string.diagnostics_share_cta),
                modifier = Modifier.testTag("diagnostics-share"),
                onClick = {
                    val report = DiagnosticLog.formatReport(DiagnosticsReportExporter.environment(context))
                    val shared = onShare?.invoke(report) ?: DiagnosticsReportExporter.shareReport(context, report)
                    if (!shared) {
                        status = context.getString(R.string.diagnostics_share_failed)
                    }
                }
            )
        }
    ) {
        EditorialLabel(stringResource(R.string.diagnostics_summary_heading))
        EditorialLedgerRow(
            label = stringResource(R.string.diagnostics_ledger_entries),
            value = count.toString()
        )
        EditorialLedgerRow(
            label = stringResource(R.string.diagnostics_ledger_privacy),
            value = stringResource(R.string.diagnostics_ledger_privacy_value)
        )
        EditorialLedgerRow(
            label = stringResource(R.string.diagnostics_ledger_telemetry),
            value = stringResource(R.string.diagnostics_ledger_telemetry_value)
        )
        Text(
            text = stringResource(R.string.diagnostics_privacy_note),
            style = LirixMobileTypography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.padding(top = 8.dp).testTag("diagnostics-privacy-note")
        )
        remember(count) { DiagnosticLog.notes() }.lastOrNull()?.let { note ->
            HairlineRule(color = colors.borderSubtle, modifier = Modifier.padding(top = 12.dp))
            EditorialLabel(stringResource(R.string.diagnostics_last_buttons))
            Text(
                text = note.lines.joinToString("\n"),
                style = LirixMobileTypography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.testTag("diagnostics-last-buttons")
            )
        }
        HairlineRule(color = colors.borderSubtle, modifier = Modifier.padding(vertical = 12.dp))
        OutlinedButton(
            enabled = count > 0,
            onClick = {
                DiagnosticLog.clear()
                status = context.getString(R.string.diagnostics_cleared_status)
            },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary),
            border = BorderStroke(1.dp, colors.borderSubtle),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("diagnostics-clear")
        ) {
            Text(stringResource(R.string.diagnostics_clear_cta))
        }
        status?.let { message ->
            Text(
                text = message,
                style = LirixMobileTypography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .testTag("diagnostics-status")
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}
