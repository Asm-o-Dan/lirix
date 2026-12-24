package com.lirix.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.lirix.app.R
import com.lirix.app.analytics.PeriodMood
import com.lirix.app.analytics.SoundRecordKind
import com.lirix.app.analytics.SoundTrait

@Composable
internal fun PeriodMood.label(): String = stringResource(when (this) {
    PeriodMood.BRIGHT_DRIVE -> R.string.wrapped_mood_bright_drive
    PeriodMood.DARK_DRIVE -> R.string.wrapped_mood_dark_drive
    PeriodMood.BRIGHT_CALM -> R.string.wrapped_mood_bright_calm
    PeriodMood.DARK_CALM -> R.string.wrapped_mood_dark_calm
})

@Composable
internal fun SoundTrait.label(): String = stringResource(when (this) {
    SoundTrait.ENERGY -> R.string.wrapped_trait_energy
    SoundTrait.VALENCE -> R.string.wrapped_trait_valence
    SoundTrait.DANCEABILITY -> R.string.wrapped_trait_danceability
    SoundTrait.ACOUSTICNESS -> R.string.wrapped_trait_acousticness
})

@Composable
internal fun SoundRecordKind.label(): String = stringResource(when (this) {
    SoundRecordKind.FASTEST -> R.string.wrapped_record_fastest
    SoundRecordKind.MOST_ENERGETIC -> R.string.wrapped_record_energetic
    SoundRecordKind.CALMEST -> R.string.wrapped_record_calmest
    SoundRecordKind.HAPPIEST -> R.string.wrapped_record_happiest
})

/** Section title of an achievement category; unknown categories fall into "special". */
@Composable
fun achievementCategoryLabel(category: String): String = stringResource(when (category) {
    "LISTENING" -> R.string.achievement_category_listening
    "EXPLORATION" -> R.string.achievement_category_exploration
    "LYRICS" -> R.string.achievement_category_lyrics
    "SOUND" -> R.string.achievement_category_sound
    else -> R.string.achievement_category_special
})

val achievementCategoryOrder = listOf("LISTENING", "EXPLORATION", "SOUND", "LYRICS", "SPECIAL")
