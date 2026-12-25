package com.lirix.app.ui.components

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import com.lirix.app.feature.lyrics.romanization.RomanizationDisplayMode
import com.lirix.app.feature.lyrics.romanization.RomanizationLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private const val LYRICS_READING_PREFERENCES = "lyrics_reading_preferences"

/** «Подсветка по словам»: fills the active karaoke line word by word when its LRC has word times. */
class WordHighlightSettings(private val preferences: SharedPreferences) {
    private val _enabled = MutableStateFlow(preferences.getBoolean(KEY, true))
    val enabled: StateFlow<Boolean> = _enabled

    fun setEnabled(value: Boolean) {
        preferences.edit().putBoolean(KEY, value).apply()
        _enabled.value = value
    }

    companion object {
        private const val KEY = "word_highlight"
        @Volatile private var instance: WordHighlightSettings? = null

        /** One instance per process: the switch must reach the open player at once. */
        fun of(context: Context): WordHighlightSettings = instance ?: synchronized(this) {
            instance ?: WordHighlightSettings(context.applicationContext.getSharedPreferences(LYRICS_READING_PREFERENCES, Context.MODE_PRIVATE)).also { instance = it }
        }
    }
}

/** Independent of UI locale and original lyrics; per-track source language survives recreation. */
class LyricsReadingPreferences(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(LYRICS_READING_PREFERENCES, Context.MODE_PRIVATE)
    private fun key(trackKey: String) = "language_" + MessageDigest.getInstance("SHA-256").digest(trackKey.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    fun language(trackKey: String?): RomanizationLanguage = trackKey?.let { id ->
        runCatching { RomanizationLanguage.valueOf(preferences.getString(key(id), "AUTO") ?: "AUTO") }.getOrDefault(RomanizationLanguage.AUTO)
    } ?: RomanizationLanguage.AUTO
    fun saveLanguage(trackKey: String?, language: RomanizationLanguage) {
        if (trackKey != null) preferences.edit().putString(key(trackKey), language.name).apply()
    }
    fun mode(): RomanizationDisplayMode = runCatching {
        RomanizationDisplayMode.valueOf(preferences.getString("display_mode", "ORIGINAL_ONLY") ?: "ORIGINAL_ONLY")
    }.getOrDefault(RomanizationDisplayMode.ORIGINAL_ONLY)
    fun saveMode(mode: RomanizationDisplayMode) { preferences.edit().putString("display_mode", mode.name).apply() }
}
