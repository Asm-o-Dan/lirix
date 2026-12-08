package com.lirix.app.lrchub

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/**
 * The anonymous track identity sent to LRC Hub instead of a title and artist (contract §6).
 * Must match lrc-hub/src/validation.ts bit for bit; both sides are tested against
 * lrc-hub/test/golden/lrc_hub_golden_v1.json. Only portable regex features are used:
 * explicit lookarounds instead of `\b`, explicit space sets instead of `\s`.
 */
object LrcHubFingerprint {
    private const val NOISE_WORDS =
        "remaster(?:ed)?|deluxe|bonus|explicit|radio edit|single version|album version|mono|stereo|feat|ft|featuring|official|lyric video|lyrics|hd|hq"
    private val SPACES = Regex("[\u0000-\u001f\u007f-\u009f\u00a0\u1680\u2000-\u200b\u2028\u2029\u202f\u205f\u3000\ufeff]")
    private val BRACKET_NOISE = Regex(
        "[(\\[][^()\\[\\]]*(?<![\\p{L}\\p{N}])(?:$NOISE_WORDS)(?![\\p{L}\\p{N}])[^()\\[\\]]*[)\\]]"
    )
    private val DASH_NOISE = Regex(
        " [-–—] +(?:(?:\\d{4} +)?(?:digital(?:ly)? +)?remaster(?:ed)?(?: +\\d{4})?(?: +(?:version|edition))?" +
            "|(?:single|album|radio) +(?:version|edit)|mono|stereo|bonus track|explicit|deluxe(?: +(?:edition|version))?) *$"
    )
    private val FEAT_TAIL = Regex(" (?:feat\\.?|ft\\.|featuring)(?![\\p{L}\\p{N}]).*$")
    private val APOSTROPHES = Regex("['‘’`ʼ]")
    private val NON_WORD = Regex("[^\\p{L}\\p{N}\\p{M}]+")
    private val MULTI_SPACE = Regex(" +")

    /**
     * NFKC, lower case, ё→е, final sigma→σ, invisible/space characters→space, edition tags in
     * brackets removed, a trailing " - Remastered …" removed, " feat./ft./featuring …" removed,
     * apostrophes removed, everything but letters, digits and marks → space, spaces collapsed.
     * Meaningful versions (Live, Acoustic, Remix) stay part of the identity.
     */
    fun normalizeTrackField(raw: String): String {
        var s = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        s = s.replace('ё', 'е').replace('ς', 'σ')
        s = s.replace(SPACES, " ").replace(MULTI_SPACE, " ")
        s = s.replace(BRACKET_NOISE, " ")
        s = s.replace(DASH_NOISE, "")
        s = s.replace(FEAT_TAIL, "")
        s = s.replace(APOSTROPHES, "")
        s = s.replace(NON_WORD, " ")
        return s.replace(MULTI_SPACE, " ").trim()
    }

    /** SHA-256 hex of `normArtist + "\u0000" + normTitle` in UTF-8. */
    fun computeTrackFingerprint(artist: String, title: String): String =
        sha256Hex((normalizeTrackField(artist) + "\u0000" + normalizeTrackField(title)).toByteArray(Charsets.UTF_8))

    /** True when both fields keep some letters or digits; otherwise the track cannot be identified. */
    fun canIdentify(artist: String, title: String): Boolean =
        normalizeTrackField(artist).isNotEmpty() && normalizeTrackField(title).isNotEmpty()

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
