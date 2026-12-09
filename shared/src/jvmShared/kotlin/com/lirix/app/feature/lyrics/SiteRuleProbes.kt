package com.lirix.app.feature.lyrics

import com.lirix.app.analytics.WrappedStatsEngine
import com.lirix.app.feature.blacklist.BlacklistMatcher
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.blacklist.BlacklistRuleEntity
import java.util.Locale

/** A library track used to verify that a site rule genuinely resolves songs rather than page chrome. */
data class SiteRuleProbe(val track: TrackEntity, val knownText: String?)

enum class SiteProbeVerdict { PASSED, FAILED, INCONCLUSIVE }

/**
 * Shared probe selection and verdict logic for site-rule verification (Android + Desktop).
 * Mirrors `TeachAutoRule` probe checks without Android-only dependencies.
 */
object SiteRuleProbes {
    const val MAX_PROBES = 3
    const val PROBE_MIN_LINES = 8
    const val PROBE_MAX_OVERLAP = 0.5
    const val SAME_SONG_RATIO = 0.7

    private val VERSION_NOTE = Regex("""\s*[(\[][^)\]]*[)\]]""")

    fun sameSong(bound: String, extracted: String): Boolean = similarity(bound, extracted) >= SAME_SONG_RATIO

    /** Share of words two texts have in common, relative to the longer one (0..1). */
    fun similarity(first: String, second: String): Double {
        val a = words(first)
        val b = words(second)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val left = b.groupingBy { it }.eachCount().toMutableMap()
        var common = 0
        for (word in a) {
            val n = left[word] ?: 0
            if (n > 0) {
                common++
                left[word] = n - 1
            }
        }
        return common.toDouble() / maxOf(a.size, b.size)
    }

    /**
     * Share of the shorter text's word triples that also occur in the other text (0..1).
     * Repeated page chrome scores near 1; distinct songs score near 0.
     */
    fun blockOverlap(first: String, second: String): Double {
        fun triples(text: String) = words(text).windowed(3).map { it.joinToString(" ") }.toSet()
        val a = triples(first)
        val b = triples(second)
        if (a.isEmpty() || b.isEmpty()) return similarity(first, second)
        return a.count { it in b }.toDouble() / minOf(a.size, b.size)
    }

    fun baseTitle(title: String): String =
        title.replace(VERSION_NOTE, " ").substringBefore(" - ").lowercase(Locale.ROOT).replace('ё', 'е')
            .split(Regex("""[^\p{L}\p{Nd}]+""")).filter { it.isNotBlank() }.joinToString(" ")

    fun isMostlyCyrillic(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        return letters.count { it in 'Ѐ'..'ӿ' } * 2 > letters.length
    }

    /**
     * Picks up to [MAX_PROBES] eligible, non-blacklisted tracks from [library].
     * Tracks with known lyrics come first, then tracks matching the rule's script.
     */
    fun pickProbes(
        target: TrackEntity?,
        boundText: String,
        library: List<TrackEntity>,
        cyrillic: Boolean = isMostlyCyrillic(boundText),
        blacklist: List<BlacklistRuleEntity> = emptyList(),
        isKnownMusicPlayer: (String) -> Boolean = { true }
    ): List<SiteRuleProbe> {
        fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)
        val targetTitle = target?.let { baseTitle(it.title) }
        return library.asSequence()
            .filter { target == null || (it.trackKey != target.trackKey && !(same(it.title, target.title) && same(it.artist, target.artist))) }
            .filter { targetTitle == null || baseTitle(it.title) != targetTitle }
            .filter { !WrappedStatsEngine.isUnknownArtist(it.artist) && it.title.isNotBlank() }
            .filter { AutomaticLookupEligibility.isEligible(it.title, it.artist) }
            .filter { !BlacklistMatcher.isBlacklisted(it.title, it.artist, it.sourcePackage, blacklist) }
            .filter { knownWords(it) != null || isKnownMusicPlayer(it.sourcePackage) }
            .distinctBy { it.title.trim().lowercase(Locale.ROOT) + "|" + it.artist.trim().lowercase(Locale.ROOT) }
            .map { SiteRuleProbe(it, knownWords(it)) }
            .toList()
            .sortedWith(compareBy<SiteRuleProbe>({ it.knownText == null }, { isMostlyCyrillic(it.knownText ?: (it.track.artist + " " + it.track.title)) != cyrillic }))
            .take(MAX_PROBES)
    }

    /**
     * Judges a site rule's answer for a probe song. Known-lyrics songs must match their words;
     * unknown songs must produce at least [PROBE_MIN_LINES] non-blank lines.
     */
    fun judgeProbe(mode: String, taughtText: String, probe: SiteRuleProbe, outcome: RuleOutcome): SiteProbeVerdict {
        if (outcome !is RuleOutcome.Success) {
            return if (outcome is RuleOutcome.SelectorNotMatched || outcome is RuleOutcome.EmptyContent) SiteProbeVerdict.FAILED
            else SiteProbeVerdict.INCONCLUSIVE
        }
        val text = comparable(mode, outcome.text)
        if (taughtText.isNotBlank() && blockOverlap(comparable(mode, taughtText), text) > PROBE_MAX_OVERLAP) {
            return SiteProbeVerdict.FAILED
        }
        val known = probe.knownText
        if (known != null && !mode.equals("CHORDS", ignoreCase = true) && !mode.equals("TRANSLATION", ignoreCase = true)) {
            return if (sameSong(known, text)) SiteProbeVerdict.PASSED else SiteProbeVerdict.FAILED
        }
        return if (text.lines().count { it.isNotBlank() } >= PROBE_MIN_LINES) SiteProbeVerdict.PASSED else SiteProbeVerdict.FAILED
    }

    private fun knownWords(track: TrackEntity): String? =
        track.plainLyrics?.takeIf { it.isNotBlank() }
            ?: track.syncedLyrics?.takeIf { it.isNotBlank() }?.let { SiteRuleEngine.syncedToPlain(it) }?.takeIf { it.isNotBlank() }

    private fun comparable(mode: String, raw: String): String =
        if (mode.equals("SYNCED", ignoreCase = true)) SiteRuleEngine.syncedToPlain(raw) else raw

    private fun words(text: String): List<String> =
        text.lowercase(Locale.ROOT).replace('ё', 'е').split(Regex("""[^\p{L}\p{Nd}#]+""")).filter { it.isNotBlank() }
}
