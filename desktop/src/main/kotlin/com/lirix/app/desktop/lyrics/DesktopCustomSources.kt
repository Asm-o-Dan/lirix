package com.lirix.app.desktop.lyrics

import com.lirix.app.feature.lyrics.InvalidRuleReason
import com.lirix.app.feature.lyrics.RuleFetchResult
import com.lirix.app.feature.lyrics.RuleFetcher
import com.lirix.app.feature.lyrics.RuleHttpClient
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.feature.lyrics.RuleUrlPolicy
import com.lirix.app.feature.lyrics.SiteRuleEngine
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import java.net.URI
import java.util.Locale

data class SourceCandidate(val selector: String, val preview: String)
data class SourceInspection(val url: String, val candidates: List<SourceCandidate>)

object DesktopCustomSources {
    private val lenientJson = Json { isLenient = true; ignoreUnknownKeys = true }

    private fun validateUrl(url: String): URI = URI(url).also {
        require(it.scheme in setOf("http", "https") && !it.host.isNullOrBlank() && it.userInfo == null) { "Нужна ссылка http:// или https:// без пароля" }
    }

    private fun document(url: String): org.jsoup.nodes.Document {
        validateUrl(url)
        return Jsoup.connect(url).timeout(10_000).maxBodySize(2_000_000)
            .userAgent("Mozilla/5.0 Lirix/1.4 Desktop").get()
    }

    suspend fun inspect(url: String): SourceInspection = withContext(Dispatchers.IO) {
        val doc = document(url)
        val candidates = doc.select("article, main, pre, div[id], div[class], section, [itemprop=lyrics]")
            .filter { it.text().length in 80..40_000 }
            .sortedBy { it.text().length }.take(80).map { SourceCandidate(it.cssSelector(), it.text().take(320)) }
            .distinctBy { it.preview }
        SourceInspection(doc.location(), candidates)
    }

    fun extractHtml(html: String, selector: String, stripSelectors: List<String> = emptyList()): String {
        require(selector.isNotBlank()) { "Выберите блок с текстом" }
        val result = SiteRuleEngine.extract(
            html = html,
            selector = selector,
            stripSelectors = stripSelectors + listOf("nav", "header", "footer"),
            mode = "LYRICS"
        )
        return when (result) {
            is SiteRuleEngine.Companion.ExtractResult.Text -> result.text
            is SiteRuleEngine.Companion.ExtractResult.InvalidSelector -> throw IllegalArgumentException("Некорректный селектор")
            SiteRuleEngine.Companion.ExtractResult.NoMatch -> throw IllegalArgumentException("По селектору ничего не найдено")
            SiteRuleEngine.Companion.ExtractResult.Empty -> throw IllegalArgumentException("Блок не содержит текста")
        }
    }

    suspend fun extract(url: String, selector: String): String = withContext(Dispatchers.IO) {
        extractHtml(document(url).outerHtml(), selector)
    }

    fun rule(name: String, url: String, selector: String, searchTemplate: String = ""): CustomLyricsRuleEntity {
        val domain = validateUrl(url).host.lowercase(Locale.ROOT)
        require(name.isNotBlank() && selector.isNotBlank())
        val json = buildJsonObject {
            put("domain", domain); put("name", name)
            put("content", buildJsonObject { put("selector", selector); put("lineBreakStrategy", "PRESERVE_BR") })
            put("pageUrl", url)
            if (searchTemplate.isNotBlank()) put("search", buildJsonObject { put("urlTemplate", searchTemplate) })
        }
        return CustomLyricsRuleEntity(java.util.UUID.randomUUID().toString(), domain, name, json.toString())
    }

    fun isDraft(rule: CustomLyricsRuleEntity): Boolean =
        SiteRuleEngine.parseConfig(rule.ruleJson, rule.domain, rule.name).status.equals("DRAFT", ignoreCase = true)

    fun activated(rule: CustomLyricsRuleEntity): CustomLyricsRuleEntity {
        val config = Json.parseToJsonElement(rule.ruleJson).jsonObject
        val updatedJson = JsonObject(config + ("status" to JsonPrimitive("ACTIVE"))).toString()
        return rule.copy(ruleJson = updatedJson, isEnabled = true, updatedAt = System.currentTimeMillis())
    }

