package com.lirix.app.lrchub

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The transport is the only fake: URL policy, privacy of lookups, signatures and validation run for real. */
class LrcHubClientTest {
    private val requests = mutableListOf<LrcHubHttpRequest>()
    private var reply: (LrcHubHttpRequest) -> LrcHubHttpResponse = { LrcHubHttpResponse.Unreachable }
    private val transport = LrcHubTransport { request -> requests += request; reply(request) }
    private val identity = LrcHubCrypto.generateIdentity()
    private val now = 1_765_180_800_000L

    private fun client(url: String = "https://lrc.example.org", key: LrcHubIdentity? = identity) =
        LrcHubClient(url, transport, key?.let { k -> { k } }, clockMs = { now }, nonces = { "fixednonce0123456789" })

    private fun ok(json: String, code: Int = 200) = LrcHubHttpResponse.Received(code, json.toByteArray())

    private fun lrc(tag: String, lines: Int = 6) = (0 until lines).joinToString("\n") { i -> "[00:%02d.00]%s %d".format(java.util.Locale.ROOT, 5 + i * 4, tag, i) }

    private fun entryJson(id: String, fp: String, text: String, durationMs: Long = 0, author: String = "0123abcd") =
        """{"id":"$id","trackFp":"$fp","durationMs":$durationMs,"lrcText":${Json.encodeToString(String.serializer(), text)},"lineCount":6,"author":"$author","createdAt":1,"likes":2,"reports":0,"score":0.5}"""

    @Test fun urlPolicyAcceptsOnlyPublicHttpsOrigins() {
        assertEquals("https://lrc.example.org", LrcHubUrlPolicy.normalize(" https://LRC.Example.org/ "))
        assertEquals("https://lrc.example.org", LrcHubUrlPolicy.normalize("https://lrc.example.org:443"))
        assertEquals("https://xn--80aswg.xn--p1ai", LrcHubUrlPolicy.normalize("https://сайт.рф"))
        val cases = mapOf(
            "" to LrcHubUrlPolicy.Violation.EMPTY,
            "http://lrc.example.org" to LrcHubUrlPolicy.Violation.NOT_HTTPS,
            "ftp://lrc.example.org" to LrcHubUrlPolicy.Violation.NOT_HTTPS,
            "https://user:pw@lrc.example.org" to LrcHubUrlPolicy.Violation.CREDENTIALS,
            "https://lrc.example.org@evil.example" to LrcHubUrlPolicy.Violation.CREDENTIALS,
            "https://lrc.example.org:8443" to LrcHubUrlPolicy.Violation.PORT,
            "https://127.0.0.1" to LrcHubUrlPolicy.Violation.IP_OR_LOCAL,
            "https://192.168.1.10" to LrcHubUrlPolicy.Violation.IP_OR_LOCAL,
            "https://[::1]" to LrcHubUrlPolicy.Violation.IP_OR_LOCAL,
            "https://localhost" to LrcHubUrlPolicy.Violation.IP_OR_LOCAL,
            "https://router.local" to LrcHubUrlPolicy.Violation.IP_OR_LOCAL,
            "https://intranet" to LrcHubUrlPolicy.Violation.IP_OR_LOCAL,
            "https://lrc.example.org/api" to LrcHubUrlPolicy.Violation.PATH,
            "https://lrc.example.org/?x=1" to LrcHubUrlPolicy.Violation.PATH,
            "https://lrc.example.org#frag" to LrcHubUrlPolicy.Violation.PATH,
            "https://lrc.exa mple.org" to LrcHubUrlPolicy.Violation.BAD_URL,
            "https://lrc.example.org\u202e" to LrcHubUrlPolicy.Violation.BAD_URL,
            "https://bad_host.example.org" to LrcHubUrlPolicy.Violation.BAD_URL
        )
        cases.forEach { (url, expected) ->
            assertEquals(expected, LrcHubUrlPolicy.violation(url), url)
            assertNull(LrcHubUrlPolicy.normalize(url), url)
        }
    }

    @Test fun nothingIsSentWithoutAValidAddressOrWithoutAKeyForWrites() = runBlocking<Unit> {
        for (url in listOf("", "http://lrc.example.org", "https://10.0.0.1")) {
            val c = client(url)
            assertEquals(LrcHubResult.Failed(LrcHubError.NotConfigured), c.health())
            assertEquals(LrcHubResult.Failed(LrcHubError.NotConfigured), c.lookup("Кино", "Звезда", 0))
            assertEquals(LrcHubResult.Failed(LrcHubError.NotConfigured), c.submit("Кино", "Звезда", 0, lrc("x")))
        }
        val keyless = client(key = null)
        assertEquals(LrcHubResult.Failed(LrcHubError.NotConfigured), keyless.vote("a".repeat(32), true))
        assertEquals(LrcHubResult.Failed(LrcHubError.NotConfigured), keyless.report("a".repeat(32), LrcHubReportReason.SPAM))
        assertTrue(requests.isEmpty())
    }

