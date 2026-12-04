package com.lirix.app.ui.hub

import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.rules.RuleBundleJson
import com.lirix.app.rules.RuleDraft
import com.lirix.app.rules.RuleValidator
import com.lirix.app.rules.RuleViolation
import com.lirix.app.storage.CustomLyricsRuleEntity
import java.net.URLEncoder
import java.util.Locale

/**
 * "Send to the hub" (spec rules_hub_v1.md §8, decision D3): the rule as a hub file, checked by the
 * validator the hub's CI runs. The app only opens GitHub's new-file page; the user pastes and
 * submits there, so nothing is sent by Lirix itself.
 */
object RulesHubPublish {
    const val REPOSITORY = "https://github.com/Asm-o-Dan/lirix-rules"

    sealed interface Prepared {
        data class Ready(val path: String, val text: String, val newFileUrl: String) : Prepared
        data class Rejected(val violations: List<RuleViolation>) : Prepared
    }

    fun prepare(rule: CustomLyricsRuleEntity): Prepared {
        val c = CustomRuleLyricsProvider.parseConfig(rule.ruleJson, rule.domain, rule.name)
        val domain = RuleValidator.normalizeDomain(c.domain) ?: return Prepared.Rejected(listOf(RuleViolation.DOMAIN_INVALID))
        val mode = c.mode.uppercase(Locale.ROOT)
        val text = RuleBundleJson.writeHubFile(
            RuleDraft(
                domain = domain, name = c.name.trim(), mode = mode, contentSelector = c.contentSelector,
                stripSelectors = c.stripSelectors, chordsSelector = c.chordsSelector,
                searchUrlTemplate = c.searchUrlTemplate, searchResultSelector = c.searchResultSelector
            )
        )
        // Validate exactly what will be pasted, through the same reader the app uses on install.
        val parsed = RuleBundleJson.parse(text) as? RuleBundleJson.Parsed.Ok
            ?: return Prepared.Rejected(listOf(RuleViolation.MODE_UNKNOWN))
        val violations = RuleValidator.validate(parsed.rule, forHub = true)
        if (violations.isNotEmpty()) return Prepared.Rejected(violations)
        val folder = "rules/$domain"
        val url = "$REPOSITORY/new/main/$folder?filename=" + URLEncoder.encode("$mode.json", "UTF-8")
        return Prepared.Ready("$folder/$mode.json", text, url)
    }
}
