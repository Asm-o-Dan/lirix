package com.lirix.app.ui.settings

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lirix.app.R
import com.lirix.app.feature.lrchub.LrcHubActions
import com.lirix.app.feature.lrchub.LrcHubSettings
import com.lirix.app.lrchub.LrcHubError
import com.lirix.app.lrchub.LrcHubResult
import com.lirix.app.lrchub.LrcHubUrlPolicy
import kotlinx.coroutines.launch

/** Subtitle of the Settings row: off, on with its server, or on without an address yet. */
@Composable
fun lrcHubSettingsState(settings: LrcHubSettings): String {
    val enabled by settings.enabled.collectAsState()
    val url by settings.baseUrl.collectAsState()
    val origin = LrcHubUrlPolicy.normalize(url)
    return when {
        !enabled -> stringResource(R.string.lrc_hub_settings_off)
        origin == null -> stringResource(R.string.lrc_hub_settings_no_url)
        else -> stringResource(R.string.lrc_hub_settings_on, origin.removePrefix("https://"))
    }
}

/** Opt-in switch with the privacy explanation, the https address, a server check and this device's key. */
@Composable
fun LrcHubSettingsDialog(
    settings: LrcHubSettings,
    onDismiss: () -> Unit,
    actions: LrcHubActions = remember(settings) { LrcHubActions(settings) }
) {
    val resources = LocalContext.current.resources
    val scope = rememberCoroutineScope()
    val enabled by settings.enabled.collectAsState()
    val keyId by settings.keyId.collectAsState()
    var url by rememberSaveable { mutableStateOf(settings.baseUrl.value) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    val violation = url.takeIf { it.isNotBlank() }?.let(LrcHubUrlPolicy::violation)
    // A full-width Dialog rather than AlertDialog: same look, and the text field measures like the
    // lyrics editor's (an AlertDialog with a text field never settles under Robolectric UI tests).
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp).widthIn(max = 560.dp).testTag("lrc-hub-dialog"),
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp) {
            Column(Modifier.padding(top = 24.dp, start = 24.dp, end = 24.dp, bottom = 12.dp)) {
                Text(stringResource(R.string.lrc_hub_title), style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 16.dp))
                Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .toggleable(value = enabled, role = Role.Switch, onValueChange = { settings.setEnabled(it); status = null })
                        .testTag("lrc-hub-switch"),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.lrc_hub_enable), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(checked = enabled, onCheckedChange = null)
                    }
                    Text(stringResource(R.string.lrc_hub_privacy), style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("lrc-hub-privacy"))
                    Text(stringResource(R.string.lrc_hub_manual_kept), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = url, onValueChange = { url = it.take(MAX_URL_LENGTH); status = null }, singleLine = true,
                        isError = violation != null,
                        modifier = Modifier.fillMaxWidth().testTag("lrc-hub-url"),
                        label = { Text(stringResource(R.string.lrc_hub_url_label)) },
                        supportingText = {
                            Text(violation?.let { stringResource(urlViolationText(it)) } ?: stringResource(R.string.lrc_hub_url_hint),
                                modifier = Modifier.testTag("lrc-hub-url-support"))
                        })
                    OutlinedButton(
                        enabled = enabled && url.isNotBlank() && violation == null && !checking,
                        onClick = {
                            checking = true
                            status = resources.getString(R.string.lrc_hub_check_running)
                            scope.launch {
                                status = when (val r = actions.check(url)) {
                                    is LrcHubResult.Ok -> resources.getString(R.string.lrc_hub_check_ok, r.value.version)
                                    is LrcHubResult.Failed -> lrcHubErrorText(resources, r.error)
                                }
                                checking = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("lrc-hub-check")
                    ) { Text(stringResource(R.string.lrc_hub_check)) }
                    val shownStatus = status ?: if (!enabled) stringResource(R.string.lrc_hub_check_needs_switch) else null
                    shownStatus?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().testTag("lrc-hub-status").semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    Text(stringResource(R.string.lrc_hub_key_title), style = MaterialTheme.typography.titleSmall)
                    Text(keyId?.let { stringResource(R.string.lrc_hub_key_value, it.take(8)) } ?: stringResource(R.string.lrc_hub_key_none),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("lrc-hub-key"))
                    OutlinedButton(onClick = { confirmReset = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("lrc-hub-reset-key")) {
                        Text(stringResource(R.string.lrc_hub_key_reset))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(enabled = violation == null, modifier = Modifier.heightIn(min = 48.dp).testTag("lrc-hub-done"),
                        onClick = { settings.setBaseUrl(url); onDismiss() }) { Text(stringResource(R.string.action_done)) }
                }
            }
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        modifier = Modifier.testTag("lrc-hub-reset-dialog"),
        title = { Text(stringResource(R.string.lrc_hub_key_reset_title)) },
        text = { Text(stringResource(R.string.lrc_hub_key_reset_message)) },
        confirmButton = {
            TextButton(modifier = Modifier.heightIn(min = 48.dp).testTag("lrc-hub-reset-confirm"), onClick = {
                settings.rotateIdentity()
                status = resources.getString(R.string.lrc_hub_key_reset_done)
                confirmReset = false
            }) { Text(stringResource(R.string.lrc_hub_key_reset_confirm)) }
        },
        dismissButton = {
            TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = { confirmReset = false }) {
                Text(stringResource(R.string.lrc_hub_cancel))
            }
        }
    )
}

