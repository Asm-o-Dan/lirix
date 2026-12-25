package com.lirix.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lirix.app.transfer.LibraryChanges
import com.lirix.app.transfer.LibrarySummary
import com.lirix.app.transfer.LibraryTransferProblem
import com.lirix.app.transfer.LibraryTransferStep
import com.lirix.app.transfer.LibraryTransferStep.Work
import com.lirix.app.ui.i18n.InterfaceLanguage
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.LirixThemeTokens
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun text(source: String, vararg arguments: Any?) = LirixStrings.message(source, *arguments)
private val locale: Locale get() = Locale.forLanguageTag(LirixStrings.currentLanguage.code)
private fun number(value: Int) = String.format(locale, "%,d", value)

/** «24 декабря 2026, 23:40» in the language of the interface and the time of this device. */
internal fun transferDate(at: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofPattern(if (LirixStrings.currentLanguage == InterfaceLanguage.RU) "d MMMM yyyy, HH:mm" else "MMMM d, yyyy, HH:mm", locale)
        .format(Instant.ofEpochMilli(at).atZone(zone))

/**
 * Settings → «Перенос библиотеки»: the library as one file, and what a file would add before anything is added.
 * [onShare] is null where there is nobody to hand the file to (the computer).
 */
@Composable
fun LibraryTransferSheet(
    step: LibraryTransferStep,
    onSave: () -> Unit,
    onShare: (() -> Unit)?,
    onOpen: () -> Unit,
    onTakeFileTexts: (Boolean) -> Unit,
    onAdd: () -> Unit,
    onRestart: () -> Unit,
    onDismiss: () -> Unit
) {
    val nothingNew = step is LibraryTransferStep.Preview && !step.changes.any
    EditorialSheet(
        onDismiss = onDismiss,
        kicker = text("Библиотека"),
        title = when (step) {
            is LibraryTransferStep.Start -> text("Перенос библиотеки")
            is LibraryTransferStep.Working -> text(when (step.work) { Work.SAVING -> "Готовим файл…"; Work.READING -> "Читаем файл…"; Work.ADDING -> "Добавляем…" })
            is LibraryTransferStep.Preview -> text(if (nothingNew) "Всё уже здесь" else "Что добавится")
            is LibraryTransferStep.Done -> text("Библиотека дополнена")
        },
        lead = when (step) {
            is LibraryTransferStep.Start -> text("Песни, заметки, тексты, переводы и история в одном файле. Его откроет Lirix на другом телефоне или компьютере.")
            is LibraryTransferStep.Working -> null
            is LibraryTransferStep.Preview -> origin(step)
            is LibraryTransferStep.Done -> null
        },
        dismissible = step !is LibraryTransferStep.Working,
        modifier = Modifier.testTag("library-transfer"),
        actions = {
            when (step) {
                is LibraryTransferStep.Start -> EditorialTextButton(text("Закрыть"), onDismiss, Modifier.testTag("transfer-close"))
                is LibraryTransferStep.Working -> Spacer(Modifier.heightIn(min = 48.dp))
                is LibraryTransferStep.Preview -> {
                    EditorialTextButton(text(if (nothingNew) "Назад" else "Отмена"), onRestart, Modifier.testTag("transfer-back"))
                    if (!nothingNew) EditorialPrimaryButton(text("Добавить"), onAdd, Modifier.testTag("transfer-add"))
                }
                is LibraryTransferStep.Done -> EditorialPrimaryButton(text("Готово"), onDismiss, Modifier.testTag("transfer-done"))
            }
        }
    ) {
        when (step) {
            is LibraryTransferStep.Start -> Start(step, onSave, onShare, onOpen)
            is LibraryTransferStep.Working -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 24.dp),
                color = LirixThemeTokens.colors.accentPrimary, trackColor = LirixThemeTokens.colors.borderSubtle)
            is LibraryTransferStep.Preview -> if (nothingNew) Note(text("В этом файле нет ничего нового для этого устройства.")) else {
                Changes(step.changes)
                if (step.changes.conflicts.isNotEmpty()) Conflicts(step.changes.conflicts, step.takeFileTexts, onTakeFileTexts)
                Note(text("Ничего не удаляется. Заметки с двух устройств складываются."))
            }
            is LibraryTransferStep.Done -> Changes(step.changes)
        }
    }
}

private fun origin(step: LibraryTransferStep.Preview): String {
    val date = transferDate(step.exportedAt)
    return when (step.fromPhone) {
        true -> text("Файл с телефона от {0}", date)
        false -> text("Файл с компьютера от {0}", date)
        null -> text("Файл от {0}", date)
    }
}

