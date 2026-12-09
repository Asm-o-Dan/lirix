package com.lirix.app.rules

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale

/** One rule as the signed index describes it. Spec: .sdd/specs/lyrics-engine/rules_hub_v1.md §4.2. */
data class HubEntry(
    val hubId: String,
    val domain: String,
    val mode: String,
    val name: String,
    val version: Int,
    val minAppVersionCode: Int,
    val path: String,
    val sha256: String,
    val language: List<String> = emptyList(),
    val broken: Boolean = false
)

/**
 * The entries this app can show. [hidden] counts the entries left out: unknown mode, a newer
 * app required, `broken`, a malformed or duplicate entry (acceptance A7).
 */
data class HubIndex(val generatedAt: Long, val entries: List<HubEntry>, val hidden: Int)

/** A rule file that matched its index entry and passed the validator. */
data class HubRule(val entry: HubEntry, val rule: RuleDraft, val text: String)

sealed interface HubError {
    /** No answer at all: offline, timeout, DNS. */
    data object Network : HubError
    data class Http(val code: Int) : HubError
    data object TooLarge : HubError
    /** The answer came from somewhere other than the pinned catalogue address. */
    data class ForeignAddress(val url: String) : HubError
    data object BadSignature : HubError
    /** No trusted key is built into this app yet: the hub stays closed rather than unsigned. */
    data object NotConfigured : HubError
    data class BadFormat(val reason: String) : HubError
    data object ChecksumMismatch : HubError
    data class RuleRejected(val violations: List<RuleViolation>) : HubError
    /** A signed index was older than the last accepted index (rollback protection, LRX-05). */
    data class StaleIndex(val generatedAt: Long, val lastAcceptedGeneratedAt: Long) : HubError
    /** An offered rule version is lower than the version already installed (downgrade protection, LRX-05). */
    data class VersionDowngrade(val offeredVersion: Int, val installedVersion: Int) : HubError
}

/**
 * Persists the highest accepted Rules Hub index `generatedAt` timestamp so a replayed older
 * signed index is rejected (SPEC-RULES-HUB-01 / LRX-05 rollback protection).
 */
interface HubWatermarkStore {
    fun lastAcceptedGeneratedAt(): Long
    fun recordAcceptedGeneratedAt(generatedAt: Long)
}

sealed interface HubResult<out T> {
    data class Ok<T>(val value: T) : HubResult<T>
    data class Failed(val error: HubError) : HubResult<Nothing>
}

sealed interface HubResponse {
    data class Body(val bytes: ByteArray, val finalUrl: String) : HubResponse
    data class HttpError(val code: Int) : HubResponse
    /** The transport stopped reading after [maxBytes]. */
    data object TooLarge : HubResponse
    data object Unreachable : HubResponse
}

/**
 * The network under the client. Implementations follow redirects only within https, stop at
 * [maxBytes] and give up after [RulesHubClient.TIMEOUT_MS]; the client re-checks the final address.
 */
fun interface HubTransport {
    suspend fun get(url: String, maxBytes: Int): HubResponse
}

/**
 * Reads the rules catalogue without trusting it (threat T6): the index must carry a valid ECDSA
 * P-256 signature from a key built into the app, every rule file must match the SHA-256 of its
 * entry, and each rule goes through the same [RuleValidator] the hub's CI runs.
 * Nothing here stores anything; installing is the caller's step (spec §6).
 */
