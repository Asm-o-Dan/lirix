package com.lirix.app.translations

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object TranslationLanguages {
    /** Languages the catalogues of published translations are searched in. */
    val published = listOf("ru", "en", "es", "pt", "zh")

    /** Every language Lirix can translate to, under its own name: the published ones, then by script and alphabet. */
    val labels: Map<String, String> = linkedMapOf(
        "ru" to "Русский", "en" to "English", "es" to "Español", "pt" to "Português", "zh" to "中文",
        "af" to "Afrikaans", "az" to "Azərbaycanca", "id" to "Bahasa Indonesia", "ms" to "Bahasa Melayu", "bs" to "Bosanski",
        "ca" to "Català", "cs" to "Čeština", "da" to "Dansk", "de" to "Deutsch", "et" to "Eesti", "eu" to "Euskara",
        "tl" to "Filipino", "fr" to "Français", "gl" to "Galego", "hr" to "Hrvatski", "is" to "Íslenska", "it" to "Italiano",
        "lv" to "Latviešu", "lt" to "Lietuvių", "hu" to "Magyar", "nl" to "Nederlands", "nb" to "Norsk", "pl" to "Polski",
        "ro" to "Română", "sq" to "Shqip", "sk" to "Slovenčina", "sl" to "Slovenščina", "fi" to "Suomi", "sv" to "Svenska",
        "vi" to "Tiếng Việt", "tr" to "Türkçe", "be" to "Беларуская", "bg" to "Български", "sr" to "Српски", "uk" to "Українська",
        "el" to "Ελληνικά", "ar" to "العربية", "fa" to "فارسی", "ur" to "اردو", "ug" to "ئۇيغۇرچە", "he" to "עברית",
        "hi" to "हिन्दी", "mr" to "मराठी", "bn" to "বাংলা", "gu" to "ગુજરાતી", "kn" to "ಕನ್ನಡ", "ml" to "മലയാളം",
        "ta" to "தமிழ்", "te" to "తెలుగు", "th" to "ไทย", "ko" to "한국어", "ja" to "日本語", "zh-Hant" to "繁體中文"
    )
    fun validated(value: String) = value.takeIf { it in labels } ?: "ru"

    /** A list short enough for a row of chips; the current choice is always in it. */
    fun shortList(current: String): Map<String, String> = (published + current).distinct().associateWith { labels.getValue(it) }
}

interface TranslationLanguagePreferences {
    val language: StateFlow<String>
    fun setLanguage(value: String)
}

class MemoryTranslationLanguagePreferences(initial: String = "ru", private val persist: (String) -> Unit = {}) : TranslationLanguagePreferences {
    private val state = MutableStateFlow(TranslationLanguages.validated(initial))
    override val language = state.asStateFlow()
    override fun setLanguage(value: String) {
        require(value in TranslationLanguages.labels)
        persist(value)
        state.value = value
    }
}