    @Test fun lookupSendsOnlyTheFingerprintAndDurationNeverTheTitleOrArtist() = runBlocking<Unit> {
        reply = { ok("""{"entries":[]}""") }
        assertEquals(LrcHubResult.Ok(emptyList<LrcHubEntry>()), client().lookup("Земфира", "Ромашки (Remastered)", 215_000))
        val request = requests.single()
        val fp = LrcHubFingerprint.computeTrackFingerprint("Земфира", "Ромашки")
        assertEquals("GET", request.method)
        assertEquals("https://lrc.example.org/v1/lrc?fp=$fp&durationMs=215000&limit=5", request.url)
        assertNull(request.body)
        val everything = (request.url + request.headers.toString()).lowercase()
        for (secret in listOf("земфира", "ромашки", "%d0", "remaster")) assertFalse(everything.contains(secret), secret)
        assertTrue(request.headers.keys.none { it.startsWith("X-Lirix") }, "lookups are anonymous: no key headers")
        // An out-of-range duration is sent as unknown rather than refused by the server.
        client().lookup("Земфира", "Ромашки", 4_000_000)
        assertTrue(requests.last().url.contains("durationMs=0&"))
        // A title that normalises to nothing is never looked up.
        assertEquals(LrcHubResult.Failed(LrcHubError.InvalidTrack), client().lookup("Artist", "???", 0))
        assertEquals(2, requests.size)
    }

    @Test fun lookupDropsEveryEntryTheValidatorOrTheFingerprintRejects() = runBlocking<Unit> {
        val fp = LrcHubFingerprint.computeTrackFingerprint("Кино", "Звезда")
        val good = "a".repeat(32)
        val entries = listOf(
            entryJson(good, fp, "[ar:x]\n" + lrc("good")),
            entryJson("b".repeat(32), "c".repeat(64), lrc("foreign fingerprint")),
            entryJson("c".repeat(32), fp, lrc("few", 3)),
            entryJson("d".repeat(32), fp, lrc("bidi") + "\n[00:59.00]x\u202ey"),
            entryJson("e".repeat(32), fp, "[00:09.00]a\n[00:08.00]b\n" + lrc("order")),
            entryJson("not-an-id", fp, lrc("bad id")),
            entryJson("f".repeat(32), fp, lrc("bad author"), author = "<script>"),
            // 6 lines up to 25 s: too long for a 10 s recording → another recording, dropped.
            entryJson("0".repeat(32), fp, lrc("long"), durationMs = 10_000)
        )
        reply = { ok("""{"entries":[${entries.joinToString(",")}]}""") }
        val result = assertIs<LrcHubResult.Ok<List<LrcHubEntry>>>(client().lookup("Кино", "Звезда", 0))
        assertEquals(listOf(good), result.value.map { it.id })
        assertEquals(lrc("good"), result.value.single().lrcText)
        // With the real recording 12 s long, even an entry without a duration but lines up to 25 s is dropped.
        reply = { ok("""{"entries":[${entryJson(good, fp, lrc("good"))}]}""") }
        assertEquals(LrcHubResult.Ok(emptyList<LrcHubEntry>()), client().lookup("Кино", "Звезда", 12_000))
    }