class RulesHubClient(
    private val transport: HubTransport,
    private val trustedKeys: List<PublicKey>,
    private val appVersionCode: Int,
    private val baseUrl: String = BASE_URL,
    private val watermarkStore: HubWatermarkStore? = null
) {
    suspend fun loadIndex(): HubResult<HubIndex> {
        if (trustedKeys.isEmpty()) return HubResult.Failed(HubError.NotConfigured)
        val index = when (val r = fetch(baseUrl + INDEX_PATH, MAX_INDEX_BYTES)) {
            is HubResult.Failed -> return r
            is HubResult.Ok -> r.value
        }
        val signature = when (val r = fetch(baseUrl + SIGNATURE_PATH, MAX_SIGNATURE_BYTES)) {
            // A missing signature is a bad catalogue, not a network problem.
            is HubResult.Failed -> return if (r.error is HubError.Http) HubResult.Failed(HubError.BadSignature) else r
            is HubResult.Ok -> r.value
        }
        if (!verify(index, signature, trustedKeys)) return HubResult.Failed(HubError.BadSignature)
        val parsed = when (val r = parseIndex(String(index, Charsets.UTF_8), appVersionCode)) {
            is HubResult.Failed -> return r
            is HubResult.Ok -> r.value
        }
        if (watermarkStore != null) {
            val lastAccepted = watermarkStore.lastAcceptedGeneratedAt()
            if (lastAccepted > 0L && parsed.generatedAt < lastAccepted) {
                return HubResult.Failed(HubError.StaleIndex(parsed.generatedAt, lastAccepted))
            }
            if (parsed.generatedAt > lastAccepted) {
                watermarkStore.recordAcceptedGeneratedAt(parsed.generatedAt)
            }
        }
        return HubResult.Ok(parsed)
    }

    suspend fun loadRule(entry: HubEntry): HubResult<HubRule> {
        if (!isSafePath(entry.path)) return HubResult.Failed(HubError.BadFormat("path"))
        val bytes = when (val r = fetch(baseUrl + entry.path, RuleBundleJson.MAX_BYTES)) {
            is HubResult.Failed -> return r
            is HubResult.Ok -> r.value
        }
        if (!sha256Hex(bytes).equals(entry.sha256, ignoreCase = true)) return HubResult.Failed(HubError.ChecksumMismatch)
        val text = String(bytes, Charsets.UTF_8)
        val rule = when (val parsed = RuleBundleJson.parse(text)) {
            is RuleBundleJson.Parsed.Error -> return HubResult.Failed(HubError.BadFormat(parsed.reason))
            is RuleBundleJson.Parsed.Ok -> parsed.rule
        }
        // The file must be the rule the signed index promised, not another site or mode.
        if (RuleValidator.normalizeDomain(rule.domain) != entry.domain || !rule.mode.equals(entry.mode, ignoreCase = true)) {
            return HubResult.Failed(HubError.BadFormat("rule does not match its index entry"))
        }
        val violations = RuleValidator.validate(rule, forHub = true)
        if (violations.isNotEmpty()) return HubResult.Failed(HubError.RuleRejected(violations))
        return HubResult.Ok(HubRule(entry, rule, text))
    }

    private suspend fun fetch(url: String, maxBytes: Int): HubResult<ByteArray> = when (val r = transport.get(url, maxBytes)) {
        is HubResponse.Body -> when {
            !isPinned(r.finalUrl) -> HubResult.Failed(HubError.ForeignAddress(r.finalUrl))
            r.bytes.size > maxBytes -> HubResult.Failed(HubError.TooLarge)
            else -> HubResult.Ok(r.bytes)
        }
        is HubResponse.HttpError -> HubResult.Failed(HubError.Http(r.code))
        HubResponse.TooLarge -> HubResult.Failed(HubError.TooLarge)
        HubResponse.Unreachable -> HubResult.Failed(HubError.Network)
    }

    /** Only the catalogue's own https address counts, whatever redirects happened on the way. */
    private fun isPinned(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val base = URI(baseUrl)
        return uri.scheme.equals("https", ignoreCase = true) && uri.rawUserInfo == null &&
            uri.host.equals(base.host, ignoreCase = true) && (uri.port == -1 || uri.port == 443) &&
            uri.rawPath.orEmpty().startsWith(base.rawPath) && !uri.rawPath.contains("/../")
    }

    companion object {
        const val BASE_URL = "https://raw.githubusercontent.com/Asm-o-Dan/lirix-rules/main/"
        const val INDEX_PATH = "index.json"
        const val SIGNATURE_PATH = "index.json.sig"
        const val MAX_INDEX_BYTES = 512 * 1024
        const val MAX_SIGNATURE_BYTES = 1024
        const val MAX_RULES = 500
        const val TIMEOUT_MS = 10_000L

        /**
         * Public keys (base64 SPKI, EC P-256) allowed to sign the index; the same list is
         * `keys/catalog-keys.txt` in the lirix-rules repository. The primary key signs; the
         * backup is kept offline for rotation (decisions 2026-11-18, H7). With no key the hub
         * reports [HubError.NotConfigured] and fetches nothing.
         */
        val PINNED_KEYS: List<String> = listOf(
            // primary
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEGk4CTBBUsBfQBVGVoztXoOAH+DseihI64XyGCuddJVHFgTTvaVC5oJcYLe2etMMSUA7UkEyh5AqnxGl7v9jpgQ==",
            // backup
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEdqV6e218UitIRTjzbTsUOgd0c833OKMBsi6JnGkqD8yLOMbXox4Sn4x/ZTuRDyUMylSf+n9oiqiqhtB02Klong=="
        )

        fun pinnedKeys(): List<PublicKey> = PINNED_KEYS.mapNotNull(::publicKey)

        private val json = Json { isLenient = false; ignoreUnknownKeys = true }
        private val SHA256 = Regex("^[0-9a-fA-F]{64}$")
        private val PATH = Regex("""^rules/[a-z0-9.-]+/[A-Z]+\.json$""")

        /** The X.509 (SubjectPublicKeyInfo) form of an EC P-256 key, base64; null when it is not one. */
        fun publicKey(base64Spki: String): PublicKey? = runCatching {
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(base64Spki.trim())))
        }.getOrNull()

        /** [signature] is the base64 DER ECDSA signature (SHA256withECDSA) over the exact index bytes. */
        fun verify(index: ByteArray, signature: ByteArray, keys: List<PublicKey>): Boolean {
            val der = runCatching { Base64.getDecoder().decode(String(signature, Charsets.US_ASCII).trim()) }.getOrNull() ?: return false
            return keys.any { key ->
                runCatching {
                    Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(index); verify(der) }
                }.getOrDefault(false)
            }
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun isSafePath(path: String): Boolean = PATH.matches(path) && !path.contains("..")

        /** Reads a signed index. A malformed entry is hidden, a malformed index is an error. */
        fun parseIndex(text: String, appVersionCode: Int): HubResult<HubIndex> {
            val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
                ?: return HubResult.Failed(HubError.BadFormat("not a JSON object"))
            if ((root["schemaVersion"] as? JsonPrimitive)?.longOrNull != 1L) return HubResult.Failed(HubError.BadFormat("schemaVersion"))
            val rules = root["rules"] as? JsonArray ?: return HubResult.Failed(HubError.BadFormat("rules"))
            if (rules.size > MAX_RULES) return HubResult.Failed(HubError.BadFormat("too many rules"))
            val generatedAt = (root["generatedAt"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
                ?.takeIf { it > 0L } ?: return HubResult.Failed(HubError.BadFormat("generatedAt"))
            val seen = HashSet<String>()
            val entries = rules.mapNotNull { item -> (item as? JsonObject)?.let(::entryOrNull) }
                .filter { it.mode in RuleValidator.MODES && it.minAppVersionCode <= appVersionCode && !it.broken }
                .filter { seen.add(it.hubId) }
            return HubResult.Ok(HubIndex(generatedAt, entries, hidden = rules.size - entries.size))
        }

        private fun entryOrNull(o: JsonObject): HubEntry? {
            fun str(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            fun int(key: String) = (o[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..Int.MAX_VALUE }?.toInt()
            val domain = str("domain")?.let(RuleValidator::normalizeDomain) ?: return null
            val mode = str("mode")?.uppercase(Locale.ROOT) ?: return null
            val name = str("name")?.trim()?.takeIf { it.isNotEmpty() && it.length <= RuleValidator.MAX_NAME && !RuleValidator.hasHiddenCharacters(it) } ?: return null
            val path = str("path")?.takeIf { isSafePath(it) && it == "rules/$domain/$mode.json" } ?: return null
            val hubId = str("hubId")?.takeIf { it == "$domain/$mode" } ?: return null
            val sha = str("sha256")?.takeIf { SHA256.matches(it) } ?: return null
            val version = int("version")?.takeIf { it >= 1 } ?: return null
            val minApp = int("minAppVersionCode") ?: return null
            val language = when (val v = o["language"]) {
                null, JsonNull -> emptyList()
                is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf { s -> s.length <= 8 } }
                else -> return null
            }
            val broken = when (val v = o["broken"]) {
                null, JsonNull -> false
                is JsonPrimitive -> v.takeIf { !it.isString }?.booleanOrNull ?: return null
                else -> return null
            }
            return HubEntry(hubId, domain, mode, name, version, minApp, path, sha.lowercase(Locale.ROOT), language, broken)
        }
    }
}
