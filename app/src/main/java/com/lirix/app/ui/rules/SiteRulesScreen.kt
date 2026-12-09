package com.lirix.app.ui.rules

import android.widget.Toast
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lirix.app.R
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.ui.components.ExportRuleDialog

/** Settings → Lyrics sources: the user's control over site rules (intake SITE_RULES_SOURCES_20261118). */
@Composable
fun SiteRulesScreen(viewModel: SiteRulesViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val rows by viewModel.rows.collectAsState()
    val busy by viewModel.busy.collectAsState()
    var confirmDelete by remember { mutableStateOf<SiteRuleRow?>(null) }
    var askUnchecked by remember { mutableStateOf<SiteRuleRow?>(null) }
    var export by remember { mutableStateOf<CustomLyricsRuleEntity?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            val message = when (event) {
                is SiteRulesEvent.Deleted -> context.getString(R.string.sources_deleted, event.domain)
                is SiteRulesEvent.Failed -> context.getString(R.string.sources_action_failed, event.domain)
                is SiteRulesEvent.Checked -> {
                    val domain = event.row.rule.domain
                    when (val r = event.result) {
                        is SiteRuleCheck.Passed -> context.getString(if (r.activated) R.string.sources_checked_on else R.string.sources_checked_ok, domain)
                        SiteRuleCheck.Failed -> context.getString(
                            if (event.row.state == SiteRuleState.ON) R.string.sources_checked_failed_on else R.string.sources_checked_failed, domain)
                        SiteRuleCheck.Changed -> context.getString(R.string.sources_checked_changed, domain)
                        SiteRuleCheck.NothingFound -> {
                            // Only a draft needs the user's decision; a working rule simply stays as it is.
                            if (event.row.state == SiteRuleState.DRAFT) {
                                askUnchecked = event.row
                                null
                            } else context.getString(R.string.sources_checked_nothing, domain)
                        }
                    }
                }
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
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("sources-back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                }
                Text(stringResource(R.string.sources_title), modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
            }
        }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 600.dp).fillMaxWidth().testTag("sources-list")) {
                item {
                    Text(stringResource(R.string.sources_intro), Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                val list = rows
                when {
                    list == null -> item {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(32.dp))
                        }
                    }
                    list.isEmpty() -> item {
                        Text(stringResource(R.string.sources_empty), Modifier.padding(20.dp).testTag("sources-empty"),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    else -> items(list, key = { it.rule.id }) { row ->
                        RuleRow(
                            row = row,
                            busy = row.rule.id in busy,
                            onToggle = { viewModel.setEnabled(row, it) },
                            onCheck = { viewModel.check(row) },
                            onExport = { export = row.rule },
                            onDelete = { confirmDelete = row }
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                    }
                }
            }
        }
    }

    confirmDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.sources_delete_title)) },
            text = { Text(stringResource(R.string.sources_delete_message, row.rule.domain)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; viewModel.delete(row) }, modifier = Modifier.testTag("sources-delete-confirm")) {
                    Text(stringResource(R.string.sources_delete), color = colors.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.sources_cancel)) } }
        )
    }

    askUnchecked?.let { row ->
        AlertDialog(
            onDismissRequest = { askUnchecked = null },
            title = { Text(stringResource(R.string.sources_nothing_found_title)) },
            text = { Text(stringResource(R.string.sources_nothing_found_message, row.rule.domain)) },
            confirmButton = { TextButton(onClick = { askUnchecked = null; viewModel.enableUnchecked(row) }) { Text(stringResource(R.string.sources_enable_unchecked)) } },
            dismissButton = { TextButton(onClick = { askUnchecked = null }) { Text(stringResource(R.string.sources_keep_off)) } }
        )
    }

    export?.let { rule -> ExportRuleDialog(rule = rule, onDismiss = { export = null }) }
}

private fun modeLabel(mode: String): Int = when (mode) {
    "SYNCED" -> R.string.teach_type_synced
    "CHORDS" -> R.string.teach_type_chords
    "TRANSLATION" -> R.string.teach_type_translation
    "MIXED" -> R.string.hub_mode_mixed
    else -> R.string.teach_type_lyrics
}

private fun originLabel(origin: SiteRuleOrigin): Int = when (origin) {
    SiteRuleOrigin.OWN -> R.string.sources_origin_own
    SiteRuleOrigin.HUB -> R.string.sources_origin_hub
    SiteRuleOrigin.BUILT_IN -> R.string.sources_origin_built_in
}

private fun stateLabel(state: SiteRuleState): Int = when (state) {
    SiteRuleState.ON -> R.string.sources_state_on
    SiteRuleState.OFF -> R.string.sources_state_off
    SiteRuleState.DRAFT -> R.string.sources_state_draft
}

@Composable
private fun RuleRow(
    row: SiteRuleRow,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onCheck: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val domain = row.rule.domain
    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
        .testTag("sources-row-${row.rule.id}"),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(domain, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${stringResource(modeLabel(row.mode))} · ${stringResource(originLabel(row.origin))}",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(stringResource(stateLabel(row.state)), style = MaterialTheme.typography.labelMedium,
                color = if (row.state == SiteRuleState.ON) colors.primary else colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        when {
            busy -> CircularProgressIndicator(Modifier.size(24.dp).testTag("sources-busy"))
            row.state == SiteRuleState.DRAFT -> OutlinedButton(onClick = onCheck, modifier = Modifier.heightIn(min = 48.dp).testTag("sources-check")) {
                Text(stringResource(R.string.sources_check))
            }
            else -> {
                val label = stringResource(R.string.sources_switch, domain)
                Switch(checked = row.state == SiteRuleState.ON, onCheckedChange = onToggle,
                    modifier = Modifier.semantics { contentDescription = label }.testTag("sources-switch"))
            }
        }
        Box {
            val more = stringResource(R.string.sources_more, domain)
            IconButton(onClick = { menu = true }, enabled = !busy, modifier = Modifier.size(48.dp).testTag("sources-more")) {
                Icon(Icons.Default.MoreVert, more)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (row.state != SiteRuleState.DRAFT) DropdownMenuItem(text = { Text(stringResource(R.string.sources_check)) },
                    onClick = { menu = false; onCheck() })
                DropdownMenuItem(text = { Text(stringResource(R.string.sources_export)) }, onClick = { menu = false; onExport() })
                if (row.origin != SiteRuleOrigin.BUILT_IN) DropdownMenuItem(
                    text = { Text(stringResource(R.string.sources_delete), color = colors.error) },
                    onClick = { menu = false; onDelete() },
                    modifier = Modifier.testTag("sources-delete"))
            }
        }
    }
}
