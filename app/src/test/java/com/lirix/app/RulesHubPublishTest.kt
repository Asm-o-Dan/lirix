package com.lirix.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lirix.app.rules.RuleBundleJson
import com.lirix.app.rules.RuleViolation
import com.lirix.app.ui.TargetContentType
import com.lirix.app.ui.TeachRuleFactory
import com.lirix.app.ui.hub.RulesHubPublish
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** SPEC-RULES-HUB-01 §8: what "Send to the hub" hands to GitHub. Expected values follow the spec. */
@RunWith(AndroidJUnit4::class)
class RulesHubPublishTest {
    private fun taught(type: TargetContentType, template: String?) = TeachRuleFactory.buildRule(
        id = "r1", domain = "www.lrc.example.com", contentSelector = "pre.lrc", stripSelectors = listOf(".ad"),
        contentType = type, searchTemplate = template, resultSelector = "a.result", activate = true
    )

    @Test
    fun a_taught_rule_becomes_a_hub_file_at_its_place() {
        val ready = RulesHubPublish.prepare(taught(TargetContentType.SYNCED, "https://lrc.example.com/search?q={query}"))
        if (ready !is RulesHubPublish.Prepared.Ready) throw AssertionError("got $ready")
        assertEquals("rules/lrc.example.com/SYNCED.json", ready.path)
        assertEquals("https://github.com/Asm-o-Dan/lirix-rules/new/main/rules/lrc.example.com?filename=SYNCED.json", ready.newFileUrl)

        val parsed = RuleBundleJson.parse(ready.text) as RuleBundleJson.Parsed.Ok
        assertEquals(2, parsed.schemaVersion)
        assertEquals("SYNCED", parsed.rule.mode)
        assertEquals("lrc.example.com", parsed.rule.domain)
        assertEquals("pre.lrc", parsed.rule.contentSelector)
        assertEquals(listOf(".ad"), parsed.rule.stripSelectors)
        assertEquals("https://lrc.example.com/search?q={query}", parsed.rule.searchUrlTemplate)
        assertEquals("a.result", parsed.rule.searchResultSelector)
        // Nothing local leaks into the public file.
        for (key in listOf("hubId", "headers", "status", "\"id\"", "render", "author")) assertFalse(key, ready.text.contains(key))
        assertTrue(ready.text.contains("\"checks\""))
    }

    @Test
    fun a_rule_without_a_search_cannot_go_to_the_hub() {
        val rejected = RulesHubPublish.prepare(taught(TargetContentType.LYRICS, null))
        assertEquals(RulesHubPublish.Prepared.Rejected(listOf(RuleViolation.TEMPLATE_MISSING)), rejected)
    }
}
