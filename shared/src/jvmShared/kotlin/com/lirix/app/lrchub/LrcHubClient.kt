package com.lirix.app.lrchub

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Client of LRC Hub v1 (contract .sdd/contracts/lrc_hub_api_v1.md).
 *
 * - Every call checks [LrcHubUrlPolicy] first; an invalid address sends nothing.
 * - A lookup sends only the SHA-256 track fingerprint and the duration, never a title or artist.
 * - Every LRC a lookup returns passes [LrcHubValidator] again; failing entries are dropped.
 * - Writes are signed with the device key from [identity], asked for only when a write is made.
 */
class LrcHubClient(
    baseUrl: String,
    private val transport: LrcHubTransport,
    private val identity: (() -> LrcHubIdentity)? = null,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val nonces: () -> String = { LrcHubCrypto.newNonce() }
) {
    /** `https://host`, or null when the configured address is not allowed. */
    val origin: String? = LrcHubUrlPolicy.normalize(baseUrl)

    suspend fun health(): LrcHubResult<LrcHubHealth> {
        val root = origin ?: return notConfigured()
        return when (val r = send(LrcHubHttpRequest("GET", "$root$HEALTH_PATH", JSON_HEADERS))) {
            is LrcHubResult.Failed -> r
            is LrcHubResult.Ok -> {
                val o = r.value
                val service = o.string("service")
                val version = o.long("version")
                if (o.bool("ok") != true || service != SERVICE || version == null) LrcHubResult.Failed(LrcHubError.BadResponse("not an LRC hub"))
                else LrcHubResult.Ok(LrcHubHealth(service, version.toInt()))
            }
        }
    }

    /** Validated entries for this track, best first. [durationMs] is the playing recording's length, 0 if unknown. */
    suspend fun lookup(artist: String, title: String, durationMs: Long, limit: Int = DEFAULT_LIMIT): LrcHubResult<List<LrcHubEntry>> {
        val root = origin ?: return notConfigured()
        if (!LrcHubFingerprint.canIdentify(artist, title)) return LrcHubResult.Failed(LrcHubError.InvalidTrack)
        val fp = LrcHubFingerprint.computeTrackFingerprint(artist, title)
        val duration = LrcHubValidator.wireDuration(durationMs)
        val url = "$root$LRC_PATH?fp=$fp&durationMs=$duration&limit=${limit.coerceIn(1, MAX_LIMIT)}"
        return when (val r = send(LrcHubHttpRequest("GET", url, JSON_HEADERS))) {
            is LrcHubResult.Failed -> r
            is LrcHubResult.Ok -> {
                val entries = r.value["entries"] as? JsonArray ?: return LrcHubResult.Failed(LrcHubError.BadResponse("entries"))
                LrcHubResult.Ok(entries.mapNotNull { (it as? JsonObject)?.let { o -> entryOrNull(o, fp, duration) } })
            }
        }
    }

    suspend fun submit(artist: String, title: String, durationMs: Long, lrcText: String): LrcHubResult<LrcHubSubmitResult> {
        val root = origin ?: return notConfigured()
        if (!LrcHubFingerprint.canIdentify(artist, title)) return LrcHubResult.Failed(LrcHubError.InvalidTrack)
        val duration = LrcHubValidator.wireDuration(durationMs)
        val canonical = when (val check = LrcHubValidator.validate(lrcText, duration)) {
            is LrcHubValidator.Check.Invalid -> return LrcHubResult.Failed(LrcHubError.InvalidLrc(check.reason.name))
            is LrcHubValidator.Check.Valid -> check.canonical
        }
        val body = buildJsonObject {
            put("trackFp", LrcHubFingerprint.computeTrackFingerprint(artist, title))
            put("durationMs", duration)
            put("lrcText", canonical)
        }
        return when (val r = signed(root, LRC_PATH, body)) {
            is LrcHubResult.Failed -> r
            is LrcHubResult.Ok -> {
                val o = r.value
                val id = o.string("id")?.takeIf(LrcHubValidator::isEntryId) ?: return bad("id")
                LrcHubResult.Ok(LrcHubSubmitResult(id, o.bool("duplicate") == true, o.long("lineCount")?.toInt() ?: 0))
            }
        }
    }

    suspend fun vote(entryId: String, like: Boolean): LrcHubResult<LrcHubVoteResult> {
        val root = origin ?: return notConfigured()
        if (!LrcHubValidator.isEntryId(entryId)) return LrcHubResult.Failed(LrcHubError.NotFound)
        val body = buildJsonObject { put("vote", if (like) 1 else 0) }
        return when (val r = signed(root, "$LRC_PATH/$entryId/vote", body)) {
            is LrcHubResult.Failed -> r
            is LrcHubResult.Ok -> {
                val o = r.value
                if (o.string("id") != entryId) return bad("id")
                LrcHubResult.Ok(LrcHubVoteResult(entryId, o.bool("liked") ?: like, o.int("likes"), o.int("reports"), o.double("score")))
            }
        }
    }

    suspend fun report(entryId: String, reason: LrcHubReportReason): LrcHubResult<LrcHubReportResult> {
        val root = origin ?: return notConfigured()
        if (!LrcHubValidator.isEntryId(entryId)) return LrcHubResult.Failed(LrcHubError.NotFound)
        val body = buildJsonObject { put("reason", reason.name) }
        return when (val r = signed(root, "$LRC_PATH/$entryId/report", body)) {
            is LrcHubResult.Failed -> r
            is LrcHubResult.Ok -> {
                val o = r.value
                if (o.string("id") != entryId) return bad("id")
                LrcHubResult.Ok(LrcHubReportResult(entryId, o.bool("alreadyReported") == true, o.string("status") == "hidden",
                    o.int("likes"), o.int("reports")))
            }
        }
    }

    private suspend fun signed(root: String, path: String, body: JsonObject): LrcHubResult<JsonObject> {
        val key = runCatching { identity?.invoke() }.getOrNull() ?: return notConfigured()
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val headers = JSON_HEADERS + ("Content-Type" to "application/json; charset=utf-8") +
            LrcHubCrypto.signRequest(key, "POST", path, bytes, clockMs() / 1000, nonces())
        return send(LrcHubHttpRequest("POST", "$root$path", headers, bytes))
    }

    private suspend fun send(request: LrcHubHttpRequest): LrcHubResult<JsonObject> =
        when (val response = transport.execute(request)) {
            LrcHubHttpResponse.Unreachable -> LrcHubResult.Failed(LrcHubError.Network)
            LrcHubHttpResponse.TooLarge -> LrcHubResult.Failed(LrcHubError.TooLarge)
            is LrcHubHttpResponse.Received -> {
                val parsed = if (response.body.size > MAX_RESPONSE_BYTES) null
                    else runCatching { json.parseToJsonElement(String(response.body, Charsets.UTF_8)) as? JsonObject }.getOrNull()
                when {
                    response.body.size > MAX_RESPONSE_BYTES -> LrcHubResult.Failed(LrcHubError.TooLarge)
                    response.code in 200..299 -> parsed?.let { LrcHubResult.Ok(it) } ?: bad("not a JSON object")
                    else -> LrcHubResult.Failed(errorOf(response.code, parsed, response.retryAfterSeconds))
                }
            }
        }

    private fun errorOf(code: Int, body: JsonObject?, retryAfter: Long?): LrcHubError {
        val error = body?.string("error")
        return when {
            code == 401 -> LrcHubError.Unauthorized
            code == 403 && error == "self_vote" -> LrcHubError.SelfVote
            code == 403 -> LrcHubError.Blocked
            code == 404 -> LrcHubError.NotFound
            code == 409 -> LrcHubError.Removed
            code == 413 -> LrcHubError.TooLarge
            code == 429 -> LrcHubError.RateLimited(retryAfter ?: body?.long("retryAfterSec"))
            code == 400 && error == "invalid_lrc" -> LrcHubError.InvalidLrc(body?.string("reason") ?: "UNKNOWN")
            else -> LrcHubError.Http(code, error)
        }
    }

    /** The server is not trusted: id, fingerprint and the LRC itself are checked again. */
    private fun entryOrNull(o: JsonObject, fp: String, trackDurationMs: Long): LrcHubEntry? {
        val id = o.string("id")?.takeIf(LrcHubValidator::isEntryId) ?: return null
        if (o.string("trackFp") != fp) return null
        val entryDuration = o.long("durationMs")?.takeIf(LrcHubValidator::isDurationMs) ?: return null
        val text = o.string("lrcText") ?: return null
        // Against the entry's own length, then against the recording that is actually playing.
        val check = LrcHubValidator.validate(text, entryDuration) as? LrcHubValidator.Check.Valid ?: return null
        if (trackDurationMs > 0 && check.lastTimestampMs > trackDurationMs + LrcHubValidator.DURATION_TOLERANCE_MS) return null
        val author = o.string("author")?.takeIf { AUTHOR.matches(it) } ?: return null
        return LrcHubEntry(id, fp, entryDuration, check.canonical, check.timedLines, author,
            o.long("createdAt") ?: 0L, o.int("likes"), o.int("reports"), o.double("score"))
    }

    private fun notConfigured() = LrcHubResult.Failed(LrcHubError.NotConfigured)
    private fun bad(reason: String) = LrcHubResult.Failed(LrcHubError.BadResponse(reason))

    companion object {
        const val SERVICE = "lirix-lrc-hub"
        const val HEALTH_PATH = "/v1/health"
        const val LRC_PATH = "/v1/lrc"
        const val DEFAULT_LIMIT = 5
        const val MAX_LIMIT = 10
        const val TIMEOUT_MS = 10_000L
        const val MAX_RESPONSE_BYTES = 128 * 1024
        private val AUTHOR = Regex("^[0-9a-f]{8}$")
        private val JSON_HEADERS = mapOf("Accept" to "application/json")
        private val json = Json { ignoreUnknownKeys = true; isLenient = false }

        private fun JsonObject.primitive(key: String) = this[key] as? JsonPrimitive
        private fun JsonObject.string(key: String): String? = primitive(key)?.takeIf { it.isString }?.content
        private fun JsonObject.long(key: String): Long? = primitive(key)?.takeIf { !it.isString }?.longOrNull
        private fun JsonObject.int(key: String): Int = long(key)?.takeIf { it in 0..Int.MAX_VALUE }?.toInt() ?: 0
        private fun JsonObject.bool(key: String): Boolean? = primitive(key)?.takeIf { !it.isString }?.booleanOrNull
        private fun JsonObject.double(key: String): Double = primitive(key)?.takeIf { !it.isString }?.doubleOrNull ?: 0.0
    }
}
