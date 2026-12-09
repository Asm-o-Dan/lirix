package com.lirix.app.rules

import kotlinx.coroutines.runBlocking
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * SPEC-RULES-HUB-01 §4.2 and threat T6 (acceptance A2, A7, A9). The catalogue under
 * hub/catalog is synthetic; its SHA-256 values were computed outside Lirix (Python hashlib).
 * Each hidden or rejected entry exists for one stated reason; the expected lists are written here.
 */
class RulesHubClientTest {
    private val base = RulesHubClient.BASE_URL

    private fun bytes(path: String): ByteArray =
        javaClass.classLoader.getResourceAsStream("hub/catalog/$path")?.use { it.readBytes() } ?: error("missing fixture $path")

    private fun keys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun sign(data: ByteArray, pair: KeyPair): ByteArray =
        Base64.getEncoder().encode(Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(data); sign() })

    private val pair = keys()
    private val index = bytes("index.json")

    /** Serves the catalogue from fixtures; [override] replaces single answers. */
    private class FakeTransport(val files: (String) -> HubResponse) : HubTransport {
        val requested = mutableListOf<String>()
        override suspend fun get(url: String, maxBytes: Int): HubResponse { requested += url; return files(url) }
    }

    private fun transport(
        indexBytes: ByteArray = index,
        signature: ByteArray? = sign(index, pair),
        override: (String) -> HubResponse? = { null }
    ) = FakeTransport { url ->
        override(url) ?: when (val path = url.removePrefix(base)) {
            "index.json" -> HubResponse.Body(indexBytes, url)
            "index.json.sig" -> signature?.let { HubResponse.Body(it, url) } ?: HubResponse.HttpError(404)
            else -> runCatching { HubResponse.Body(bytes(path), url) }.getOrElse { HubResponse.HttpError(404) }
        }
    }

    private fun client(t: HubTransport, keys: List<java.security.PublicKey> = listOf(pair.public)) =
        RulesHubClient(t, keys, appVersionCode = 23)

    private fun loadedIndex(t: HubTransport = transport()): HubIndex = runBlocking {
        when (val r = client(t).loadIndex()) {
            is HubResult.Ok -> r.value
            is HubResult.Failed -> error("index failed: ${r.error}")
        }
    }

    @Test
    fun the_index_shows_only_rules_this_app_can_use() {
        val idx = loadedIndex()
        assertEquals(
            listOf(
                "lyrics.example.com/LYRICS", "lyrics.example.com/SYNCED", "chords.example.org/CHORDS",
                "tampered.example.com/LYRICS", "other.example.net/LYRICS", "evil.example.com/LYRICS", "headers.example.com/LYRICS"
            ),
            idx.entries.map { it.hubId }
        )
        // unknown mode, newer app, broken, path escape, duplicate, bidi name, wrong id, text version, not an object
        assertEquals(9, idx.hidden)
        val chords = idx.entries.first { it.mode == "CHORDS" }
        assertEquals(3, chords.version)
        assertEquals(listOf("ru", "en"), chords.language)
        assertEquals(1763400000000, idx.generatedAt)
    }

    @Test
    fun an_index_without_a_valid_signature_is_refused() = runBlocking {
        suspend fun refused(t: HubTransport, keys: List<java.security.PublicKey> = listOf(pair.public)): HubError =
            assertIs<HubResult.Failed>(client(t, keys).loadIndex(), "must be refused").error

        assertEquals(HubError.BadSignature, refused(transport(signature = null)), "no signature file")
        assertEquals(HubError.BadSignature, refused(transport(signature = sign(index, keys()))), "signed by a stranger")
        val changed = index.copyOf().also { it[it.size - 3] = '9'.code.toByte() }
        assertEquals(HubError.BadSignature, refused(transport(indexBytes = changed)), "one byte changed after signing")
        assertEquals(HubError.BadSignature, refused(transport(signature = "not base64 !".toByteArray())), "garbage")

        val noKey = transport()
        assertEquals(HubError.NotConfigured, refused(noKey, keys = emptyList()), "no key built in")
        assertEquals(emptyList(), noKey.requested, "without a key nothing is fetched")

        // a second trusted key (rotation) is accepted
        val rotated = keys()
        assertIs<HubResult.Ok<HubIndex>>(client(transport(signature = sign(index, rotated)), listOf(pair.public, rotated.public)).loadIndex())
        Unit
    }

    @Test
    fun rule_files_must_match_their_signed_entry_and_pass_the_validator() = runBlocking {
        val t = transport()
        val idx = loadedIndex(t)
        fun entry(id: String) = idx.entries.first { it.hubId == id }
        val c = client(t)

        for (id in listOf("lyrics.example.com/LYRICS", "lyrics.example.com/SYNCED", "chords.example.org/CHORDS")) {
            val rule = assertIs<HubResult.Ok<HubRule>>(c.loadRule(entry(id)), id).value
            assertEquals(id.substringAfter('/'), rule.rule.mode, id)
        }
        assertEquals("pre.lrc", assertIs<HubResult.Ok<HubRule>>(c.loadRule(entry("lyrics.example.com/SYNCED"))).value.rule.contentSelector)

        assertEquals(HubError.ChecksumMismatch, assertIs<HubResult.Failed>(c.loadRule(entry("tampered.example.com/LYRICS"))).error)
        assertIs<HubError.BadFormat>(assertIs<HubResult.Failed>(c.loadRule(entry("other.example.net/LYRICS"))).error, "file of another site")
        val evil = assertIs<HubError.RuleRejected>(assertIs<HubResult.Failed>(c.loadRule(entry("evil.example.com/LYRICS"))).error)
        assertTrue(RuleViolation.TEMPLATE_IP_OR_LOCAL in evil.violations, "${evil.violations}")
        val headers = assertIs<HubError.RuleRejected>(assertIs<HubResult.Failed>(c.loadRule(entry("headers.example.com/LYRICS"))).error)
        assertTrue(RuleViolation.HEADERS_NOT_ALLOWED in headers.violations, "${headers.violations}")

        // an entry handed in by a caller is re-checked, not trusted
        val escape = entry("lyrics.example.com/LYRICS").copy(path = "rules/../index.json")
        assertIs<HubError.BadFormat>(assertIs<HubResult.Failed>(c.loadRule(escape)).error)
        Unit
    }

    @Test
    fun answers_from_anywhere_else_or_too_big_are_errors() = runBlocking {
        suspend fun indexError(override: (String) -> HubResponse?): HubError =
            assertIs<HubResult.Failed>(client(transport(override = override)).loadIndex()).error
        val indexUrl = base + "index.json"

        assertIs<HubError.ForeignAddress>(indexError { if (it == indexUrl) HubResponse.Body(index, "https://evil.example.com/index.json") else null }, "redirected away")
        assertIs<HubError.ForeignAddress>(indexError { if (it == indexUrl) HubResponse.Body(index, "http://raw.githubusercontent.com/Asm-o-Dan/lirix-rules/main/index.json") else null }, "plain http")
        assertIs<HubError.ForeignAddress>(indexError { if (it == indexUrl) HubResponse.Body(index, "https://raw.githubusercontent.com/someone-else/lirix-rules/main/index.json") else null }, "another repository")
        assertEquals(HubError.TooLarge, indexError { if (it == indexUrl) HubResponse.TooLarge else null })
        assertEquals(HubError.TooLarge, indexError { if (it == indexUrl) HubResponse.Body(ByteArray(RulesHubClient.MAX_INDEX_BYTES + 1), it) else null })
        assertEquals(HubError.Network, indexError { HubResponse.Unreachable })
        assertEquals(HubError.Http(503), indexError { if (it == indexUrl) HubResponse.HttpError(503) else null })

        val broken = "{\"schemaVersion\":1,\"rules\":[".toByteArray()
        val signedBroken = assertIs<HubResult.Failed>(client(transport(indexBytes = broken, signature = sign(broken, pair))).loadIndex())
        assertIs<HubError.BadFormat>(signedBroken.error, "signed but not JSON")

        val ruleUrl = base + "rules/lyrics.example.com/LYRICS.json"
        val t = transport(override = { if (it == ruleUrl) HubResponse.Body(ByteArray(RuleBundleJson.MAX_BYTES + 1), it) else null })
        val entry = loadedIndex(t).entries.first()
        assertEquals(HubError.TooLarge, assertIs<HubResult.Failed>(client(t).loadRule(entry)).error)
        Unit
    }

    @Test
    fun a_large_index_hides_only_the_unknown_mode_and_has_a_ceiling() {
        fun indexOf(count: Int, extra: String = ""): String {
            val items = (1..count).map { i ->
                """{"hubId":"site$i.example.com/LYRICS","domain":"site$i.example.com","mode":"LYRICS","name":"Site $i","version":1,
                   "minAppVersionCode":1,"path":"rules/site$i.example.com/LYRICS.json","sha256":"${"a".repeat(64)}"}"""
            }
            return """{"schemaVersion":1,"generatedAt":1,"rules":[${(items + listOfNotNull(extra.ifBlank { null })).joinToString(",")}]}"""
        }
        val unknown = """{"hubId":"x.example.com/KARAOKE","domain":"x.example.com","mode":"KARAOKE","name":"X","version":1,
            "minAppVersionCode":1,"path":"rules/x.example.com/KARAOKE.json","sha256":"${"b".repeat(64)}"}"""
        val idx = assertIs<HubResult.Ok<HubIndex>>(RulesHubClient.parseIndex(indexOf(100, unknown), 23)).value
        assertEquals(100, idx.entries.size)
        assertEquals(1, idx.hidden)
        assertNotNull(idx.entries.firstOrNull { it.hubId == "site100.example.com/LYRICS" })

        assertIs<HubResult.Failed>(RulesHubClient.parseIndex(indexOf(RulesHubClient.MAX_RULES + 1), 23), "over the ceiling")
        assertIs<HubResult.Failed>(RulesHubClient.parseIndex("""{"schemaVersion":2,"rules":[]}""", 23), "unknown index version")
    }

    @Test
    fun every_built_in_key_is_a_usable_p256_key() {
        // Fails the build if a pinned key is mistyped: a broken key would silently close the hub.
        assertEquals(2, RulesHubClient.PINNED_KEYS.toSet().size, "a signing key and a separate backup")
        assertEquals(RulesHubClient.PINNED_KEYS.size, RulesHubClient.pinnedKeys().size)
        val spki = Base64.getEncoder().encodeToString(pair.public.encoded)
        assertNotNull(RulesHubClient.publicKey(spki))
        assertEquals(null, RulesHubClient.publicKey("bm90IGEga2V5"))
    }

    @Test
    fun a_replayed_older_signed_index_is_refused_and_watermark_advances_monotonically() = runBlocking {
        var storedWatermark = 0L
        val store = object : HubWatermarkStore {
            override fun lastAcceptedGeneratedAt(): Long = storedWatermark
            override fun recordAcceptedGeneratedAt(generatedAt: Long) {
                if (generatedAt > storedWatermark) storedWatermark = generatedAt
            }
        }
        fun signedIndex(generatedAt: Long, keyPair: KeyPair = pair): HubTransport {
            val body = """{"schemaVersion":1,"generatedAt":$generatedAt,"rules":[]}""".toByteArray()
            return transport(indexBytes = body, signature = sign(body, keyPair))
        }
        fun hubClient(t: HubTransport) = RulesHubClient(t, listOf(pair.public), appVersionCode = 23, watermarkStore = store)

        // First accepted index records its generatedAt watermark.
        val first = assertIs<HubResult.Ok<HubIndex>>(hubClient(signedIndex(2_000L)).loadIndex()).value
        assertEquals(2_000L, first.generatedAt)
        assertEquals(2_000L, storedWatermark)

        // Reloading the same generatedAt is allowed (catalogue unchanged).
        assertIs<HubResult.Ok<HubIndex>>(hubClient(signedIndex(2_000L)).loadIndex())
        assertEquals(2_000L, storedWatermark)

        // Replaying an older legitimately-signed index is refused; watermark stays at 2_000.
        val stale = assertIs<HubResult.Failed>(hubClient(signedIndex(1_500L)).loadIndex()).error
        assertEquals(HubError.StaleIndex(generatedAt = 1_500L, lastAcceptedGeneratedAt = 2_000L), stale)
        assertEquals(2_000L, storedWatermark)

        // A forged future index fails signature verification and must not poison the watermark.
        val forged = assertIs<HubResult.Failed>(hubClient(signedIndex(9_999L, keys())).loadIndex()).error
        assertEquals(HubError.BadSignature, forged)
        assertEquals(2_000L, storedWatermark)

        // A newer signed index advances the watermark; the previous timestamp is now refused.
        val newer = assertIs<HubResult.Ok<HubIndex>>(hubClient(signedIndex(3_000L)).loadIndex()).value
        assertEquals(3_000L, newer.generatedAt)
        assertEquals(3_000L, storedWatermark)
        val replayed = assertIs<HubResult.Failed>(hubClient(signedIndex(2_000L)).loadIndex()).error
        assertEquals(HubError.StaleIndex(generatedAt = 2_000L, lastAcceptedGeneratedAt = 3_000L), replayed)
    }

    @Test
    fun an_index_with_missing_zero_or_negative_generatedAt_is_refused() {
        for (raw in listOf(
            """{"schemaVersion":1,"rules":[]}""",
            """{"schemaVersion":1,"generatedAt":0,"rules":[]}""",
            """{"schemaVersion":1,"generatedAt":-10,"rules":[]}""",
            """{"schemaVersion":1,"generatedAt":"1763400000000","rules":[]}"""
        )) {
            val err = assertIs<HubResult.Failed>(RulesHubClient.parseIndex(raw, 23), raw).error
            assertEquals(HubError.BadFormat("generatedAt"), err, raw)
        }
    }
}
