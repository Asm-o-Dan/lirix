package com.lirix.app.desktop

import com.lirix.app.desktop.lyrics.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class DesktopCustomSourcesTest {
    @Test fun extractionPreservesLineBreaksAndRemovesNoise() {
        val html = "<article><div class='lyrics'>Первая строка<br>Вторая строка<p>Третья строка</p><button>Купить</button><script>noise()</script></div></article>"
        val text = DesktopCustomSources.extractHtml(html, ".lyrics")
        assertTrue(text.contains("Первая строка\nВторая строка"))
        assertFalse(text.contains("Купить"))
        assertFalse(text.contains("noise"))
    }
    @Test fun androidCompatibleRuleRoundtripAndTamperDetection() {
        val rule = DesktopCustomSources.rule("Тест", "https://example.org/song", "div.lyrics", "https://example.org/search?q={query}")
        val exported = DesktopRuleBundles.export(rule)
        val restored = DesktopRuleBundles.import(exported)
        assertEquals(rule.domain, restored.domain)
        assertEquals(rule.name, restored.name)
        assertFalse(restored.isEnabled)
        assertTrue(DesktopCustomSources.isDraft(restored))
        assertFalse(restored.id == rule.id)
        try { DesktopRuleBundles.import(exported.replace("div.lyrics", "div.advert")); fail("Tampered selector accepted") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun imported_rule_with_active_claim_stays_draft_and_is_skipped_by_resolve() = kotlinx.coroutines.runBlocking {
        val rule = DesktopCustomSources.rule("Тест", "https://example.org/song", "div.lyrics", "https://example.org/search?q={query}")
        val exported = Json.parseToJsonElement(DesktopRuleBundles.export(rule)).jsonObject
        val withActive = JsonObject(exported + ("status" to JsonPrimitive("ACTIVE"))).toString()

        val imported = DesktopRuleBundles.import(withActive)
        assertTrue(DesktopCustomSources.isDraft(imported))
        assertFalse(imported.isEnabled)

        // Even if isEnabled is flipped to true directly, DRAFT must never execute.
        val enabledButDraft = imported.copy(isEnabled = true)
        assertNull(DesktopCustomSources.resolve(enabledButDraft, "Artist", "Title"))

        val activated = DesktopCustomSources.activated(imported)
        assertFalse(DesktopCustomSources.isDraft(activated))
        assertTrue(activated.isEnabled)
    }

    @Test fun desktop_import_rejects_http_templates_and_public_suffixes() {
        val rule = DesktopCustomSources.rule("Тест", "https://example.org/song", "div.lyrics", "https://example.org/search?q={query}")
        val exported = DesktopRuleBundles.export(rule)

        val httpUrl = "http://example.org/search?q={query}"
        val httpBundle = exported.replace("https://example.org/search?q={query}", httpUrl)
        try { DesktopRuleBundles.import(httpBundle); fail("HTTP or tampered checksum must be rejected") }
        catch (_: IllegalArgumentException) { }

        val badDomainRule = DesktopCustomSources.rule("Bad", "https://co.uk/song", "div.lyrics", "https://co.uk/search?q={query}")
        val badBundle = DesktopRuleBundles.export(badDomainRule)
        try { DesktopRuleBundles.import(badBundle); fail("Public suffix domain must be rejected") }
        catch (_: IllegalArgumentException) { }
    }
}
