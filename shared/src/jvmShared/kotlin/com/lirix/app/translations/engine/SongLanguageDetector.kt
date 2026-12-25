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
            val language = identify(members.joinToString(" ") { lines[it].trim() }, script) ?: continue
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

    /**
     * Null rather than a bad guess: a Russian or Hindi song written in Latin letters resembles some
     * other language a little, and its translation would be nonsense.
     */
    private fun identify(text: String, script: UnicodeScript): String? {
        val candidates = candidates(text)
        val letters = text.count(Char::isLetter)
        val long = letters >= SURE_LETTERS
        val (language, probability) = candidates.firstOrNull() ?: return languageOfScript(text, script)
        val rival = candidates.getOrNull(1)?.second ?: 0f
        val certain = if (script != UnicodeScript.LATIN) probability >= if (long) LONG_CERTAINTY else SHORT_CERTAINTY
        else {
            val family = FAMILIES.firstOrNull { language in it }
            val shared = if (family == null) probability else candidates.sumOf { (code, share) -> if (code in family) share.toDouble() else .0 }.toFloat()
            when {
                language == "en" -> probability >= ENGLISH_CERTAINTY && probability >= 3 * rival
                long && language in WITH_OWN_LETTERS && text.all { it.code < 128 || !it.isLetter() } -> probability >= PLAIN_CERTAINTY
                long -> shared >= LATIN_CERTAINTY
                else -> probability >= SHORT_LATIN_CERTAINTY && probability >= 2.5f * rival
            }
        }
        return if (certain) scandinavian(language, text) else languageOfScript(text, script)
    }

    /** Scripts that belong to one language tell it even when the words say nothing. */
    private fun languageOfScript(text: String, script: UnicodeScript): String? = SCRIPTS[script]
        ?: "ja".takeIf { script == UnicodeScript.HAN && text.count { it in '\u3040'..'\u30FF' } * 5 >= text.count(Char::isLetter) }

    /** Norwegian is often taken for Danish or Swedish; their most common words differ. */
    private fun scandinavian(language: String, text: String): String {
        if (language !in COMMON_WORDS) return language
        val words = text.lowercase().split(NOT_LETTERS)
        val hits = COMMON_WORDS.mapValues { (_, common) -> words.count { it in common } }
        val best = hits.maxBy { it.value }
        return if (best.value > hits.getValue(language)) best.key else language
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
        private const val SHORT_CERTAINTY = .75f
        private const val ENGLISH_CERTAINTY = .3f
        private const val LATIN_CERTAINTY = .6f
        private const val SHORT_LATIN_CERTAINTY = .5f
        private const val PLAIN_CERTAINTY = .9f
        private const val LINE_LETTERS = 14
        private const val LINE_CERTAINTY = .8f
        private const val TRADITIONAL = "們這個來說時過對沒還會愛開關長門問間見覺聽讓從現實夢淚為與無東風飛離誰歲憶樣難歡頭寫後點燈雙"
        private const val SIMPLIFIED = "们这个来说时过对没还会爱开关长门问间见觉听让从现实梦泪为与无东风飞离谁岁忆样难欢头写后点灯双"

        /** Neighbours that share the vote of one song; any of them is translated far better than nothing. */
        private val FAMILIES = listOf(setOf("hr", "bs", "sr"), setOf("da", "nb", "sv"), setOf("cs", "sk"), setOf("id", "ms"), setOf("es", "gl", "ca", "pt", "oc"))
        private val WITH_OWN_LETTERS = setOf("pl", "cs", "sk", "hu", "ro", "lv", "lt", "is", "vi", "tr", "az", "et")
        private val SCRIPTS = mapOf(UnicodeScript.HANGUL to "ko", UnicodeScript.THAI to "th", UnicodeScript.GREEK to "el", UnicodeScript.HEBREW to "he",
            UnicodeScript.BENGALI to "bn", UnicodeScript.GUJARATI to "gu", UnicodeScript.KANNADA to "kn", UnicodeScript.MALAYALAM to "ml",
            UnicodeScript.TAMIL to "ta", UnicodeScript.TELUGU to "te", UnicodeScript.GEORGIAN to "ka", UnicodeScript.ARMENIAN to "hy")
        private val COMMON_WORDS = mapOf(
            "nb" to setOf("meg", "deg", "seg", "av", "hva", "etter", "lenger", "gjennom", "natt", "noe", "uten", "hadde", "gått", "ble", "blir", "nå", "ikkje", "eg", "ein", "berre", "bare"),
            "da" to setOf("mig", "dig", "sig", "af", "hvad", "efter", "længere", "gennem", "nat", "noget", "uden", "havde", "gået", "blev", "bliver", "nu", "kun", "bare"),
            "sv" to setOf("och", "jag", "mig", "dig", "inte", "är", "för", "att", "av", "vad", "efter", "genom", "natt", "något", "utan", "hade", "gått", "blev", "nu", "bara", "på", "när"))
        private val NOT_LETTERS = Regex("[^\\p{L}]+")

        /** Singing without words: such a line is left as it is and says nothing about the language. */
        private val SOUND = Regex("l+a+h*|n+a+h*|d+a+|d+o+|b+a+|o+h*|u+h*|a+h*|e+h*|h+e+y+|h+a+h*|y+e+a+h*|y+a+h*|w+h*o+a*h*|h+u+h+|h*m+|a+y+|a+i+|e+y+|s*h+a+|" +
            "л+а+|н+а+|о+|у+|а+|э+й*|е+й+|а+й+|о+й+|х+е+й+|о+у+|й+е+а*|у+о+у*|м+")
        private val HEADER = Regex("\\s*\\[[^\\]]*]\\s*")

        /** Uses the published language identification model `lid.176` (CC BY-SA 3.0). */
        fun load(): SongLanguageDetector {
            val model = checkNotNull(SongLanguageDetector::class.java.getResourceAsStream("/translation/lid.176.ftz")) { "Language model is missing" }
            return SongLanguageDetector(FastTextClassifier(model.use { it.readBytes() })::predict)
        }

        /** The script most of the letters are in; null when there is nothing to translate: a header, sounds, no letters. */
        internal fun scriptOf(line: String): UnicodeScript? {
            if (HEADER.matches(line)) return null
            if (line.lowercase().split(NOT_LETTERS).all { it.isEmpty() || SOUND.matches(it) }) return null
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
