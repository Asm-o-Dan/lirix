package com.lirix.app.lrchub

/**
 * LRC rules of LRC Hub v1 (contract §5), the same as lrc-hub/src/validation.ts. Used before a
 * submission and on every entry a lookup returns: the server is not trusted (AGENTS 9).
 */
object LrcHubValidator {
    const val MAX_LRC_BYTES = 65_536
    const val MAX_LRC_LINES = 500
    const val MIN_TIMED_LINES = 5
    const val MAX_LINE_CHARS = 500
    const val MIN_DURATION_MS = 10_000L
    const val MAX_DURATION_MS = 3_600_000L
    const val DURATION_TOLERANCE_MS = 10_000L

    enum class Reason {
        FORBIDDEN_CHARACTER, TOO_LARGE, TOO_MANY_LINES, BAD_TIMESTAMP, MULTIPLE_TIMESTAMPS, UNTIMED_LINE,
        LINE_TOO_LONG, MARKUP, DECREASING_TIMESTAMPS, TOO_FEW_LINES, BEYOND_DURATION
    }

    sealed interface Check {
        /** [canonical]: only the timed lines, right-trimmed, joined with "\n". */
        data class Valid(val canonical: String, val timedLines: Int, val lastTimestampMs: Long) : Check
        data class Invalid(val reason: Reason, val line: Int) : Check
    }

    private val TIMED = Regex("^\\[(\\d{2}):(\\d{2})\\.(\\d{2,3})](.*)$")
    private val STARTS_WITH_TIMESTAMP = Regex("^\\[\\d")
    private val METADATA = Regex("^\\[[A-Za-z#][^\\]]*]$")
    private val MARKUP = Regex("<[^<>]*>")
    private val TRACK_FP = Regex("^[0-9a-f]{64}$")
    private val ENTRY_ID = Regex("^[0-9a-f]{32}$")

    fun isTrackFp(value: String): Boolean = TRACK_FP.matches(value)
    fun isEntryId(value: String): Boolean = ENTRY_ID.matches(value)

    /** 0 = unknown; otherwise 10 s .. 1 h. */
    fun isDurationMs(value: Long): Boolean = value == 0L || value in MIN_DURATION_MS..MAX_DURATION_MS

    /** The duration to send: the real one when the server accepts it, otherwise "unknown". */
    fun wireDuration(durationMs: Long): Long = durationMs.takeIf { it > 0 && isDurationMs(it) } ?: 0L

    fun isForbiddenCodePoint(cp: Int): Boolean = when {
        cp < 0x20 -> cp != 0x09 && cp != 0x0a && cp != 0x0d
        cp in 0x7f..0x9f -> true
        cp in 0xd800..0xdfff -> true
        cp in 0x202a..0x202e -> true
        cp in 0x2066..0x2069 -> true
        else -> cp == 0x061c || cp == 0x200b || cp == 0x200e || cp == 0x200f ||
            cp == 0x2028 || cp == 0x2029 || cp == 0xfeff || cp == 0xfffd
    }

    fun hasForbiddenCharacter(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isForbiddenCodePoint(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun isLineSpace(c: Char): Boolean {
        val code = c.code
        return code == 0x20 || code == 0x09 || code == 0xa0 || code == 0x1680 ||
            code in 0x2000..0x200a || code == 0x202f || code == 0x205f || code == 0x3000
    }

    internal fun trimLineEnd(line: String): String {
        var end = line.length
        while (end > 0 && isLineSpace(line[end - 1])) end--
        return line.substring(0, end)
    }

    private fun hasVisibleText(text: String): Boolean = text.any { !isLineSpace(it) }

    /**
     * Checks [text]; with [durationMs] > 0 the last line may start at most 10 s after the song
     * ends (a longer LRC belongs to another recording, AGENTS 7.4).
     */
    fun validate(text: String, durationMs: Long = 0L): Check {
        if (hasForbiddenCharacter(text)) return Check.Invalid(Reason.FORBIDDEN_CHARACTER, 0)
        if (text.toByteArray(Charsets.UTF_8).size > MAX_LRC_BYTES) return Check.Invalid(Reason.TOO_LARGE, 0)
        val canonical = ArrayList<String>()
        var nonEmpty = 0
        var withText = 0
        var last = -1L
        text.split("\r\n", "\r", "\n").forEachIndexed { index, rawLine ->
            val line = trimLineEnd(rawLine)
            val number = index + 1
            if (line.isEmpty()) return@forEachIndexed
            if (++nonEmpty > MAX_LRC_LINES) return Check.Invalid(Reason.TOO_MANY_LINES, number)
            val match = TIMED.find(line)
            if (match == null) {
                if (STARTS_WITH_TIMESTAMP.containsMatchIn(line)) return Check.Invalid(Reason.BAD_TIMESTAMP, number)
                if (METADATA.matches(line)) return@forEachIndexed
                return Check.Invalid(Reason.UNTIMED_LINE, number)
            }
            val (mm, ss, fraction, body) = match.destructured
            val seconds = ss.toLong()
            if (seconds >= 60) return Check.Invalid(Reason.BAD_TIMESTAMP, number)
            val millis = mm.toLong() * 60_000 + seconds * 1_000 + if (fraction.length == 2) fraction.toLong() * 10 else fraction.toLong()
            if (STARTS_WITH_TIMESTAMP.containsMatchIn(body)) return Check.Invalid(Reason.MULTIPLE_TIMESTAMPS, number)
            if (body.length > MAX_LINE_CHARS) return Check.Invalid(Reason.LINE_TOO_LONG, number)
            if (MARKUP.containsMatchIn(body)) return Check.Invalid(Reason.MARKUP, number)
            if (millis < last) return Check.Invalid(Reason.DECREASING_TIMESTAMPS, number)
            last = millis
            if (hasVisibleText(body)) withText++
            canonical += line
        }
        if (withText < MIN_TIMED_LINES) return Check.Invalid(Reason.TOO_FEW_LINES, 0)
        if (durationMs > 0 && last > durationMs + DURATION_TOLERANCE_MS) return Check.Invalid(Reason.BEYOND_DURATION, 0)
        return Check.Valid(canonical.joinToString("\n"), canonical.size, last)
    }

    /** The words of a synced text: tags removed, lines trimmed, blank lines dropped (like LRCLIB). */
    fun syncedToPlain(lrc: String): String = lrc.split("\r\n", "\r", "\n")
        .mapNotNull { line -> TIMED.find(trimLineEnd(line))?.groupValues?.get(4) }
        .map { it.trim { c -> isLineSpace(c) } }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}
