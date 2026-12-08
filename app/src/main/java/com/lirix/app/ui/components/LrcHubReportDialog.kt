package com.lirix.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.lrchub.LrcHubReportReason

/** The reason picker for "Report LRC"; nothing is sent until a reason is chosen and confirmed. */
@Composable
fun LrcHubReportDialog(onDismiss: () -> Unit, onReport: (LrcHubReportReason) -> Unit) {
    var selected by rememberSaveable { mutableStateOf<LrcHubReportReason?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("lrc-hub-report-dialog"),
        title = { Text(stringResource(R.string.lrc_hub_report_title)) },
        text = {
            Column(Modifier.selectableGroup()) {
                LrcHubReportReason.entries.forEach { reason ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = selected == reason, role = Role.RadioButton, onClick = { selected = reason })
                        .testTag("lrc-hub-report-${reason.name}"),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected == reason, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(reasonText(reason)), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = selected != null, modifier = Modifier.heightIn(min = 48.dp).testTag("lrc-hub-report-send"),
                onClick = { selected?.let(onReport) }) { Text(stringResource(R.string.lrc_hub_report_send)) }
        },
        dismissButton = {
            TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = onDismiss) { Text(stringResource(R.string.lrc_hub_cancel)) }
        }
    )
}

private fun reasonText(reason: LrcHubReportReason): Int = when (reason) {
    LrcHubReportReason.WRONG_TRACK -> R.string.lrc_hub_report_wrong_track
    LrcHubReportReason.BAD_TIMING -> R.string.lrc_hub_report_bad_timing
    LrcHubReportReason.SPAM -> R.string.lrc_hub_report_spam
    LrcHubReportReason.OFFENSIVE -> R.string.lrc_hub_report_offensive
}
