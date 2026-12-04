package com.lirix.app.rules

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Locale

/**
 * Tool of the public rules repository `lirix-rules` (SPEC-RULES-HUB-01 §4.3, task H7). It runs
 * the app's own parser and validator on every rule file, builds `index.json` in the exact form
 * the app reads, signs it and verifies the signature. The app checks everything again itself.
 *
 * Hub-only fields of a rule file, ignored by the app's parser:
 * - `version` (≥ 1, must grow with every change), `minAppVersionCode` (default [DEFAULT_MIN_APP]);
 * - `language`: up to 4 short codes such as "ru";
 * - `checks`: at least two songs (`artist`, `title`) the rule was tried on; no lyrics.
 */
object RulesCatalog {
    /** First Lirix build that has the rules hub. */
    const val DEFAULT_MIN_APP = 22
    const val MIN_CHECKS = 2
    private val LANGUAGE = Regex("^[a-z]{2,3}$")
    private val json = Json { isLenient = false; ignoreUnknownKeys = true }

    data class RuleFile(
        val path: String,
        val rule: RuleDraft,
        val version: Int,
        val minAppVersionCode: Int,
        val language: List<String>,
        val sha256: String
    ) {
        val hubId get() = "${rule.domain}/${rule.mode}"
    }

    data class Report(val rules: List<RuleFile>, val problems: List<String>) {
        val ok get() = problems.isEmpty()
    }

    /** Checks one rule file: its place in the tree, the app's validator, and the hub fields. */
    fun checkRuleFile(path: String, bytes: ByteArray): Pair<RuleFile?, List<String>> {
        val problems = mutableListOf<String>()
        fun fail(message: String) = null to (problems + "$path: $message")
        if (!RulesHubClient.isSafePath(path)) return fail("path must be rules/<domain>/<MODE>.json")
        if (bytes.size > RuleBundleJson.MAX_BYTES) return fail("larger than ${RuleBundleJson.MAX_BYTES} bytes")
        val text = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
            .getOrElse { return fail("not UTF-8") }
        val parsed = when (val p = RuleBundleJson.parse(text)) {
            is RuleBundleJson.Parsed.Error -> return fail(p.reason)
            is RuleBundleJson.Parsed.Ok -> p
        }
        if (parsed.schemaVersion != 2) problems += "$path: schemaVersion must be 2"
        val rule = parsed.rule
        val domain = RuleValidator.normalizeDomain(rule.domain)
        val mode = rule.mode.uppercase(Locale.ROOT)
        RuleValidator.validate(rule, forHub = true).forEach { problems += "$path: ${it.name}" }
        if (domain != rule.domain) problems += "$path: domain must be written as $domain"
        if (rule.mode != mode) problems += "$path: mode must be upper case"
        if (path != "rules/$domain/$mode.json") problems += "$path: must be stored as rules/$domain/$mode.json"
        if (rule.headers.isNotEmpty()) problems += "$path: hub rules carry no headers"

        val root = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return fail("not a JSON object")
        val version = int(root["version"])
        if (version == null || version < 1) problems += "$path: version must be a whole number ≥ 1"
        val minApp = if (root["minAppVersionCode"] == null) DEFAULT_MIN_APP else int(root["minAppVersionCode"])
        if (minApp == null || minApp < 1) problems += "$path: minAppVersionCode must be a whole number ≥ 1"
        val language = when (val v = root["language"]) {
            null, JsonNull -> emptyList()
            is JsonArray -> v.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content.orEmpty() }
            else -> listOf("")
        }
        if (language.size > 4 || language.any { !LANGUAGE.matches(it) }) problems += "$path: language must be up to 4 codes like \"ru\""
        val checks = root["checks"] as? JsonArray
        val songs = checks.orEmpty().mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val artist = (o["artist"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            val title = (o["title"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim().orEmpty()
            if (artist.isEmpty() || title.isEmpty() || artist.length > 120 || title.length > 120 ||
                RuleValidator.hasHiddenCharacters(artist + title)) null else "$artist\u0000$title".lowercase(Locale.ROOT)
        }
        if (songs.distinct().size < MIN_CHECKS || songs.size != checks.orEmpty().size) {
            problems += "$path: checks must list at least $MIN_CHECKS different songs as {\"artist\", \"title\"}"
        }
        if (problems.isNotEmpty() || version == null || minApp == null) return null to problems
        return RuleFile(path, rule.copy(domain = domain!!), version, minApp, language, RulesHubClient.sha256Hex(bytes)) to emptyList()
    }

    /** Every file under `rules/` of the repository at [root]; anything that is not a rule file is a problem. */
    fun checkTree(root: File): Report {
        val dir = File(root, "rules")
        val problems = mutableListOf<String>()
        val rules = mutableListOf<RuleFile>()
        val files = dir.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(root).invariantSeparatorsPath }.toList()
        for (file in files) {
            val path = file.relativeTo(root).invariantSeparatorsPath
            if (path.endsWith("/.gitkeep")) continue
            val (rule, found) = checkRuleFile(path, file.readBytes())
            problems += found
            rule?.let { rules += it }
        }
        if (rules.size > RulesHubClient.MAX_RULES) problems += "more than ${RulesHubClient.MAX_RULES} rules"
        return Report(rules, problems)
    }

    /** `index.json` exactly as the app parses it (§4.2), entries sorted by hub id. */
    fun buildIndex(rules: List<RuleFile>, generatedAt: Long): String {
        val entries = rules.sortedBy { it.hubId }.map { r ->
            JsonObject(linkedMapOf<String, JsonElement>(
                "hubId" to JsonPrimitive(r.hubId),
                "domain" to JsonPrimitive(r.rule.domain),
                "mode" to JsonPrimitive(r.rule.mode),
                "name" to JsonPrimitive(r.rule.name),
                "version" to JsonPrimitive(r.version),
                "minAppVersionCode" to JsonPrimitive(r.minAppVersionCode),
                "path" to JsonPrimitive(r.path),
                "sha256" to JsonPrimitive(r.sha256),
                "language" to JsonArray(r.language.map(::JsonPrimitive))
            ))
        }
        val index = JsonObject(linkedMapOf(
            "schemaVersion" to JsonPrimitive(1),
            "generatedAt" to JsonPrimitive(generatedAt),
            "rules" to JsonArray(entries)
        ))
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), index) + "\n"
    }

    /**
     * The stored index must describe exactly the rules in the tree; only `generatedAt` may differ.
     * The app's own index parser must read it without hiding anything.
     */
    fun checkIndex(rules: List<RuleFile>, indexText: String): List<String> {
        val problems = mutableListOf<String>()
        val parsed = RulesHubClient.parseIndex(indexText, Int.MAX_VALUE)
        if (parsed is HubResult.Failed) return listOf("index.json: ${parsed.error}")
        val index = (parsed as HubResult.Ok).value
        if (index.hidden != 0) problems += "index.json: ${index.hidden} entries the app would hide"
        val expected = buildIndex(rules, index.generatedAt)
        if (expected != indexText.replace("\r\n", "\n")) problems += "index.json does not match rules/: rebuild it with `index`"
        return problems
    }

    /** Versions must grow for every changed rule file between [base] and [head]. */
    fun checkVersions(base: Report, head: Report): List<String> {
        val before = base.rules.associateBy { it.path }
        return head.rules.mapNotNull { now ->
            val old = before[now.path] ?: return@mapNotNull null
            if (old.sha256 != now.sha256 && now.version <= old.version) "${now.path}: changed, so version must grow above ${old.version}" else null
        }
    }

    /** Base64 DER `SHA256withECDSA` over the exact index bytes, the form the app verifies. */
    fun sign(index: ByteArray, pkcs8: ByteArray): String {
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
        val der = Signature.getInstance("SHA256withECDSA").run { initSign(key); update(index); sign() }
        return Base64.getEncoder().encodeToString(der) + "\n"
    }

    fun verify(index: ByteArray, signature: ByteArray, base64Keys: List<String>): Boolean {
        val keys = base64Keys.mapNotNull(RulesHubClient::publicKey)
        return keys.isNotEmpty() && RulesHubClient.verify(index, signature, keys)
    }

    private fun int(element: JsonElement?): Int? =
        (element as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..Int.MAX_VALUE }?.toInt()
}

