package com.lirix.app.desktop.lyrics

import com.lirix.app.rules.RuleDraft
import com.lirix.app.rules.RuleValidator
import com.lirix.app.storage.CustomLyricsRuleEntity
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.util.Locale

/** Compatible with Android v1 and v2 declarative rule bundles/checksums. */
object DesktopRuleBundles {
    private val prettyJson = Json { prettyPrint = true }

    private fun checksum(root: JsonObject): String {
        val content = root["content"]!!.jsonObject
        val meta = root["meta"]?.jsonObject
        fun JsonObject?.text(key: String) = this?.get(key)?.jsonPrimitive?.contentOrNull?.takeUnless { it == "null" }?.trim().orEmpty()
        val schema = root["schemaVersion"]?.jsonPrimitive?.int ?: 1
        val version = meta?.get("version")?.jsonPrimitive?.int ?: 1
        val mode = content.text("mode").ifBlank { root.text("mode") }.ifBlank { "LYRICS" }.uppercase(Locale.ROOT)
        val base = "v=$schema|d=${root.text("domain").lowercase(Locale.ROOT)}|s=${content.text("selector")}|c=${content.text("chordsSelector")}|u=${root["search"]?.jsonObject.text("urlTemplate")}|a=${meta.text("author").ifBlank { "local" }}|ver=$version"
        val canonical = if (schema >= 2) "$base|m=$mode" else base
        return MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun export(rule: CustomLyricsRuleEntity): String {
        val config = Json.parseToJsonElement(rule.ruleJson).jsonObject
        val root = JsonObject(config + mapOf(
            "schemaVersion" to JsonPrimitive(1), "id" to JsonPrimitive(rule.id), "name" to JsonPrimitive(rule.name),
            "domain" to JsonPrimitive(rule.domain), "meta" to buildJsonObject { put("author", rule.author); put("version", rule.version); put("appVersion", "1.4.0"); put("exportedAt", System.currentTimeMillis()) }
        ))
        return prettyJson.encodeToString(JsonObject.serializer(), JsonObject(root + ("checksum" to JsonPrimitive(checksum(root)))))
    }

    fun import(text: String): CustomLyricsRuleEntity {
        require(text.length <= 500_000) { "Файл правила слишком большой" }
        val root = Json.parseToJsonElement(text).jsonObject
        val schemaVersion = root["schemaVersion"]?.jsonPrimitive?.int ?: 1
        require(schemaVersion in 1..2) { "Неподдерживаемая версия правила" }
        val rawDomain = root["domain"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val domain = RuleValidator.normalizeDomain(rawDomain) ?: throw IllegalArgumentException("Некорректный домен")
        val content = root["content"]?.jsonObject ?: throw IllegalArgumentException("Отсутствует секция content")
        val selector = content["selector"]?.jsonPrimitive?.contentOrNull.orEmpty()
        require(selector.isNotBlank() && selector.length <= 4000) { "Некорректный селектор" }
        require(root["checksum"]?.jsonPrimitive?.content?.equals(checksum(root), true) == true) { "Контрольная сумма правила не совпадает" }

        val name = root["name"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { domain } ?: domain
        val mode = content["mode"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: root["mode"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: if (schemaVersion >= 2) "" else "LYRICS"
        val stripSelectors = content["stripSelectors"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }.orEmpty()
        val chordsSelector = content["chordsSelector"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        val searchObj = root["search"]?.jsonObject
        val searchTemplate = searchObj?.get("urlTemplate")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        val searchResultSelector = searchObj?.get("resultListSelector")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() && it != "null" }
        val headers = root["headers"]?.jsonObject?.entries?.associate { (k, v) -> k to (v.jsonPrimitive.contentOrNull.orEmpty()) }.orEmpty()

        val violations = RuleValidator.validate(
            RuleDraft(
                domain = domain,
                name = name,
                mode = mode,
                contentSelector = selector,
                stripSelectors = stripSelectors,
                chordsSelector = chordsSelector,
                searchUrlTemplate = searchTemplate,
                searchResultSelector = searchResultSelector,
                headers = headers
            ),
            forHub = false
        )
        require(violations.isEmpty()) { "Правило отклонено политикой безопасности: ${violations.joinToString()}" }

        // Untrusted file: always store as DRAFT with a fresh id and disabled until verified on a song.
        val draftJson = JsonObject(root + ("status" to JsonPrimitive("DRAFT"))).toString()
        val author = root["meta"]?.jsonObject?.get("author")?.jsonPrimitive?.contentOrNull ?: "local"
        val version = root["meta"]?.jsonObject?.get("version")?.jsonPrimitive?.intOrNull ?: 1
        return CustomLyricsRuleEntity(
            id = java.util.UUID.randomUUID().toString(),
            domain = domain,
            name = name,
            ruleJson = draftJson,
            isEnabled = false,
            author = author,
            version = version
        )
    }
}
