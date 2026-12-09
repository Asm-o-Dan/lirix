package com.lirix.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lirix.app.storage.TrackMetadataEntity
import com.lirix.app.storage.TrackMetadataStatus
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlin.math.roundToInt

/** One stored fact as a ledger row: [label] ···· [value]; [line] is the whole localized phrase ("label: value"). */
data class TrackMetadataFact(val label: String, val value: String, val line: String)

/** What the track info dialog shows about stored metadata; pure, so it can be tested without UI. */
data class TrackMetadataView(
    /** Plain "label: value" lines, already localized. */
    val facts: List<String>,
    /** Label to percent 0..100. */
    val meters: List<Pair<String, Int>>,
    /** Why there is nothing to show, or where the data came from. */
    val note: String?,
    /** [facts] split into label and value for a ledger, in the same order. */
    val rows: List<TrackMetadataFact> = emptyList()
)

object TrackMetadataPresenter {
    private val keys = listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")
    private val sourceNames = mapOf("itunes" to "iTunes", "deezer" to "Deezer", "reccobeats" to "ReccoBeats", "lastfm" to "Last.fm", "musicbrainz" to "MusicBrainz")

    fun keyName(key: Int?, mode: Int?): String? {
        val name = keys.getOrNull(key ?: return null) ?: return null
        return when (mode) {
            1 -> LirixStrings.message("{0} мажор", name)
            0 -> LirixStrings.message("{0} минор", name)
            else -> name
        }
    }

    fun sourceList(sources: String): List<String> = sources.split(';').flatMap { it.substringAfter('=', "").split('+') }
        .mapNotNull { sourceNames[it.trim()] }.distinct()

    fun view(entity: TrackMetadataEntity?, enabled: Boolean): TrackMetadataView {
        fun empty(text: String) = TrackMetadataView(emptyList(), emptyList(), LirixStrings.message(text))
        if (entity == null) return empty(
            if (enabled) "Данные о треке появятся после 20 секунд прослушивания"
            else "Загрузка данных о треке выключена. Включить её можно в настройках."
        )
        when (entity.status) {
            TrackMetadataStatus.NOT_FOUND.name -> return empty("В каталогах этот трек не найден")
            TrackMetadataStatus.AMBIGUOUS.name -> return empty("Найдено несколько разных записей с таким названием; данные не взяты")
        }
        val rows = buildList {
            fun fact(label: String, value: String, line: String) = add(TrackMetadataFact(LirixStrings.message(label), value, LirixStrings.message(line, value)))
            entity.genreList().takeIf { it.isNotEmpty() }?.let { fact("Жанр", it.joinToString(", "), "Жанр: {0}") }
            entity.releaseYear?.let { fact("Год выпуска", "$it", "Год выпуска: {0}") }
            entity.durationMs?.takeIf { it > 0 }?.let { ms ->
                val seconds = (ms + 500) / 1000
                fact("Длительность", "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", "Длительность: {0}")
            }
            entity.bpm?.let { bpm ->
                val value = bpm.roundToInt()
                add(TrackMetadataFact(LirixStrings.message("Темп"), LirixStrings.message("{0} уд/мин", value), LirixStrings.message("Темп: {0} уд/мин", value)))
            }
            keyName(entity.musicalKey, entity.musicalMode)?.let { fact("Тональность", it, "Тональность: {0}") }
            entity.tagList().takeIf { it.isNotEmpty() }?.let { fact("Теги слушателей", it.joinToString(", "), "Теги слушателей: {0}") }
        }
        val meters = listOf(
            "Энергия" to entity.energy, "Позитивность" to entity.valence, "Танцевальность" to entity.danceability,
            "Акустичность" to entity.acousticness, "Инструментальность" to entity.instrumentalness,
            "Живое исполнение" to entity.liveness, "Речь" to entity.speechiness
        ).mapNotNull { (label, value) -> value?.let { LirixStrings.message(label) to (it * 100).roundToInt().coerceIn(0, 100) } }
        val names = sourceList(entity.sources)
        val note = when {
            entity.hasManualGenre() && names.isNotEmpty() ->
                LirixStrings.message("Жанр указан вами · Данные каталогов: {0}. Оценки звучания рассчитаны автоматически и могут ошибаться.", names.joinToString(", "))
            entity.hasManualGenre() ->
                LirixStrings.message("Жанр указан вами")
            names.isNotEmpty() ->
                LirixStrings.message("Данные каталогов: {0}. Оценки звучания рассчитаны автоматически и могут ошибаться.", names.joinToString(", "))
            else -> null
        }
        return TrackMetadataView(rows.map { it.line }, meters, note, rows)
    }
}

/**
 * Stored catalogue metadata of a track in the editorial ledger of the track info sheet: a section
 * label, `label ···· value` rows, optional inline manual genre editor (LRX-04), meters with
 * tabular figures and the provenance note.
 */
@Composable
fun TrackMetadataSection(
    entity: TrackMetadataEntity?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onSaveManualGenre: ((String) -> Unit)? = null
) {
    val c = LirixThemeTokens.colors
    val view = TrackMetadataPresenter.view(entity, enabled)
    var editingGenre by remember { mutableStateOf(false) }
    var genreDraft by remember(entity?.genres, editingGenre) {
        mutableStateOf(entity?.genreList()?.joinToString(", ").orEmpty())
    }
    Column(modifier.fillMaxWidth()) {
        EditorialLabel(LirixStrings.message("Данные о треке"))
        view.rows.forEach { EditorialLedgerRow(it.label, it.value, spoken = it.line) }
        if (onSaveManualGenre != null) {
            if (!editingGenre) {
                val actionText = LirixStrings.message(
                    if (entity?.genreList().orEmpty().isEmpty()) "Указать жанр" else "Изменить жанр"
                )
                EditorialTextButton(
                    text = actionText,
                    onClick = { editingGenre = true },
                    modifier = Modifier.padding(top = 4.dp).testTag("track-info-edit-genre")
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("track-info-genre-editor"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = genreDraft,
                        onValueChange = { genreDraft = it.take(200) },
                        singleLine = true,
                        label = { Text(LirixStrings.message("Жанр"), style = EditorialType.caption) },
                        placeholder = { Text(LirixStrings.message("Например: Rock, Indie"), style = EditorialType.body, color = c.textMuted) },
                        textStyle = EditorialText.field.copy(color = c.textPrimary),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = editorialAccent(c),
                            unfocusedBorderColor = c.borderSubtle,
                            focusedTextColor = c.textPrimary,
                            unfocusedTextColor = c.textPrimary
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("track-info-genre-input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EditorialTextButton(
                            text = LirixStrings.message("Отмена"),
                            onClick = { editingGenre = false },
                            modifier = Modifier.testTag("track-info-genre-cancel")
                        )
                        EditorialPrimaryButton(
                            text = LirixStrings.message("Сохранить"),
                            onClick = {
                                onSaveManualGenre(genreDraft)
                                editingGenre = false
                            },
                            modifier = Modifier.testTag("track-info-genre-save")
                        )
                    }
                }
            }
        }
        if (view.meters.isNotEmpty()) Column(Modifier.padding(top = if (view.rows.isEmpty()) 0.dp else 8.dp)) {
            view.meters.forEach { (label, percent) -> EditorialMeter(label, percent, spoken = "$label: $percent/100") }
        }
        view.note?.let {
            Text(it, style = EditorialType.caption, color = c.textSecondary,
                modifier = Modifier.padding(top = if (view.rows.isEmpty() && view.meters.isEmpty()) 2.dp else 12.dp))
        }
    }
}
