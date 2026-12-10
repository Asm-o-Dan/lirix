package com.lirix.app.diagnostics

import java.net.URI

/**
 * Privacy redactor for local diagnostic reports (ROADMAP B7 / AGENTS §9).
 * Strips song lyrics, LRC lines, track titles/artists, URL query strings/credentials,
 * secrets/tokens/API keys, email addresses, and local user filesystem paths.
 */
object DiagnosticRedactor {
    const val DEFAULT_MAX_MESSAGE_LENGTH = 240
    const val MAX_STACK_FRAMES = 6

    private val LRC_LINE = Regex("""\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\][^\r\n]*""")
    private val URL_REGEX = Regex("""https?://[^\s"'<>)\]]+""", RegexOption.IGNORE_CASE)
    private val LABELED_CONTENT = Regex(
        """(?i)\b(title|artist|album|track|trackKey|track_key|query|lyrics|plainLyrics|syncedLyrics|chords|userNotes|notes|song)\s*([=:])\s*('[^']*'|"[^"]*"|[^\s,;)\]]+)"""
    )
    private val LYRICS_ACTION_TAIL = Regex(
        """(?i)\b(fetching lyrics for|lyrics for|chords for|translation for|metadata for|lookup for|searching for|match found using|chords verified for|chords rejected:[^(\r\n]*song|search hit with query|track changed:?)\s+[^\r\n]+"""
    )
    private val QUOTED_AFTER_PREP = Regex(
        """(?i)\b(for|using|query|song|track|title|artist)\s+(['"])[^'"]*\2(?:\s*[-—–]\s*(['"])[^'"]*\3)?"""
    )
    private val GUILLEMETS = Regex("""«[^»]{1,160}»""")
    private val LABELED_SECRET = Regex(
        """(?i)\b(authorization|bearer|token|api[_-]?key|secret|password|passwd|cookie|x-lirix-sig|x-api-key)\s*([=:])\s*[^\s,;)\]]+"""
    )
    private val BEARER_TOKEN = Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-+/=]{8,}""")
    private val GITHUB_TOKEN = Regex("""\bgh[pousr]_[A-Za-zA-Z0-9_]{16,}\b""")
    private val LONG_HEX_SECRET = Regex("""\b[0-9a-fA-F]{32,}\b""")
    private val WINDOWS_USER_PATH = Regex("""(?i)[A-Z]:\\Users\\[^\\\s"'<>]+(?:\\[^\s"'<>]*)?""")
    private val UNIX_HOME_PATH = Regex("""/(?:Users|home)/[^/\s"'<>]+(?:/[^\s"'<>]*)?""")
    private val ANDROID_STORAGE_PATH = Regex("""/(?:storage/emulated/\d+|data/(?:user/\d+|data))/[^\s"'<>]*""")
    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

    fun redactTag(tag: String): String =
        tag.trim().replace(Regex("""[^A-Za-z0-9._:/-]"""), "_").take(40).ifBlank { "Lirix" }

    fun redact(raw: String, maxLength: Int = DEFAULT_MAX_MESSAGE_LENGTH): String {
        if (raw.isBlank()) return ""
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val nonBlankLines = lines.filter { it.isNotBlank() }
        val multiline = nonBlankLines.size > 1
        var text = nonBlankLines.firstOrNull().orEmpty().trim()

        // 1. Strip LRC timed lines immediately
        if (LRC_LINE.containsMatchIn(text)) {
            text = LRC_LINE.replace(text, "[redacted-lrc]")
        }

        // 2. Sanitize URLs: keep scheme + host + bounded path only; drop userinfo, query, fragment
        text = URL_REGEX.replace(text) { match -> sanitizeUrl(match.value) }

        // 3. Mask secrets/tokens/credentials
        text = GITHUB_TOKEN.replace(text, "[redacted-token]")
        text = BEARER_TOKEN.replace(text, "Bearer [redacted]")
        text = LABELED_SECRET.replace(text) { m -> "${m.groupValues[1]}${m.groupValues[2]}[redacted]" }
        text = LONG_HEX_SECRET.replace(text, "[redacted-hex]")

        // 4. Mask track titles, artists, queries, lyrics fields
        text = LABELED_CONTENT.replace(text) { m -> "${m.groupValues[1]}${m.groupValues[2]}[redacted]" }
        text = LYRICS_ACTION_TAIL.replace(text) { m -> "${m.groupValues[1]} [redacted]" }
        text = QUOTED_AFTER_PREP.replace(text) { m -> "${m.groupValues[1]} [redacted]" }
        text = GUILLEMETS.replace(text, "[redacted]")

        // 5. Mask local filesystem paths and emails
        text = WINDOWS_USER_PATH.replace(text, "<USER_DIR>")
        text = UNIX_HOME_PATH.replace(text, "<USER_DIR>")
        text = ANDROID_STORAGE_PATH.replace(text, "<APP_STORAGE>")
        text = EMAIL_REGEX.replace(text, "[redacted-email]")

        text = text.replace(Regex("""\s+"""), " ").trim()
        if (multiline) {
            text = "$text [redacted-multiline]"
        }
        return if (text.length > maxLength) text.take(maxLength - 1) + "…" else text
    }

    /** Formats throwable type and a bounded, redacted stack summary (preferring `com.lirix.*` frames). */
    fun summarizeThrowable(throwable: Throwable): Pair<String, String?> {
        val type = throwable::class.java.name
        val msg = throwable.message?.takeIf { it.isNotBlank() }?.let { redact(it, 160) }
        val header = if (msg.isNullOrBlank()) type else "$type: $msg"
        val frames = throwable.stackTrace.orEmpty()
        if (frames.isEmpty()) return header to null
        val appFrames = frames.filter { it.className.startsWith("com.lirix.") }.take(MAX_STACK_FRAMES)
        val selected = if (appFrames.isNotEmpty()) {
            val top = frames.first()
            if (top == appFrames.first()) appFrames else (listOf(top) + appFrames).take(MAX_STACK_FRAMES)
        } else {
            frames.take(3)
        }
        val stack = selected.joinToString(" <- ") { frame ->
            val file = frame.fileName?.substringAfterLast('/')?.substringAfterLast('\\') ?: "Unknown"
            "${frame.className.substringAfterLast('.')}.${frame.methodName}($file:${frame.lineNumber})"
        }
        return header to stack
    }

    internal fun sanitizeUrl(rawUrl: String): String {
        val cleaned = rawUrl.trimEnd('.', ',', ';', ')', ']')
        val uri = runCatching { URI(cleaned) }.getOrNull() ?: return "[redacted-url]"
        val scheme = uri.scheme?.lowercase() ?: return "[redacted-url]"
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return "[redacted-url]"
        val port = if (uri.port != -1 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
        val path = uri.rawPath.orEmpty().take(48)
        val suffix = if (!uri.rawQuery.isNullOrEmpty() || !uri.rawFragment.isNullOrEmpty()) "?[redacted]" else ""
        val userPrefix = if (uri.rawUserInfo != null) "[redacted]@" else ""
        return "$scheme://$userPrefix$host$port$path$suffix"
    }
}
