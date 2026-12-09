package com.lirix.app.ui.hub

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.rules.HubEntry
import com.lirix.app.rules.HubError
import com.lirix.app.storage.CustomLyricsRuleEntity
import java.util.Locale

/** Settings → Rules hub (spec rules_hub_v1.md §6). Opening the screen is what loads the catalogue. */
@Composable
fun RulesHubScreen(viewModel: RulesHubViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val catalog by viewModel.catalog.collectAsState()
    val installed by viewModel.installed.collectAsState()
    val busy by viewModel.busy.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf<String?>(null) }
    var askAnyway by remember { mutableStateOf<HubEntry?>(null) }

    LaunchedEffect(viewModel) { viewModel.loadOnce() }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val message = when (event) {
                is HubEvent.Activated -> context.getString(R.string.hub_result_activated, event.name)
                is HubEvent.Failed -> context.getString(R.string.hub_result_failed, event.name)
                is HubEvent.ChangedByUser -> context.getString(R.string.hub_result_changed, event.name)
                is HubEvent.Refused -> when (val err = event.error) {
                    is HubError.VersionDowngrade -> context.getString(
                        R.string.hub_result_downgrade,
                        event.name,
                        err.offeredVersion,
                        err.installedVersion
                    )
                    else -> context.getString(R.string.hub_result_refused, event.name)
                }
                is HubEvent.UpdatedStaysOff -> context.getString(R.string.hub_result_updated_off, event.name)
                is HubEvent.NothingFound -> if (event.draftSaved) {
                    askAnyway = event.entry
                    null
                } else context.getString(R.string.hub_result_update_unchecked, event.entry.name)
            }
            message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
    }

    val colors = MaterialTheme.colorScheme
    Scaffold(containerColor = colors.background, contentColor = colors.onBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Row(Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 4.dp, end = 20.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("hub-back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                }
                Text(stringResource(R.string.hub_title), modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
            }
        }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 600.dp).fillMaxWidth().testTag("hub-list")) {
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.hub_intro), style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant)
                        OutlinedTextField(value = query, onValueChange = { query = it.take(80) }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("hub-search"),
                            label = { Text(stringResource(R.string.hub_search)) })
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = mode == null, onClick = { mode = null }, label = { Text(stringResource(R.string.hub_filter_all)) })
                            for (m in MODES) {
                                FilterChip(selected = mode == m, onClick = { mode = if (mode == m) null else m },
                                    label = { Text(stringResource(modeLabel(m))) })
                            }
                        }
                    }
                }
                when (val state = catalog) {
                    HubCatalog.Loading -> item { Status(stringResource(R.string.hub_loading), progress = true) }
                    is HubCatalog.Failed -> item {
                        Status(errorText(state.error), retry = if (state.error == HubError.NotConfigured) null else viewModel::load)
                    }
                    is HubCatalog.Ready -> {
                        val q = query.trim().lowercase(Locale.ROOT)
                        val shown = state.index.entries.filter { e ->
                            (mode == null || e.mode == mode) &&
                                (q.isEmpty() || e.domain.contains(q) || e.name.lowercase(Locale.ROOT).contains(q))
                        }
                        if (shown.isEmpty()) item { Status(stringResource(R.string.hub_empty)) }
                        items(shown, key = { it.hubId }) { entry ->
                            EntryRow(entry, installed[RulesHubInstaller.ruleId(entry.hubId)], entry.hubId in busy) { viewModel.install(entry) }
                            HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                        }
                        if (state.index.hidden > 0) item {
                            Text(stringResource(R.string.hub_hidden, state.index.hidden), Modifier.padding(20.dp),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    askAnyway?.let { entry ->
        AlertDialog(
            onDismissRequest = { askAnyway = null },
            title = { Text(stringResource(R.string.hub_nothing_found_title)) },
            text = { Text(stringResource(R.string.hub_nothing_found_message, entry.domain)) },
            confirmButton = { TextButton(onClick = { askAnyway = null; viewModel.activateAnyway(entry) }) { Text(stringResource(R.string.hub_enable_anyway)) } },
            dismissButton = { TextButton(onClick = { askAnyway = null }) { Text(stringResource(R.string.hub_keep_draft)) } }
        )
    }
}

private val MODES = listOf("LYRICS", "SYNCED", "CHORDS", "MIXED")

private fun modeLabel(mode: String): Int = when (mode) {
    "SYNCED" -> R.string.teach_type_synced
    "CHORDS" -> R.string.teach_type_chords
    "MIXED" -> R.string.hub_mode_mixed
    else -> R.string.teach_type_lyrics
}

@Composable
private fun errorText(error: HubError): String = when (error) {
    HubError.NotConfigured -> stringResource(R.string.hub_not_configured)
    HubError.Network -> stringResource(R.string.hub_offline)
    is HubError.Http -> stringResource(R.string.hub_error_http, error.code)
    is HubError.StaleIndex -> stringResource(R.string.hub_error_stale_index)
    else -> stringResource(R.string.hub_error)
}

@Composable
private fun Status(text: String, progress: Boolean = false, retry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp).testTag("hub-status"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (progress) CircularProgressIndicator(Modifier.size(32.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
        retry?.let { OutlinedButton(onClick = it) { Text(stringResource(R.string.hub_retry)) } }
    }
}

@Composable
private fun EntryRow(entry: HubEntry, stored: CustomLyricsRuleEntity?, busy: Boolean, onInstall: () -> Unit) {
    val state = RulesHubInstaller.state(entry, stored)
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 20.dp, vertical = 12.dp).testTag("hub-entry-${entry.hubId}"),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.hub_entry_meta, entry.domain, stringResource(modeLabel(entry.mode)), entry.version),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            val note = when {
                state == HubInstallState.CHANGED_BY_USER -> R.string.hub_changed_by_user
                stored != null && !stored.isEnabled && com.lirix.app.ui.rules.SiteRules.rowOf(stored).state == com.lirix.app.ui.rules.SiteRuleState.OFF -> R.string.hub_switched_off
                stored != null && !stored.isEnabled -> R.string.hub_draft
                state == HubInstallState.INSTALLED -> R.string.hub_installed
                else -> null
            }
            note?.let { Text(stringResource(it), style = MaterialTheme.typography.labelMedium, color = colors.primary) }
        }
        Spacer(Modifier.width(12.dp))
        when {
            busy -> CircularProgressIndicator(Modifier.size(24.dp).testTag("hub-busy"))
            state == HubInstallState.NOT_INSTALLED -> OutlinedButton(onClick = onInstall, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.hub_install))
            }
            state == HubInstallState.UPDATE_AVAILABLE -> OutlinedButton(onClick = onInstall, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.hub_update))
            }
            // A draft can be checked again only when the catalogue version is not older than what is stored.
            state == HubInstallState.INSTALLED && stored != null &&
                entry.version >= RulesHubInstaller.installedVersion(stored) &&
                com.lirix.app.ui.rules.SiteRules.rowOf(stored).state == com.lirix.app.ui.rules.SiteRuleState.DRAFT -> OutlinedButton(onClick = onInstall, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.hub_check_again))
            }
        }
    }
}
