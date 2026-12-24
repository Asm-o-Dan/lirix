package com.lirix.app.translations.engine

import java.lang.Character.UnicodeScript

/**
 * The language a song is translated from, and the language of each of its lines: null for a line
 * that stays as it is (empty, a section header, or words in some third language).
 */
data class SongLanguage(val source: String, val lines: List<String?>)

/** Offline detection for lyrics: short, repetitive and often mixed with another language. */
class SongLanguageDetector(private val classify: (text: String, limit: Int) -> List<FastTextClassifier.Prediction>) {
    /**
     * Languages in a script of their own are looked at first: English lines of a Korean song are not
     * its language. Words already in [target] need no translation, so the rest decides then. Null when
     * the language is unclear.
     */
    fun detect(lines: List<String>, target: String): SongLanguage? {
        val scripts = lines.map(::scriptOf)
        val spoken = lines.indices.filter { scripts[it] != null }.distinctBy { lines[it].trim().lowercase() }
        val groups = spoken.groupBy { scripts[it]!! }.entries
            .filter { it.value.size * SMALLEST_SHARE >= spoken.size }
            .sortedWith(compareBy({ it.key == UnicodeScript.LATIN }, { -it.value.size }))
        var alreadyTarget = false
        for ((script, members) in groups) {
            val language = identify(members.joinToString(" ") { lines[it].trim() }) ?: continue
            if (language == target) { alreadyTarget = true; continue }
            return SongLanguage(language, lines.indices.map { index ->
                scripts[index]?.let { lineLanguage(lines[index], it, script, language, target) }
            })
        }
        return if (alreadyTarget) SongLanguage(target, lines.map { null }) else null
    }

    /** The user named the language: every line with words is in it. */
    fun assume(lines: List<String>, language: String) = SongLanguage(language, lines.map { line -> language.takeIf { scriptOf(line) != null } })

    private fun lineLanguage(line: String, script: UnicodeScript, mainScript: UnicodeScript, main: String, target: String): String? {
        val best = if (line.count(Char::isLetter) >= LINE_LETTERS) candidates(line).firstOrNull()?.takeIf { it.second >= LINE_CERTAINTY }?.first else null
        val known = best == "en" || best == target
        return when {
            script == mainScript -> if (known) best else main
            best != null -> best.takeIf { known || it == main }
            script == UnicodeScript.LATIN -> "en"
            else -> null
        }
    }

    private fun identify(text: String): String? {
        val (language, probability) = candidates(text).firstOrNull() ?: return null
        val enough = if (text.count(Char::isLetter) >= SURE_LETTERS) LONG_CERTAINTY else SHORT_CERTAINTY
        return language.takeIf { probability >= enough }
    }

    /** Close variants count together, so that they do not split the vote. */
    private fun candidates(text: String): List<Pair<String, Float>> {
        val letters = text.count(Char::isLetter)
        val readable = if (text.count(Char::isUpperCase) * 2 > letters) text.lowercase() else text
        return classify(readable, 8).groupBy({ appCode(it.label, readable) }, { it.probability })
            .map { (language, shares) -> language to shares.sum() }.sortedByDescending { it.second }
    }

    private fun appCode(label: String, text: String): String = when (label) {
        "no", "nn" -> "nb"
        "sh" -> if (text.any { it in '\u0400'..'\u04FF' }) "sr" else "hr"
        "arz" -> "ar"
        "als", "bar" -> "de"
        "sco" -> "en"
        "zh", "yue", "wuu" -> if (text.count { it in TRADITIONAL } > text.count { it in SIMPLIFIED }) "zh-Hant" else "zh"
        else -> label
    }

    companion object {
        /** A script counts from one line in seven. */
        private const val SMALLEST_SHARE = 7
        private const val SURE_LETTERS = 40
        private const val LONG_CERTAINTY = .4f
        private const val SHORT_CERTAINTY = .8f
        private const val LINE_LETTERS = 14
        private const val LINE_CERTAINTY = .8f
        private const val TRADITIONAL = "們這個來說時過對沒還會愛開關長門問間見覺聽讓從現實夢淚為與無東風飛離誰歲憶樣難歡頭寫後點燈雙"
        private const val SIMPLIFIED = "们这个来说时过对没还会爱开关长门问间见觉听让从现实梦泪为与无东风飞离谁岁忆样难欢头写后点灯双"
        private val HEADER = Regex("\\s*\\[[^\\]]*]\\s*")

        /** Uses the published language identification model `lid.176` (CC BY-SA 3.0). */
        fun load(): SongLanguageDetector {
            val model = checkNotNull(SongLanguageDetector::class.java.getResourceAsStream("/translation/lid.176.ftz")) { "Language model is missing" }
            return SongLanguageDetector(FastTextClassifier(model.use { it.readBytes() })::predict)
        }

        /** The script most of the letters are in; null when there is nothing to translate. */
        internal fun scriptOf(line: String): UnicodeScript? {
            if (HEADER.matches(line)) return null
            val scripts = line.codePoints().filter(Character::isLetter).toArray().map { code ->
                when (val script = UnicodeScript.of(code)) {
                    UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.BOPOMOFO -> UnicodeScript.HAN
                    // The long vowel mark of kana belongs to several scripts.
                    UnicodeScript.COMMON, UnicodeScript.INHERITED -> if (code in 0x3000..0x30FF) UnicodeScript.HAN else script
                    else -> script
                }
            }
            return scripts.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        }
    }
}