/**
 * `java -jar lirix-rules-cli.jar <command>`:
 * - `validate <repo>`: every rule file; exit 1 on any problem;
 * - `versions <base repo> <head repo>`: changed rules must raise their version;
 * - `index <repo> <generatedAtMillis>`: writes `index.json`;
 * - `check-index <repo>`: `index.json` matches the rules;
 * - `sign <repo> <private key .pk8>`: writes `index.json.sig`;
 * - `verify <repo> <public keys file>`: the signature matches one of the keys (one base64 key per line).
 */
fun main(args: Array<String>) {
    fun repo(i: Int) = File(args.getOrNull(i) ?: usage())
    fun report(problems: List<String>): Nothing {
        if (problems.isEmpty()) {
            println("OK")
            kotlin.system.exitProcess(0)
        }
        problems.forEach { System.err.println(it) }
        kotlin.system.exitProcess(1)
    }
    when (args.firstOrNull()) {
        "validate" -> report(RulesCatalog.checkTree(repo(1)).problems)
        "versions" -> {
            val base = RulesCatalog.checkTree(repo(1))
            val head = RulesCatalog.checkTree(repo(2))
            report(head.problems + RulesCatalog.checkVersions(base, head))
        }
        "index" -> {
            val tree = RulesCatalog.checkTree(repo(1))
            if (!tree.ok) report(tree.problems)
            val at = args.getOrNull(2)?.toLongOrNull() ?: usage()
            File(repo(1), "index.json").writeText(RulesCatalog.buildIndex(tree.rules, at))
            println("index.json: ${tree.rules.size} rules")
        }
        "check-index" -> {
            val tree = RulesCatalog.checkTree(repo(1))
            val index = File(repo(1), "index.json")
            report(tree.problems + if (index.isFile) RulesCatalog.checkIndex(tree.rules, index.readText()) else listOf("index.json is missing"))
        }
        "sign" -> {
            val index = File(repo(1), "index.json").readBytes()
            File(repo(1), "index.json.sig").writeText(RulesCatalog.sign(index, File(args.getOrNull(2) ?: usage()).readBytes()))
            println("index.json.sig written")
        }
        "verify" -> {
            val keys = File(args.getOrNull(2) ?: usage()).readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            val index = File(repo(1), "index.json").readBytes()
            val sig = File(repo(1), "index.json.sig").takeIf { it.isFile }?.readBytes() ?: report(listOf("index.json.sig is missing"))
            report(if (RulesCatalog.verify(index, sig, keys)) emptyList() else listOf("index.json.sig does not match any key"))
        }
        else -> usage()
    }
}

private fun usage(): Nothing {
    System.err.println("usage: validate <repo> | versions <base> <head> | index <repo> <millis> | check-index <repo> | sign <repo> <key.pk8> | verify <repo> <keys.txt>")
    kotlin.system.exitProcess(2)
}
