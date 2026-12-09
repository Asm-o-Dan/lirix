package com.lirix.app.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lirix.app.desktop.hub.DesktopHubCatalog
import com.lirix.app.desktop.hub.DesktopRulesHubController
import com.lirix.app.feature.lyrics.HubRuleInstallState
import com.lirix.app.feature.lyrics.SharedRulesHubInstaller
import com.lirix.app.rules.HubEntry
import com.lirix.app.rules.HubError
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.LirixThemeTokens
import java.util.Locale

private val DESKTOP_HUB_MODES = listOf("LYRICS", "SYNCED", "CHORDS", "MIXED")

/**
 * Desktop Rules Hub dialog (SPEC-RULES-HUB-01 §6–§7, HUB-DESKTOP Slice 2).
 * Loads the signed catalog only when opened, installs rules as DRAFT first, and verifies them on
 * up to 3 library tracks before switching them on.
 */
@Composable
internal fun DesktopRulesHubDialog(
    controller: DesktopRulesHubController,
    onDismiss: () -> Unit
) {
    DesktopFeatureDialog(LirixStrings.message("Хаб правил"), onDismiss) {
        DesktopRulesHubContent(controller = controller, onDismiss = onDismiss)
    }
}

@Composable
internal fun ColumnScope.DesktopRulesHubContent(
    controller: DesktopRulesHubController,
    onDismiss: () -> Unit
) {
    val c = LirixThemeTokens.colors
    val catalog by controller.catalog.collectAsState()
    val installed by controller.installed.collectAsState()
    val busy by controller.busy.collectAsState()
    val feedback by controller.feedback.collectAsState()
    val askAnyway by controller.askAnyway.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedMode by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(controller) { controller.loadOnce() }

    Text(LirixStrings.message("Хаб правил"), color = c.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
    Text(
        LirixStrings.message(
            "Правило учит Lirix брать тексты с одного сайта. При установке оно проверяется на 3 песнях из вашей медиатеки: их названия и исполнители уйдут только на этот сайт."
        ),
        color = c.textSecondary,
        fontSize = 13.sp
    )
    OutlinedTextField(
        value = query,
        onValueChange = { query = it.take(80) },
        singleLine = true,
        label = { Text(LirixStrings.message("Поиск по сайту")) },
        modifier = Modifier.fillMaxWidth().testTag("hub-search")
    )
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = selectedMode == null,
            onClick = { selectedMode = null },
            label = { Text(LirixStrings.message("Все")) },
            modifier = Modifier.testTag("hub-filter-ALL")
        )
        for (mode in DESKTOP_HUB_MODES) {
            FilterChip(
                selected = selectedMode == mode,
                onClick = { selectedMode = if (selectedMode == mode) null else mode },
                label = { Text(hubModeLabel(mode)) },
                modifier = Modifier.testTag("hub-filter-$mode")
            )
        }
    }
    askAnyway?.let { entry ->
        Surface(
            color = c.surfaceElevated,
            modifier = Modifier.fillMaxWidth().testTag("hub-nothing-found-prompt")
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    LirixStrings.message("Песни не нашлись"),
                    color = c.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    LirixStrings.message(
                        "Ни одна из ваших песен не нашлась на {0}, поэтому правило не удалось проверить. Включить всё равно?",
                        entry.domain
                    ),
                    color = c.textSecondary,
                    fontSize = 13.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { controller.activateAnyway(entry) },
                        modifier = Modifier.testTag("hub-enable-anyway")
                    ) {
                        Text(LirixStrings.message("Включить"))
                    }
                    OutlinedButton(
                        onClick = controller::dismissAskAnyway,
                        modifier = Modifier.testTag("hub-keep-draft")
                    ) {
                        Text(LirixStrings.message("Не включать"))
                    }
                }
            }
        }
    }
    feedback?.let { text ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.surfaceCard)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("hub-feedback"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text, color = c.textPrimary, modifier = Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = controller::dismissFeedback) {
                Text(LirixStrings.message("Закрыть"))
            }
        }
    }
    HorizontalDivider()
    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("hub-list"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (val state = catalog) {
            DesktopHubCatalog.Loading -> item {
                HubStatusBlock(
                    text = LirixStrings.message("Загружаем каталог…"),
                    progress = true
                )
            }
            is DesktopHubCatalog.Failed -> item {
                HubStatusBlock(
                    text = hubErrorText(state.error),
                    retry = if (state.error == HubError.NotConfigured) null else controller::load
                )
            }
            is DesktopHubCatalog.Ready -> {
                val q = query.trim().lowercase(Locale.ROOT)
                val shown = state.index.entries.filter { entry ->
                    (selectedMode == null || entry.mode == selectedMode) &&
                        (q.isEmpty() || entry.domain.contains(q) || entry.name.lowercase(Locale.ROOT).contains(q))
                }
                if (shown.isEmpty()) {
                    item { HubStatusBlock(text = LirixStrings.message("Подходящих правил нет.")) }
                }
                items(shown, key = { it.hubId }) { entry ->
                    val stored = installed[SharedRulesHubInstaller.ruleId(entry.hubId)]
                    DesktopHubEntryRow(
                        entry = entry,
                        stored = stored,
                        isBusy = entry.hubId in busy,
                        onInstall = { controller.install(entry) }
                    )
                }
                if (state.index.hidden > 0) {
                    item {
                        Text(
                            LirixStrings.message(
                                "Скрыто: {0} (нужна новая версия Lirix или правило сломано)",
                                state.index.hidden
                            ),
                            color = c.textMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
        }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("hub-close")) {
            Text(LirixStrings.message("Закрыть"))
        }
    }
}

@Composable
private fun HubStatusBlock(
    text: String,
    progress: Boolean = false,
    retry: (() -> Unit)? = null
) {
    val c = LirixThemeTokens.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp, horizontal = 12.dp)
            .testTag("hub-status"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (progress) CircularProgressIndicator(modifier = Modifier.size(28.dp))
        Text(text, color = c.textSecondary, fontSize = 14.sp)
        retry?.let { onRetry ->
            OutlinedButton(onClick = onRetry, modifier = Modifier.testTag("hub-retry")) {
                Text(LirixStrings.message("Повторить"))
            }
        }
    }
}

@Composable
private fun DesktopHubEntryRow(
    entry: HubEntry,
    stored: CustomLyricsRuleEntity?,
    isBusy: Boolean,
    onInstall: () -> Unit
) {
    val c = LirixThemeTokens.colors
    val installState = SharedRulesHubInstaller.state(entry, stored)
    val isDraft = stored != null && SharedRulesHubInstaller.isDraft(stored)
    val isSwitchedOff = stored != null && SharedRulesHubInstaller.isSwitchedOff(stored)
    Surface(
        color = c.surfaceCard,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hub-entry-${entry.hubId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    entry.name,
                    color = c.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    LirixStrings.message("{0} · {1} · v{2}", entry.domain, hubModeLabel(entry.mode), entry.version),
                    color = c.textSecondary,
                    fontSize = 12.sp
                )
                val note = when {
                    installState == HubRuleInstallState.CHANGED_BY_USER ->
                        LirixStrings.message("Изменено вами — не обновляется")
                    isSwitchedOff ->
                        LirixStrings.message("Выключено вами")
                    stored != null && !stored.isEnabled && isDraft ->
                        LirixStrings.message("Черновик: выключено до проверки")
                    installState == HubRuleInstallState.INSTALLED ->
                        LirixStrings.message("Установлено")
                    else -> null
                }
                note?.let { Text(it, color = c.accentPrimary, fontSize = 12.sp) }
            }
            Spacer(Modifier.width(12.dp))
            when {
                isBusy -> CircularProgressIndicator(modifier = Modifier.size(22.dp).testTag("hub-busy"))
                installState == HubRuleInstallState.NOT_INSTALLED -> OutlinedButton(
                    onClick = onInstall,
                    modifier = Modifier.testTag("hub-action-${entry.hubId}")
                ) {
                    Text(LirixStrings.message("Установить"))
                }
                installState == HubRuleInstallState.UPDATE_AVAILABLE -> OutlinedButton(
                    onClick = onInstall,
                    modifier = Modifier.testTag("hub-action-${entry.hubId}")
                ) {
                    Text(LirixStrings.message("Обновить"))
                }
                installState == HubRuleInstallState.INSTALLED && stored != null &&
                    entry.version >= SharedRulesHubInstaller.installedVersion(stored) &&
                    isDraft -> OutlinedButton(
                    onClick = onInstall,
                    modifier = Modifier.testTag("hub-action-${entry.hubId}")
                ) {
                    Text(LirixStrings.message("Проверить снова"))
                }
            }
        }
    }
}

private fun hubModeLabel(mode: String): String = when (mode.uppercase(Locale.ROOT)) {
    "SYNCED" -> "LRC"
    "CHORDS" -> LirixStrings.message("Аккорды")
    "MIXED" -> LirixStrings.message("Текст и аккорды")
    else -> LirixStrings.message("Текст")
}

private fun hubErrorText(error: HubError): String = when (error) {
    HubError.NotConfigured -> LirixStrings.message("В этой версии каталог ещё не подключён.")
    HubError.Network -> LirixStrings.message("Нет связи с каталогом.")
    is HubError.Http -> LirixStrings.message("Каталог недоступен (ошибка {0}).", error.code)
    is HubError.StaleIndex -> LirixStrings.message("Каталог старее ранее принятого и отклонён для защиты от отката.")
    else -> LirixStrings.message("Каталог не прошёл проверку и не загружен.")
}