    /**
     * Executes a Desktop site rule through the shared [SiteRuleEngine] + [RuleUrlPolicy] pipeline.
     * Rules without a search template fall back to exact one-song bindings while enforcing the
     * same HTTPS/domain/SSRF transport policy.
     */
    suspend fun resolveOutcome(
        rule: CustomLyricsRuleEntity,
        artist: String,
        title: String,
        allowDraft: Boolean = false,
        fetcher: RuleFetcher = RuleHttpClient
    ): RuleOutcome = withContext(Dispatchers.IO) {
        if (!rule.isEnabled && !allowDraft) return@withContext RuleOutcome.Draft
        val config = SiteRuleEngine.parseConfig(rule.ruleJson, rule.domain, rule.name)
        if (config.status.equals("DRAFT", ignoreCase = true) && !allowDraft) return@withContext RuleOutcome.Draft

        if (!config.searchUrlTemplate.isNullOrBlank()) {
            val track = TrackEntity(
                trackKey = "",
                title = title,
                artist = artist,
                sourcePackage = "desktop"
            )
            return@withContext SiteRuleEngine(rule, fetcher = fetcher).resolve(track, allowDraft = allowDraft)
        }

        // Legacy Desktop one-song binding: never reused for unrelated songs, still subject to RuleUrlPolicy.
        val root = runCatching { lenientJson.parseToJsonElement(rule.ruleJson).jsonObject }.getOrNull()
            ?: return@withContext RuleOutcome.InvalidRule(InvalidRuleReason.MISSING_SEARCH_TEMPLATE)
        val boundTitle = root["trackTitle"]?.jsonPrimitive?.contentOrNull
        val boundArtist = root["trackArtist"]?.jsonPrimitive?.contentOrNull
        if (boundTitle != title || boundArtist != artist) {
            return@withContext RuleOutcome.NotFound("", "$artist $title".trim())
        }
        val pageUrl = root["pageUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return@withContext RuleOutcome.InvalidRule(InvalidRuleReason.MISSING_SEARCH_TEMPLATE)
        val domain = RuleUrlPolicy.normalizeDomain(config.domain.ifBlank { rule.domain })
        RuleUrlPolicy.check(pageUrl, domain)?.let { reason ->
            return@withContext RuleOutcome.Blocked(pageUrl, reason, null)
        }
        val page = when (val fetched = fetcher.fetch(pageUrl, domain)) {
            is RuleFetchResult.Body -> fetched
            is RuleFetchResult.Blocked -> return@withContext RuleOutcome.Blocked(fetched.url, fetched.reason, fetched.httpCode)
            is RuleFetchResult.Timeout -> return@withContext RuleOutcome.Timeout(fetched.url)
            is RuleFetchResult.HttpError -> return@withContext RuleOutcome.NetworkFailure(fetched.url, fetched.code)
            is RuleFetchResult.Failure -> return@withContext RuleOutcome.NetworkFailure(fetched.url, null)
        }
        val mode = config.mode.uppercase(Locale.ROOT)
        when (val extracted = SiteRuleEngine.extract(page.html, config)) {
            is SiteRuleEngine.Companion.ExtractResult.Text -> {
                val accepted = SiteRuleEngine.acceptText(extracted.text, mode)
                    ?: return@withContext RuleOutcome.EmptyContent(page.finalUrl)
                RuleOutcome.Success(
                    text = accepted,
                    songUrl = page.finalUrl,
                    searchUrl = null,
                    query = null,
                    confidence = 1f,
                    mode = mode,
                    usedWebView = false
                )
            }
            is SiteRuleEngine.Companion.ExtractResult.InvalidSelector -> RuleOutcome.InvalidSelector(extracted.selector)
            SiteRuleEngine.Companion.ExtractResult.NoMatch -> RuleOutcome.SelectorNotMatched(page.finalUrl, usedWebView = false)
            SiteRuleEngine.Companion.ExtractResult.Empty -> RuleOutcome.EmptyContent(page.finalUrl)
        }
    }

    suspend fun resolve(
        rule: CustomLyricsRuleEntity,
        artist: String,
        title: String,
        allowDraft: Boolean = false,
        fetcher: RuleFetcher = RuleHttpClient
    ): String? = (resolveOutcome(rule, artist, title, allowDraft, fetcher) as? RuleOutcome.Success)?.text
}
