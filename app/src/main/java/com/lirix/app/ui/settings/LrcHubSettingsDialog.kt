package com.lirix.app.ui.settings

import android.content.res.Resources
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.R
import com.lirix.app.feature.lrchub.LrcHubActions
import com.lirix.app.feature.lrchub.LrcHubSettings
import com.lirix.app.lrchub.LrcHubError
import com.lirix.app.lrchub.LrcHubResult
import com.lirix.app.lrchub.LrcHubUrlPolicy
import com.lirix.app.ui.components.EditorialLabel
import com.lirix.app.ui.components.EditorialLedgerRow
import com.lirix.app.ui.components.EditorialPrimaryButton
import com.lirix.app.ui.components.EditorialSheet
import com.lirix.app.ui.components.EditorialText
import com.lirix.app.ui.components.EditorialTextButton
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import com.lirix.app.ui.wrapped.HairlineRule
import com.lirix.app.ui.wrapped.WrappedType
import kotlinx.coroutines.launch

/** Subtitle of the Settings row: off, on (default server), or on with a custom server host. */
@Composable
fun lrcHubSettingsState(settings: LrcHubSettings): String {
    val enabled by settings.enabled.collectAsState()
    val url by settings.baseUrl.collectAsState()
    val origin = LrcHubUrlPolicy.normalize(url)
    return when {
        !enabled -> stringResource(R.string.lrc_hub_settings_off)
        origin == null -> stringResource(R.string.lrc_hub_settings_no_url)
        origin == LrcHubSettings.DEFAULT_BASE_URL -> stringResource(R.string.lrc_hub_settings_on_default)
        else -> stringResource(R.string.lrc_hub_settings_on, origin.removePrefix("https://"))
    }
}

/**
 * Opt-in switch, what is sent (as a ledger, not a paragraph), a server check with an optional
 * hidden custom-server field, and this device's key. Editorial sheet in the type system of Wrapped.
 */