@Composable
private fun ColumnScope.Start(step: LibraryTransferStep.Start, onSave: () -> Unit, onShare: (() -> Unit)?, onOpen: () -> Unit) {
    val summary = step.summary
    EditorialLabel(text("Сейчас в библиотеке"))
    SummaryRows(summary)
    Spacer(Modifier.heightIn(min = 10.dp))
    EditorialHairline(color = LirixThemeTokens.colors.borderSubtle)
    val canSave = summary != null && !summary.isEmpty
    ActionRow("save", text("Сохранить в файл"), text(if (summary?.isEmpty == true) "Пока нечего сохранять" else "Место выберете сами"), canSave, onSave)
    onShare?.let { ActionRow("share", text("Отправить файл"), text("В мессенджер, на диск или рядом"), canSave, it) }
    ActionRow("open", text("Загрузить из файла"), text("Сначала покажем, что изменится"), true, onOpen)
    val message = step.problem?.let(::problemText) ?: step.saved?.let { text("Сохранено: {0}", it) }
    if (message != null) Text(message, style = EditorialType.bodyStrong,
        color = if (step.problem != null) MaterialTheme.colorScheme.error else LirixThemeTokens.colors.textPrimary,
        modifier = Modifier.padding(top = 12.dp).testTag("transfer-message").semantics { liveRegion = LiveRegionMode.Polite })
    Note(text("Файл не зашифрован: в нём ваши заметки и история. Настройки, ключи и обложки в него не входят."))
}

@Composable
private fun SummaryRows(summary: LibrarySummary?) {
    fun shown(value: Int?) = value?.let(::number) ?: "…"
    EditorialLedgerRow(text("Песни"), shown(summary?.tracks))
    EditorialLedgerRow(text("Свои тексты"), shown(summary?.ownTexts))
    EditorialLedgerRow(text("Заметки"), shown(summary?.notes))
    EditorialLedgerRow(text("Прослушивания"), shown(summary?.sessions))
}

/** Only what really changes: a row of zeroes tells nothing. */
@Composable
private fun Changes(changes: LibraryChanges) {
    Column(Modifier.padding(top = 10.dp).testTag("transfer-changes")) {
        listOf("Новые песни" to changes.tracks, "Дополнятся песни" to changes.updated, "Прослушивания" to changes.sessions,
            "Тексты и аккорды" to changes.texts, "Переводы" to changes.translations, "Свои правила" to changes.rules)
            .filter { it.second > 0 }.ifEmpty { listOf("Мелкие уточнения" to 1) }
            .forEach { (label, count) -> EditorialLedgerRow(text(label), "+${number(count)}") }
    }
}

@Composable
private fun Conflicts(songs: List<String>, takeFileTexts: Boolean, onChoose: (Boolean) -> Unit) {
    val colors = LirixThemeTokens.colors
    EditorialLabel(text("Правили на обоих устройствах"))
    Text(songs.take(3).joinToString("\n") + if (songs.size > 3) "\n" + text("и ещё {0}", number(songs.size - 3)) else "",
        style = EditorialType.body, color = colors.textPrimary, modifier = Modifier.padding(bottom = 6.dp).testTag("transfer-conflicts"))
    listOf(false to "Оставить тексты этого устройства", true to "Взять тексты из файла").forEach { (take, label) ->
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected = takeFileTexts == take, role = Role.RadioButton, onClick = { onChoose(take) })
            .testTag(if (take) "transfer-take-file" else "transfer-keep-own"), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = takeFileTexts == take, onClick = null,
                colors = RadioButtonDefaults.colors(selectedColor = colors.accentPrimary, unselectedColor = colors.textSecondary))
            Spacer(Modifier.width(12.dp))
            Text(text(label), style = EditorialText.control, color = colors.textPrimary)
        }
    }
}

@Composable
private fun ActionRow(id: String, title: String, detail: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = LirixThemeTokens.colors
    Column(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag("transfer-$id").alpha(if (enabled) 1f else 0.5f)) {
        Column(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            Text(title, style = EditorialText.control, color = colors.accentPrimary)
            Text(detail, style = EditorialType.caption, color = colors.textSecondary)
        }
        EditorialHairline(color = colors.borderSubtle)
    }
}

@Composable
private fun Note(message: String) = Text(message, style = EditorialType.caption, color = LirixThemeTokens.colors.textSecondary,
    modifier = Modifier.padding(top = 12.dp, bottom = 12.dp))

private fun problemText(problem: LibraryTransferProblem): String = text(when (problem) {
    LibraryTransferProblem.UNAVAILABLE -> "Не удалось открыть файл. Выберите другое место и попробуйте ещё раз."
    LibraryTransferProblem.NOT_LIRIX -> "Это не файл библиотеки Lirix."
    LibraryTransferProblem.DAMAGED -> "Файл повреждён или скачан не полностью. Библиотека не изменилась."
    LibraryTransferProblem.NEWER_VERSION -> "Файл из более новой версии Lirix. Обновите приложение на этом устройстве."
    LibraryTransferProblem.TOO_LARGE -> "Файл слишком большой для этого устройства."
    LibraryTransferProblem.LIBRARY -> "Не получилось. Библиотека осталась прежней."
})
