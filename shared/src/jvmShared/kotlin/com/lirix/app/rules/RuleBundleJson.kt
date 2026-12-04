package com.lirix.app.rules

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads a rule bundle (v1 or v2) into a [RuleDraft] without trusting it: wrong types, a missing
 * field or an oversized file are errors, never defaults that silently pass validation.
 * Spec: .sdd/specs/lyrics-engine/rules_hub_v1.md §4.1.
 */
object RuleBundleJson {
    const val MAX_BYTES = 32 * 1024
    private val json = Json { isLenient = false; ignoreUnknownKeys = true }

    sealed interface Parsed {
        data class Ok(val rule: RuleDraft, val schemaVersion: Int) : Parsed
        data class Error(val reason: String) : Parsed
    }

    fun parse(text: String): Parsed {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return Parsed.Error("too large")
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return Parsed.Error("not a JSON object")
        return try {
            val version = (root["schemaVersion"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1
            if (version !in 1..2) return Parsed.Error("unsupported schemaVersion $version")
            // The app exports nested objects ("content", "search"); hand-written files may be flat.
            val content = obj(root, "content")
            val search = obj(root, "search")
            fun field(nested: JsonObject?, nestedKey: String, flatKey: String) = nested?.let { string(it, nestedKey) } ?: string(root, flatKey)
            val mode = field(content, "mode", "mode")
                ?: if (version >= 2) return Parsed.Error("mode is required in v2") else "LYRICS"
            Parsed.Ok(
                RuleDraft(
                    domain = string(root, "domain") ?: return Parsed.Error("domain is required"),
                    name = string(root, "name") ?: return Parsed.Error("name is required"),
                    mode = mode,
                    contentSelector = field(content, "selector", "contentSelector") ?: return Parsed.Error("contentSelector is required"),
                    stripSelectors = content?.takeIf { it.containsKey("stripSelectors") }?.let { stringList(it, "stripSelectors") }
                        ?: stringList(root, "stripSelectors"),
                    chordsSelector = field(content, "chordsSelector", "chordsSelector"),
                    searchUrlTemplate = field(search, "urlTemplate", "searchUrlTemplate"),
                    searchResultSelector = field(search, "resultListSelector", "searchResultSelector"),
                    headers = stringMap(root, "headers")
                ),
                version
            )
        } catch (e: IllegalArgumentException) {
            Parsed.Error(e.message ?: "invalid field")
        }
    }

    private val pretty = Json { prettyPrint = true }

    /**
     * The flat v2 file of the rules hub (spec §8). Headers are never written: hub rules carry none.
     * `checks` stays empty for the author to fill with two songs on GitHub.
     */
    fun writeHubFile(rule: RuleDraft): String {
        val body = buildMap<String, JsonElement> {
            put("schemaVersion", JsonPrimitive(2))
            put("mode", JsonPrimitive(rule.mode))
            put("name", JsonPrimitive(rule.name))
            put("domain", JsonPrimitive(rule.domain))
            put("contentSelector", JsonPrimitive(rule.contentSelector))
            put("stripSelectors", JsonArray(rule.stripSelectors.map(::JsonPrimitive)))
            rule.chordsSelector?.takeIf { it.isNotBlank() }?.let { put("chordsSelector", JsonPrimitive(it)) }
            rule.searchUrlTemplate?.takeIf { it.isNotBlank() }?.let { put("searchUrlTemplate", JsonPrimitive(it)) }
            rule.searchResultSelector?.takeIf { it.isNotBlank() }?.let { put("searchResultSelector", JsonPrimitive(it)) }
            put("checks", JsonArray(emptyList()))
        }
        return pretty.encodeToString(JsonObject.serializer(), JsonObject(body)) + "\n"
    }

    private fun obj(root: JsonObject, key: String): JsonObject? = when (val v = root[key]) {
        null, JsonNull -> null
        is JsonObject -> v
        else -> throw IllegalArgumentException("$key must be an object")
    }

    private fun string(root: JsonObject, key: String): String? = when (val v = root[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> if (v.isString) v.content else throw IllegalArgumentException("$key must be a string")
        else -> throw IllegalArgumentException("$key must be a string")
    }

    private fun stringList(root: JsonObject, key: String): List<String> = when (val v = root[key]) {
        null, JsonNull -> emptyList()
        is JsonArray -> v.map { item -> (item as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw IllegalArgumentException("$key must hold strings") }
        else -> throw IllegalArgumentException("$key must be a list")
    }

    private fun stringMap(root: JsonObject, key: String): Map<String, String> = when (val v: JsonElement? = root[key]) {
        null, JsonNull -> emptyMap()
        is JsonObject -> v.mapValues { (_, item) -> (item as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw IllegalArgumentException("$key must hold strings") }
        else -> throw IllegalArgumentException("$key must be an object")
    }
}