@Composable
fun LrcHubSettingsDialog(
    settings: LrcHubSettings,
    onDismiss: () -> Unit,
    actions: LrcHubActions = remember(settings) { LrcHubActions(settings) }
) {
    val resources = LocalContext.current.resources
    val colors = LirixThemeTokens.colors
    val scope = rememberCoroutineScope()
    val enabled by settings.enabled.collectAsState()
    val keyId by settings.keyId.collectAsState()
    var customUrl by rememberSaveable {
        mutableStateOf(if (settings.isCustomBaseUrl()) settings.baseUrl.value else "")
    }
    var showCustomServer by rememberSaveable { mutableStateOf(settings.isCustomBaseUrl()) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    val violation = customUrl.takeIf { it.isNotBlank() }?.let(LrcHubUrlPolicy::violation)
    val effectiveUrl = customUrl.takeIf { it.isNotBlank() } ?: LrcHubSettings.DEFAULT_BASE_URL
    EditorialSheet(
        onDismiss = onDismiss,
        kicker = stringResource(R.string.lrc_hub_kicker),
        title = stringResource(R.string.lrc_hub_title),
        lead = stringResource(R.string.lrc_hub_lead),
        modifier = Modifier.testTag("lrc-hub-dialog"),
        actions = {
            EditorialPrimaryButton(stringResource(R.string.action_done), enabled = violation == null,
                modifier = Modifier.testTag("lrc-hub-done"), onClick = { settings.setBaseUrl(customUrl); onDismiss() })
        }
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = enabled, role = Role.Switch, onValueChange = { settings.setEnabled(it); status = null })
            .testTag("lrc-hub-switch"),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.lrc_hub_enable), Modifier.weight(1f).padding(end = 12.dp),
                style = EditorialText.control, color = colors.textPrimary)
            Switch(checked = enabled, onCheckedChange = null)
        }
        HairlineRule(color = colors.borderSubtle)

        EditorialLabel(stringResource(R.string.lrc_hub_privacy_heading))
        EditorialLedgerRow(stringResource(R.string.lrc_hub_ledger_lookup), stringResource(R.string.lrc_hub_ledger_lookup_value))
        EditorialLedgerRow(stringResource(R.string.lrc_hub_ledger_publish), stringResource(R.string.lrc_hub_ledger_publish_value))
        EditorialLedgerRow(stringResource(R.string.lrc_hub_ledger_yours), stringResource(R.string.lrc_hub_ledger_yours_value))
        Text(stringResource(R.string.lrc_hub_privacy), style = LirixMobileTypography.bodySmall, color = colors.textSecondary,
            modifier = Modifier.padding(top = 8.dp).testTag("lrc-hub-privacy"))

        EditorialLabel(stringResource(R.string.lrc_hub_server_heading))
        OutlinedButton(
            enabled = enabled && violation == null && !checking,
            onClick = {
                checking = true
                status = resources.getString(R.string.lrc_hub_check_running)
                scope.launch {
                    status = when (val r = actions.check(effectiveUrl)) {
                        is LrcHubResult.Ok -> resources.getString(R.string.lrc_hub_check_ok, r.value.version)
                        is LrcHubResult.Failed -> lrcHubErrorText(resources, r.error)
                    }
                    checking = false
                }
            },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary),
            border = BorderStroke(1.dp, colors.borderSubtle),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp).testTag("lrc-hub-check")
        ) { Text(stringResource(R.string.lrc_hub_check)) }
        val shownStatus = status ?: if (!enabled) stringResource(R.string.lrc_hub_check_needs_switch) else null
        shownStatus?.let {
            Text(it, style = LirixMobileTypography.bodySmall, color = colors.textSecondary,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("lrc-hub-status").semantics { liveRegion = LiveRegionMode.Polite })
        }

        // Custom server override stays tucked away for normal users; self-hosters can expand it.
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp)
                .clickable(role = Role.Button) { showCustomServer = !showCustomServer }
                .testTag("lrc-hub-custom-server-toggle"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.lrc_hub_custom_server), Modifier.weight(1f),
                style = LirixMobileTypography.bodyMedium, color = colors.textSecondary)
            val customHost = customUrl.takeIf { !showCustomServer && it.isNotBlank() }
                ?.let(LrcHubUrlPolicy::normalize)?.removePrefix("https://")
            if (customHost != null) {
                Text(customHost, style = LirixMobileTypography.bodySmall, color = colors.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 6.dp))
            }
            Icon(
                imageVector = if (showCustomServer) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.textSecondary
            )
        }
        if (showCustomServer) {
            OutlinedTextField(
                value = customUrl,
                onValueChange = { customUrl = it.take(MAX_URL_LENGTH); status = null },
                singleLine = true,
                isError = violation != null,
                textStyle = EditorialText.field,
                modifier = Modifier.fillMaxWidth().testTag("lrc-hub-url"),
                label = { Text(stringResource(R.string.lrc_hub_url_label)) },
                placeholder = { Text(stringResource(R.string.lrc_hub_url_hint)) },
                supportingText = {
                    Text(
                        violation?.let { stringResource(urlViolationText(it)) }
                            ?: stringResource(R.string.lrc_hub_custom_server_hint),
                        modifier = Modifier.testTag("lrc-hub-url-support")
                    )
                }
            )
            if (customUrl.isNotBlank()) {
                EditorialTextButton(
                    stringResource(R.string.lrc_hub_url_reset),
                    onClick = { customUrl = ""; status = null },
                    modifier = Modifier.testTag("lrc-hub-reset-url")
                )
            }
        }

        // The key: its short ID as a figure with the reset beside it; before the first signed action
        // there is nothing to reset, so only the explanation is shown.
        EditorialLabel(stringResource(R.string.lrc_hub_key_title))
        val id = keyId
        if (id != null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                val spoken = stringResource(R.string.lrc_hub_key_value, id.take(8))
                Text(id.take(8), style = WrappedType.numeral(24.sp), color = colors.textPrimary, maxLines = 1,
                    modifier = Modifier.weight(1f).testTag("lrc-hub-key").clearAndSetSemantics { contentDescription = spoken })
                EditorialTextButton(stringResource(R.string.lrc_hub_key_reset), onClick = { confirmReset = true },
                    modifier = Modifier.testTag("lrc-hub-reset-key"))
            }
        } else {
            Text(stringResource(R.string.lrc_hub_key_none), style = EditorialText.control, color = colors.textPrimary,
                modifier = Modifier.testTag("lrc-hub-key"))
        }
        Text(stringResource(R.string.lrc_hub_key_caption), style = LirixMobileTypography.bodySmall, color = colors.textSecondary,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
    }
    if (confirmReset) EditorialSheet(
        onDismiss = { confirmReset = false },
        kicker = stringResource(R.string.lrc_hub_key_title),
        title = stringResource(R.string.lrc_hub_key_reset_title),
        lead = stringResource(R.string.lrc_hub_key_reset_message),
        modifier = Modifier.testTag("lrc-hub-reset-dialog"),
        actions = {
            EditorialTextButton(stringResource(R.string.lrc_hub_cancel), onClick = { confirmReset = false })
            EditorialPrimaryButton(stringResource(R.string.lrc_hub_key_reset_confirm), modifier = Modifier.testTag("lrc-hub-reset-confirm"),
                onClick = {
                    settings.rotateIdentity()
                    status = resources.getString(R.string.lrc_hub_key_reset_done)
                    confirmReset = false
                })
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
