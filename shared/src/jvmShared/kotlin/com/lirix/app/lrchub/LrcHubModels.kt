package com.lirix.app.lrchub

import java.net.IDN
import java.net.URI
import java.util.Locale

/**
 * Models of the LRC Hub v1 client. Spec: .sdd/specs/lyrics-engine/lrc_hub_v1.md,
 * wire contract: .sdd/contracts/lrc_hub_api_v1.md.
 */

/** One community LRC, already checked by [LrcHubValidator]; [lrcText] is its canonical form. */
data class LrcHubEntry(
    val id: String,
    val trackFp: String,
    val durationMs: Long,
    val lrcText: String,
    val lineCount: Int,
    /** First 8 hex characters of the author's anonymous key id. */
    val author: String,
    val createdAt: Long,
    val likes: Int,
    val reports: Int,
    val score: Double
)

data class LrcHubSubmitResult(val id: String, val duplicate: Boolean, val lineCount: Int)

data class LrcHubVoteResult(val id: String, val liked: Boolean, val likes: Int, val reports: Int, val score: Double)

data class LrcHubReportResult(val id: String, val alreadyReported: Boolean, val hidden: Boolean, val likes: Int, val reports: Int)

enum class LrcHubReportReason { WRONG_TRACK, BAD_TIMING, SPAM, OFFENSIVE }

data class LrcHubHealth(val service: String, val version: Int)

sealed interface LrcHubError {
    /** The hub is off, has no valid https address, or there is no device key for a signed call. */
    data object NotConfigured : LrcHubError
    /** No answer at all: offline, timeout, DNS. */
    data object Network : LrcHubError
    data object TooLarge : LrcHubError
    data object Unauthorized : LrcHubError
    /** This device key is blocked by moderation (HTTP 403 `blocked`). */
    data object Blocked : LrcHubError
    data object SelfVote : LrcHubError
    data object NotFound : LrcHubError
    /** The same LRC was hidden by moderation earlier (HTTP 409). */
    data object Removed : LrcHubError
    data class RateLimited(val retryAfterSeconds: Long?) : LrcHubError
    /** Rejected locally before sending, or by the server; [reason] is a [LrcHubValidator.Reason] name. */
    data class InvalidLrc(val reason: String) : LrcHubError
    /** Title or artist normalise to nothing: no fingerprint can be made. */
    data object InvalidTrack : LrcHubError
    data class Http(val code: Int, val error: String?) : LrcHubError
    data class BadResponse(val reason: String) : LrcHubError
}

sealed interface LrcHubResult<out T> {
    data class Ok<T>(val value: T) : LrcHubResult<T>
    data class Failed(val error: LrcHubError) : LrcHubResult<Nothing>
}

class LrcHubHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val body: ByteArray? = null
)

sealed interface LrcHubHttpResponse {
    class Received(val code: Int, val body: ByteArray, val retryAfterSeconds: Long? = null) : LrcHubHttpResponse
    /** The transport stopped reading after [LrcHubClient.MAX_RESPONSE_BYTES]. */
    data object TooLarge : LrcHubHttpResponse
    data object Unreachable : LrcHubHttpResponse
}

/**
 * The network under [LrcHubClient]. Implementations use https only, follow no redirects, stop
 * reading at [LrcHubClient.MAX_RESPONSE_BYTES] and give up after [LrcHubClient.TIMEOUT_MS].
 */
fun interface LrcHubTransport {
    suspend fun execute(request: LrcHubHttpRequest): LrcHubHttpResponse
}

/**
 * Which server addresses the user may enter (threat "SSRF" of the spec): https only, no user
 * info, port 443, a public host name (no IP literal, no localhost / .local / single label), no
 * path, query or fragment. The result is the bare origin `https://host`.
 */
object LrcHubUrlPolicy {
    enum class Violation { EMPTY, NOT_HTTPS, BAD_URL, CREDENTIALS, PORT, IP_OR_LOCAL, PATH }

    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val HOST = Regex("^(?=.{1,253}$)[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")
    private val LOCAL_SUFFIXES = listOf(".local", ".localhost", ".internal", ".lan", ".home", ".arpa", ".onion", ".test", ".invalid")

    fun normalize(raw: String): String? = when (val r = check(raw)) {
        is Checked.Ok -> r.origin
        is Checked.Bad -> null
    }

    fun violation(raw: String): Violation? = (check(raw) as? Checked.Bad)?.violation

    private sealed interface Checked {
        data class Ok(val origin: String) : Checked
        data class Bad(val violation: Violation) : Checked
    }

    private fun check(raw: String): Checked {
        val text = raw.trim()
        if (text.isEmpty()) return Checked.Bad(Violation.EMPTY)
        if (!text.lowercase(Locale.ROOT).startsWith("https://")) return Checked.Bad(Violation.NOT_HTTPS)
        if (text.any { it.isWhitespace() || Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() }) {
            return Checked.Bad(Violation.BAD_URL)
        }
        val rest = text.substring(8)
        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        if (authority.contains('@')) return Checked.Bad(Violation.CREDENTIALS)
        val tail = rest.substring(authority.length)
        if (tail.isNotEmpty() && tail != "/") return Checked.Bad(Violation.PATH)
        if (authority.startsWith('[')) return Checked.Bad(Violation.IP_OR_LOCAL)
        val hostPart = authority.substringBeforeLast(':', authority)
        val portPart = if (authority.contains(':')) authority.substringAfterLast(':') else null
        if (portPart != null && portPart != "443") return Checked.Bad(Violation.PORT)
        val host = runCatching { IDN.toASCII(hostPart.lowercase(Locale.ROOT).trimEnd('.'), IDN.USE_STD3_ASCII_RULES) }.getOrNull()
            ?: return Checked.Bad(Violation.BAD_URL)
        if (host == "localhost" || IPV4.matches(host) || !host.contains('.') || LOCAL_SUFFIXES.any { host.endsWith(it) }) {
            return Checked.Bad(Violation.IP_OR_LOCAL)
        }
        if (!HOST.matches(host)) return Checked.Bad(Violation.BAD_URL)
        // A last parse with the JDK, so nothing the checks above missed reaches the transport.
        val uri = runCatching { URI("https://$host") }.getOrNull() ?: return Checked.Bad(Violation.BAD_URL)
        if (uri.host != host || uri.rawUserInfo != null) return Checked.Bad(Violation.BAD_URL)
        return Checked.Ok("https://$host")
    }
}
