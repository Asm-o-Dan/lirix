package com.lirix.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.lrchub.LrcHubReportReason
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.wrapped.HairlineRule
import com.lirix.app.ui.wrapped.WrappedPalette

/** The reason picker for "Report LRC"; nothing is sent until a reason is chosen and confirmed. */
@Composable
fun LrcHubReportDialog(onDismiss: () -> Unit, onReport: (LrcHubReportReason) -> Unit) {
    var selected by rememberSaveable { mutableStateOf<LrcHubReportReason?>(null) }
    val colors = LirixThemeTokens.colors
    val accent = WrappedPalette.displayAccent(colors)
    EditorialSheet(
        onDismiss = onDismiss,
        kicker = stringResource(R.string.lrc_hub_report_kicker),
        title = stringResource(R.string.lrc_hub_report_title),
        lead = stringResource(R.string.lrc_hub_report_lead),
        modifier = Modifier.testTag("lrc-hub-report-dialog"),
        actions = {
            EditorialTextButton(stringResource(R.string.lrc_hub_cancel), onClick = onDismiss)
            EditorialPrimaryButton(stringResource(R.string.lrc_hub_report_send), enabled = selected != null,
                modifier = Modifier.testTag("lrc-hub-report-send"), onClick = { selected?.let(onReport) })
        }
    ) {
        Column(Modifier.selectableGroup()) {
            LrcHubReportReason.entries.forEachIndexed { index, reason ->
                if (index > 0) HairlineRule(color = colors.borderSubtle)
                val chosen = selected == reason
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .selectable(selected = chosen, role = Role.RadioButton, onClick = { selected = reason })
                    .testTag("lrc-hub-report-${reason.name}"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(reasonText(reason)), Modifier.weight(1f),
                        style = EditorialText.control.copy(fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal),
                        color = colors.textPrimary)
                    Spacer(Modifier.width(12.dp))
                    RadioButton(selected = chosen, onClick = null,
                        colors = RadioButtonDefaults.colors(selectedColor = accent, unselectedColor = colors.textSecondary))
                }
            }
        }
    }
}

private fun reasonText(reason: LrcHubReportReason): Int = when (reason) {
    LrcHubReportReason.WRONG_TRACK -> R.string.lrc_hub_report_wrong_track
    LrcHubReportReason.BAD_TIMING -> R.string.lrc_hub_report_bad_timing
    LrcHubReportReason.SPAM -> R.string.lrc_hub_report_spam
    LrcHubReportReason.OFFENSIVE -> R.string.lrc_hub_report_offensive
}
