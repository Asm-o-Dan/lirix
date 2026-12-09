package com.lirix.app.feature.lyrics

import com.lirix.app.feature.FallbackLyricsScraper
import com.lirix.app.feature.LyricsProvider
import com.lirix.app.feature.LyricsResult
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import org.jsoup.nodes.Element

/**
 * Android [LyricsProvider] adapter over the shared [SiteRuleEngine] (SPEC-TEACH-06 / SPEC-RULES-HUB-01).
 * All rule parsing, URL policy checks, candidate ranking, and Jsoup extraction live in `:shared`.
 */
class CustomRuleLyricsProvider(
    val ruleEntity: CustomLyricsRuleEntity,
    fetcher: RuleFetcher = RuleHttpClient,
    explicitRenderer: RuleRenderer? = null
) : LyricsProvider {

    /** Compatibility constructor for callers and tests that supply a plain text transport. */
    constructor(
        ruleEntity: CustomLyricsRuleEntity,
        httpGet: suspend (String) -> String?,
        renderer: RuleRenderer? = null
    ) : this(
        ruleEntity,
        RuleFetcher { url, _ -> httpGet(url)?.let { RuleFetchResult.Body(it, url) } ?: RuleFetchResult.Failure(url) },
        renderer
    )

    private val engine = SiteRuleEngine(ruleEntity, fetcher, explicitRenderer)
    val config: CustomRuleConfig get() = engine.config

    override suspend fun getLyrics(track: TrackEntity): LyricsResult = getLyrics(track, emptySet(), false)

    override suspend fun getLyrics(
        track: TrackEntity,
        rejectedSourceIds: Set<String>,
        forceNetwork: Boolean
    ): LyricsResult {
        val canonicalId = "rule:${ruleEntity.id}"
        // Translation rules belong to the translation cascade, never the lyrics/chords cascade (ROADMAP A1).
        if (config.mode.equals("TRANSLATION", ignoreCase = true)) {
            return LyricsResult(false, "", ruleEntity.name, sourceId = canonicalId)
        }
        if (canonicalId in rejectedSourceIds) {
            return LyricsResult(false, "", ruleEntity.name, sourceId = canonicalId)
        }
        return when (val outcome = resolve(track)) {
            is RuleOutcome.Success -> if (config.mode.equals("SYNCED", ignoreCase = true)) {
                // SPEC-RULES-HUB-01 §5: a synced rule fills the synced slot, like LRCLIB does.
                LyricsResult(
                    hasLyrics = true,
                    lyricsText = outcome.text,
                    source = ruleEntity.name,
                    syncedLyrics = outcome.text,
                    plainLyrics = syncedToPlain(outcome.text),
                    sourceId = canonicalId
                )
            } else {
                val hasChords = !config.mode.equals("LYRICS", ignoreCase = true)
                LyricsResult(
                    hasLyrics = true,
                    lyricsText = outcome.text,
                    chords = if (hasChords) outcome.text else null,
                    source = ruleEntity.name,
                    plainLyrics = outcome.text,
                    sourceId = canonicalId
                )
            }
            else -> LyricsResult(false, failureMessage(outcome), ruleEntity.name, sourceId = canonicalId)
        }
    }

    suspend fun resolve(track: TrackEntity, allowDraft: Boolean = false): RuleOutcome =
        engine.resolve(track, allowDraft)

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = SiteRuleEngine.SUPPORTED_SCHEMA_VERSION
        const val MIN_SYNCED_LINES = SiteRuleEngine.MIN_SYNCED_LINES

        fun failureMessage(outcome: RuleOutcome): String = SiteRuleEngine.failureMessage(outcome)
        fun acceptText(text: String, mode: String): String? = SiteRuleEngine.acceptText(text, mode)
        fun normalizeSynced(text: String): String? = SiteRuleEngine.normalizeSynced(text)
        fun syncedToPlain(lrc: String?): String = SiteRuleEngine.syncedToPlain(lrc)
        fun isPlausibleText(text: String): Boolean = SiteRuleEngine.isPlausibleText(text)
        fun buildQuery(track: TrackEntity): String = SiteRuleEngine.buildQuery(track)
        fun searchTitle(title: String): String = SiteRuleEngine.searchTitle(title)
        fun buildSearchUrl(template: String, track: TrackEntity): String = SiteRuleEngine.buildSearchUrl(template, track)
        fun validateSearchTemplate(template: String, ruleDomain: String): InvalidRuleReason? =
            SiteRuleEngine.validateSearchTemplate(template, ruleDomain)
        fun isParsableSelector(selector: String): Boolean = SiteRuleEngine.isParsableSelector(selector)
        fun normalizeSelector(selector: String): String = SiteRuleEngine.normalizeSelector(selector)
        fun targetSelector(config: CustomRuleConfig): String = SiteRuleEngine.targetSelector(config)
        fun parseConfig(jsonStr: String, defaultDomain: String, defaultName: String): CustomRuleConfig =
            SiteRuleEngine.parseConfig(jsonStr, defaultDomain, defaultName)
        fun extract(html: String, config: CustomRuleConfig): SiteRuleEngine.Companion.ExtractResult =
            SiteRuleEngine.extract(html, config)
        fun extract(html: String, selector: String, stripSelectors: List<String>, mode: String): SiteRuleEngine.Companion.ExtractResult =
            SiteRuleEngine.extract(html, selector, stripSelectors, mode)
        fun formatElement(element: Element, preserveAlignment: Boolean): String =
            SiteRuleEngine.formatElement(element, preserveAlignment)
        fun looksScriptRendered(html: String): Boolean = SiteRuleEngine.looksScriptRendered(html)
        fun extractContentJsoup(
            html: String,
            contentSelector: String,
            stripSelectors: List<String> = emptyList(),
            mode: String = "LYRICS"
        ): String? = SiteRuleEngine.extractContentJsoup(html, contentSelector, stripSelectors, mode)
        fun extractContent(html: String, contentSelector: String, stripSelectors: List<String>): String? =
            SiteRuleEngine.extractContent(html, contentSelector, stripSelectors)
        fun cleanHtmlToPlainLyrics(rawHtml: String): String = SiteRuleEngine.cleanHtmlToPlainLyrics(rawHtml)

        // --- Legacy regex container helpers kept for backward compatibility tests ---

        fun extractContainerBySelector(html: String, selector: String): String? {
            val cleanSel = selector.trim()
            if (cleanSel.isBlank()) return null

            if (cleanSel.contains(",")) {
                val subSelectors = cleanSel.split(',').map { it.trim() }.filter { it.isNotBlank() }
                val extractedBlocks = subSelectors.mapNotNull { extractSingleContainer(html, it)?.takeIf { b -> b.isNotBlank() } }
                return if (extractedBlocks.isNotEmpty()) extractedBlocks.joinToString("\n\n") else null
            }
            return extractSingleContainer(html, cleanSel)
        }

        fun extractSingleContainer(html: String, selector: String): String? {
            val cleanSel = selector.trim()
            if (cleanSel.startsWith("#")) {
                val id = cleanSel.removePrefix("#")
                return FallbackLyricsScraper.extractBalancedTags(html, "id=\"$id\"").firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, "id='$id'").firstOrNull()
            }
            if (cleanSel.startsWith(".")) {
                val cls = cleanSel.removePrefix(".")
                return FallbackLyricsScraper.extractBalancedTags(html, "class=\"$cls\"").firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, "class='$cls'").firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, cls).firstOrNull()
            }
            if (cleanSel.contains("itemprop")) {
                val propVal = cleanSel.substringAfter("itemprop=").substringAfter("itemprop").trim('=', '"', '\'')
                return FallbackLyricsScraper.extractBalancedTags(html, "itemprop=\"$propVal\"").firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, "itemprop='$propVal'").firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, "itemprop=$propVal").firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, propVal).firstOrNull()
            }
            if (cleanSel.contains(".")) {
                val parts = cleanSel.split('.')
                val tag = parts[0].ifBlank { "div" }
                val cls = parts[1]
                return FallbackLyricsScraper.extractBalancedTags(html, "class=\"$cls\"", tag).firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, "class='$cls'", tag).firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, cls, tag).firstOrNull()
            }
            if (cleanSel.contains("#")) {
                val parts = cleanSel.split('#')
                val tag = parts[0].ifBlank { "div" }
                val id = parts[1]
                return FallbackLyricsScraper.extractBalancedTags(html, "id=\"$id\"", tag).firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, "id='$id'", tag).firstOrNull()
                    ?: FallbackLyricsScraper.extractBalancedTags(html, id, tag).firstOrNull()
            }
            return FallbackLyricsScraper.extractBalancedTags(html, cleanSel).firstOrNull()
        }
    }
}
