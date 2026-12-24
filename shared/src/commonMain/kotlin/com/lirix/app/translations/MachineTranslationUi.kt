package com.lirix.app.translations

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lirix.app.ui.i18n.LirixStrings.message
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val MEGABYTE = 1_000_000L
private fun megabytes(bytes: Long) = (bytes + MEGABYTE - 1) / MEGABYTE

/** What the reader sees until the automatic translation is there. */
@Composable
internal fun MachineTranslationStatus(state: MachineTranslationState, fallback: MachineTranslationFallback, hasOriginal: Boolean, onChooseLanguage: () -> Unit) {
    val c = LirixThemeTokens.colors
    val progress = fallback.downloadProgress?.collectAsState()?.value
    @Composable fun Note(text: String) = Text(text, color = c.textSecondary)
    @Composable fun Action(label: String, onClick: () -> Unit) = TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) { Text(label) }
    if (!hasOriginal) return Note(message("Для перевода нужен текст песни"))
    if (state.busy) {
        if (progress != null && progress.total > 0) {
            LinearProgressIndicator(progress = (progress.received.toFloat() / progress.total).coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth())
            Note(message("Загружаем язык: {0} из {1} МБ", progress.received / MEGABYTE, megabytes(progress.total)))
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Note(message("Переводим…"))
        }
        return
    }
    if (state.failed) {
        Text(message("Не удалось перевести. Текст песни на месте."), color = MaterialTheme.colorScheme.error)
        return Action(message("Повторить")) { state.retry() }
    }
    when (val result = state.result) {
        is MachineTranslationResult.DownloadNeeded -> {
            Note(message("Чтобы перевести песню, нужно один раз скачать язык: {0} МБ. Без Wi-Fi Lirix сначала спрашивает.", megabytes(result.bytes)))
            Action(message("Скачать и перевести")) { state.retry(download = true) }
        }
        is MachineTranslationResult.OnlineConsentNeeded -> {
            Note(message("Этот язык Lirix переводит через свой сервер. Отправится только текст песни, без названия и исполнителя. Разрешение можно отозвать в «Перевод и язык»."))
            Action(message("Разрешить и перевести")) {
                runCatching { fallback.setOnlineAllowed(true) }.onSuccess { state.retry() }.onFailure { state.failed = true }
            }
        }
        is MachineTranslationResult.Unsupported -> {
            Note(message("Перевод с этого языка пока недоступен: {0}", fallback.languageName(result.sourceLanguage)))
            Action(message("Указать другой язык песни"), onChooseLanguage)
        }
        MachineTranslationResult.UnknownLanguage -> {
            Note(message("Не удалось определить язык песни"))
            Action(message("Указать язык песни"), onChooseLanguage)
        }
        MachineTranslationResult.NoConnection -> {
            Note(message("Нет связи. Подключитесь к интернету и повторите."))
            Action(message("Повторить")) { state.retry() }
        }
        MachineTranslationResult.NoSpace -> {
            Note(message("Не хватает места, чтобы скачать язык. Освободите память и повторите."))
            Action(message("Повторить")) { state.retry() }
        }
        MachineTranslationResult.SameLanguage -> Note(message("Песня уже на выбранном языке"))
        is MachineTranslationResult.Translated, null -> Unit
    }
}

/** [detected] is the language found for the current song; [showSong] is off when a person's translation is shown. */
@Composable
internal fun MachineTranslationSettings(
    fallback: MachineTranslationFallback, trackKey: String, detected: String?, showSong: Boolean,
    onChooseLanguage: () -> Unit, onOpenLink: (String) -> Unit, onError: (String) -> Unit
) {
    val c = LirixThemeTokens.colors
    val scope = rememberCoroutineScope()
    val enabled by fallback.enabled.collectAsState()
    val online = fallback.onlineAllowed?.collectAsState()?.value
    val sources by fallback.sourceLanguages.collectAsState()
    var stored by remember(fallback) { mutableLongStateOf(0L) }
    LaunchedEffect(fallback, detected) { stored = quietly { fallback.storedBytes() } ?: 0L }
    fun change(action: () -> Unit) { runCatching(action).onFailure { onError(message("Не удалось изменить настройку")) } }

    @Composable
    fun Toggle(label: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, color = c.textPrimary)
                Text(note, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = checked, onCheckedChange = { value -> change { onChange(value) } }, modifier = Modifier.semantics { contentDescription = label })
        }
    }

    Toggle(message("Автоматический перевод"), message("Если готового перевода нет, Lirix переведёт песню сам. В стихах и идиомах возможны ошибки."),
        enabled, fallback::setEnabled)
    if (enabled && showSong) {
        val chosen = sources[trackKey]
        TextButton(onClick = onChooseLanguage, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(when {
                chosen != null -> message("Язык песни: {0} ▾", fallback.languageName(chosen))
                detected != null -> message("Язык песни: {0}, определён автоматически ▾", fallback.languageName(detected))
                else -> message("Язык песни определяется автоматически ▾")
            })
        }
    }
    if (enabled && online != null) Toggle(message("Онлайн-перевод"),
        message("Для языков, которых нет на устройстве. Текст песни уходит на сервер Lirix без названия и исполнителя и там не хранится."), online, fallback::setOnlineAllowed)
    if (stored > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(message("Скачанные языки: {0} МБ", megabytes(stored)), color = c.textSecondary, modifier = Modifier.weight(1f))
        TextButton(onClick = {
            scope.launch {
                quietly { fallback.clearStorage() } ?: onError(message("Не удалось удалить скачанные языки"))
                stored = quietly { fallback.storedBytes() } ?: stored
            }
        }) { Text(message("Удалить")) }
    }
    fallback.notice?.let { notice ->
        Text(message(notice.text), color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        notice.links.forEach { (label, address) -> TextButton(onClick = { onOpenLink(address) }) { Text(message(label)) } }
    }
}

private suspend fun <T : Any> quietly(action: suspend () -> T): T? = try { action() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

/** [nameOf] adds a name in the language of the interface, so that a language is found by either. */
@Composable
internal fun LanguagePickerDialog(title: String, selected: String?, automatic: String?, nameOf: (String) -> String, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val c = LirixThemeTokens.colors
    var query by remember { mutableStateOf("") }
    val found = remember(query) {
        val wanted = query.trim()
        TranslationLanguages.labels.entries.filter { (code, label) -> label.contains(wanted, true) || nameOf(code).contains(wanted, true) }
    }
    @Composable
    fun Option(label: String, note: String?, chosen: Boolean, onClick: () -> Unit) {
        Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(vertical = 8.dp), verticalArrangement = Arrangement.Center) {
            Text(if (chosen) "$label ✓" else label, color = c.textPrimary)
            if (note != null) Text(note, color = c.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text(message("Найти язык")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    if (automatic != null && query.isBlank()) item { Option(automatic, null, selected == null) { onPick(null) } }
                    items(found, key = { it.key }) { (code, label) ->
                        Option(label, nameOf(code).takeIf { !it.equals(label, true) }, code == selected) { onPick(code) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(message("Закрыть")) } })
}