    @Test fun submitValidatesLocallyThenSignsTheExactBody() = runBlocking<Unit> {
        assertEquals(LrcHubResult.Failed(LrcHubError.InvalidLrc("TOO_FEW_LINES")), client().submit("Кино", "Звезда", 0, lrc("x", 3)))
        assertTrue(requests.isEmpty())
        reply = { ok("""{"id":"${"1".repeat(32)}","duplicate":false,"lineCount":6}""", 201) }
        val result = client().submit("Кино", "Звезда", 215_000, "[ar:x]\r\n" + lrc("song").replace("\n", "  \r\n"))
        assertEquals(LrcHubResult.Ok(LrcHubSubmitResult("1".repeat(32), false, 6)), result)
        val request = requests.single()
        assertEquals("POST", request.method)
        assertEquals("https://lrc.example.org/v1/lrc", request.url)
        val body = Json.parseToJsonElement(String(request.body!!)).jsonObject
        assertEquals(LrcHubFingerprint.computeTrackFingerprint("Кино", "Звезда"), body.getValue("trackFp").jsonPrimitive.content)
        assertEquals("215000", body.getValue("durationMs").jsonPrimitive.content)
        assertEquals(lrc("song"), body.getValue("lrcText").jsonPrimitive.content)
        assertEquals(setOf("trackFp", "durationMs", "lrcText"), body.keys)
        // Verified with the JDK's own P1363 verifier against the payload written from the contract.
        val h = request.headers
        assertEquals(identity.keyId, h.getValue("X-Lirix-Key-Id"))
        assertEquals("1765180800", h.getValue("X-Lirix-Timestamp"))
        assertEquals("fixednonce0123456789", h.getValue("X-Lirix-Nonce"))
        val payload = "POST\n/v1/lrc\n1765180800\nfixednonce0123456789\n" + LrcHubCrypto.sha256Hex(request.body!!)
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(h.getValue("X-Lirix-PubKey"))))
        val verified = Signature.getInstance("SHA256withECDSAinP1363Format").run {
            initVerify(key); update(payload.toByteArray()); verify(Base64.getUrlDecoder().decode(h.getValue("X-Lirix-Signature")))
        }
        assertTrue(verified)
    }

    @Test fun voteAndReportUseTheEntryPathAndParseTheAnswer() = runBlocking<Unit> {
        val id = "9".repeat(32)
        reply = { r -> if (r.url.endsWith("/vote")) ok("""{"id":"$id","liked":true,"likes":3,"reports":1,"score":0.41}""")
            else ok("""{"id":"$id","alreadyReported":false,"status":"hidden","likes":3,"reports":4}""") }
        assertEquals(LrcHubResult.Ok(LrcHubVoteResult(id, true, 3, 1, 0.41)), client().vote(id, true))
        assertEquals("""{"vote":1}""", String(requests.last().body!!))
        assertEquals("https://lrc.example.org/v1/lrc/$id/vote", requests.last().url)
        assertEquals(LrcHubResult.Ok(LrcHubReportResult(id, false, true, 3, 4)), client().report(id, LrcHubReportReason.BAD_TIMING))
        assertEquals("""{"reason":"BAD_TIMING"}""", String(requests.last().body!!))
        // A malformed id never reaches the network; an answer about another entry is refused.
        assertEquals(LrcHubResult.Failed(LrcHubError.NotFound), client().vote("../../admin", true))
        assertEquals(2, requests.size)
        reply = { ok("""{"id":"${"8".repeat(32)}","liked":true,"likes":1,"reports":0,"score":0.2}""") }
        assertIs<LrcHubResult.Failed>(client().vote(id, true))
    }

    @Test fun serverErrorsMapToDistinctFailures() = runBlocking<Unit> {
        val id = "7".repeat(32)
        fun answer(code: Int, body: String, retry: Long? = null) { reply = { LrcHubHttpResponse.Received(code, body.toByteArray(), retry) } }
        answer(429, """{"error":"rate_limited","retryAfterSec":120}""", 120)
        assertEquals(LrcHubResult.Failed(LrcHubError.RateLimited(120)), client().vote(id, true))
        answer(429, """{"error":"rate_limited","retryAfterSec":77}""")
        assertEquals(LrcHubResult.Failed(LrcHubError.RateLimited(77)), client().vote(id, true))
        answer(403, """{"error":"blocked"}""")
        assertEquals(LrcHubResult.Failed(LrcHubError.Blocked), client().vote(id, true))
        answer(403, """{"error":"self_vote"}""")
        assertEquals(LrcHubResult.Failed(LrcHubError.SelfVote), client().vote(id, true))
        answer(401, """{"error":"unauthorized","reason":"stale_timestamp"}""")
        assertEquals(LrcHubResult.Failed(LrcHubError.Unauthorized), client().vote(id, true))
        answer(409, """{"error":"conflict"}""")
        assertEquals(LrcHubResult.Failed(LrcHubError.Removed), client().submit("a", "b", 0, lrc("x")))
        answer(400, """{"error":"invalid_lrc","reason":"MARKUP","line":3}""")
        assertEquals(LrcHubResult.Failed(LrcHubError.InvalidLrc("MARKUP")), client().submit("a", "b", 0, lrc("x")))
        answer(302, "")
        assertEquals(LrcHubResult.Failed(LrcHubError.Http(302, null)), client().health())
        answer(200, "<html>captive portal</html>")
        assertIs<LrcHubResult.Failed>(client().health())
        answer(200, """{"ok":true,"service":"something-else","version":1}""")
        assertEquals(LrcHubResult.Failed(LrcHubError.BadResponse("not an LRC hub")), client().health())
        answer(200, """{"ok":true,"service":"lirix-lrc-hub","version":1}""")
        assertEquals(LrcHubResult.Ok(LrcHubHealth("lirix-lrc-hub", 1)), client().health())
        reply = { LrcHubHttpResponse.TooLarge }
        assertEquals(LrcHubResult.Failed(LrcHubError.TooLarge), client().health())
        reply = { LrcHubHttpResponse.Unreachable }
        assertEquals(LrcHubResult.Failed(LrcHubError.Network), client().health())
        reply = { LrcHubHttpResponse.Received(200, ByteArray(LrcHubClient.MAX_RESPONSE_BYTES + 1) { ' '.code.toByte() }) }
        assertEquals(LrcHubResult.Failed(LrcHubError.TooLarge), client().health())
    }
}