private const val MAX_URL_LENGTH = 300

private fun urlViolationText(violation: LrcHubUrlPolicy.Violation): Int = when (violation) {
    LrcHubUrlPolicy.Violation.EMPTY, LrcHubUrlPolicy.Violation.BAD_URL -> R.string.lrc_hub_url_bad
    LrcHubUrlPolicy.Violation.NOT_HTTPS -> R.string.lrc_hub_url_not_https
    LrcHubUrlPolicy.Violation.CREDENTIALS -> R.string.lrc_hub_url_credentials
    LrcHubUrlPolicy.Violation.PORT -> R.string.lrc_hub_url_port
    LrcHubUrlPolicy.Violation.IP_OR_LOCAL -> R.string.lrc_hub_url_local
    LrcHubUrlPolicy.Violation.PATH -> R.string.lrc_hub_url_path
}

/** One user-facing sentence per hub failure (settings check, publish, like, report). */
fun lrcHubErrorText(resources: Resources, error: LrcHubError): String = when (error) {
    LrcHubError.NotConfigured -> resources.getString(R.string.lrc_hub_error_not_configured)
    LrcHubError.Network -> resources.getString(R.string.lrc_hub_error_network)
    LrcHubError.TooLarge -> resources.getString(R.string.lrc_hub_error_too_large)
    LrcHubError.Unauthorized -> resources.getString(R.string.lrc_hub_error_unauthorized)
    LrcHubError.Blocked -> resources.getString(R.string.lrc_hub_error_blocked)
    LrcHubError.SelfVote -> resources.getString(R.string.lrc_hub_error_self_vote)
    LrcHubError.NotFound -> resources.getString(R.string.lrc_hub_error_not_found)
    LrcHubError.Removed -> resources.getString(R.string.lrc_hub_error_removed)
    LrcHubError.InvalidTrack -> resources.getString(R.string.lrc_hub_error_invalid_track)
    is LrcHubError.RateLimited -> error.retryAfterSeconds?.takeIf { it > 0 }
        ?.let { resources.getString(R.string.lrc_hub_error_rate_limited_minutes, ((it + 59) / 60).toInt()) }
        ?: resources.getString(R.string.lrc_hub_error_rate_limited)
    is LrcHubError.InvalidLrc -> resources.getString(R.string.lrc_hub_error_invalid_lrc, error.reason)
    is LrcHubError.Http -> resources.getString(R.string.lrc_hub_error_http, error.code)
    is LrcHubError.BadResponse -> resources.getString(
        if (error.reason == "not an LRC hub") R.string.lrc_hub_error_not_hub else R.string.lrc_hub_error_bad_response)
}
