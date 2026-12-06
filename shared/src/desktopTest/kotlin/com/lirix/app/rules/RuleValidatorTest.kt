package com.lirix.app.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Threats T1–T4 of .sdd/specs/lyrics-engine/rules_hub_v1.md §4.3 (acceptance A10).
 * The fixtures under hub/malicious are hand-written attacks; each names the violation it must
 * produce in hub/malicious/expected.txt. The same files are meant for the hub's CI.
 */
class RuleValidatorTest {
    private fun resource(path: String): String =
        javaClass.classLoader.getResourceAsStream("hub/$path")?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: error("missing fixture $path")

    private fun parse(path: String): RuleDraft = when (val p = RuleBundleJson.parse(resource(path))) {
        is RuleBundleJson.Parsed.Ok -> p.rule
        is RuleBundleJson.Parsed.Error -> fail("$path did not parse: ${p.reason}")
    }

    @Test
    fun every_malicious_rule_is_rejected_for_the_expected_reason() {
        val cases = resource("malicious/expected.txt").lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(25, cases.size, "all fixtures listed")
        for (line in cases) {
            val (file, expected) = line.split(' ')
            val violations = RuleValidator.validate(parse("malicious/$file.json"), forHub = true)
            assertTrue(RuleViolation.valueOf(expected) in violations, "$file: expected $expected, got $violations")
        }
    }

    @Test
    fun ordinary_rules_pass() {
        for (file in listOf("lyrics_v2", "chords_v2", "synced_v2", "idn_domain", "v1_no_mode")) {
            assertEquals(emptyList(), RuleValidator.validate(parse("valid/$file.json"), forHub = true), file)
        }
    }

    @Test
    fun v1_bundles_are_read_as_lyrics_and_v2_requires_a_mode() {
        assertEquals("LYRICS", parse("valid/v1_no_mode.json").mode)
        assertEquals("CHORDS", parse("valid/chords_v2.json").mode)
        val noMode = """{"schemaVersion":2,"name":"n","domain":"a.com","contentSelector":"div"}"""
        assertTrue(RuleBundleJson.parse(noMode) is RuleBundleJson.Parsed.Error)
    }

    @Test
    fun malformed_files_are_errors_not_defaults() {
        fun error(text: String) = assertTrue(RuleBundleJson.parse(text) is RuleBundleJson.Parsed.Error, text.take(60))
        error("[]")
        error("not json")
        error("""{"name":"n","domain":"a.com"}""")
        error("""{"name":"n","domain":"a.com","contentSelector":["div"]}""")
        error("""{"name":"n","domain":"a.com","contentSelector":"div","stripSelectors":"div"}""")
        error("""{"name":"n","domain":"a.com","contentSelector":"div","headers":{"X":1}}""")
        error("""{"schemaVersion":9,"name":"n","domain":"a.com","contentSelector":"div"}""")
        error("{\"name\":\"" + "x".repeat(RuleBundleJson.MAX_BYTES) + "\"}")
    }

    @Test
    fun headers_are_allowed_in_a_local_file_but_not_from_the_hub() {
        val rule = parse("valid/lyrics_v2.json").copy(headers = mapOf("Accept-Language" to "ru"))
        assertEquals(emptyList(), RuleValidator.validate(rule, forHub = false))
        assertEquals(listOf(RuleViolation.HEADERS_NOT_ALLOWED), RuleValidator.validate(rule, forHub = true))
    }

    @Test
    fun subdomains_and_www_of_the_rule_site_are_its_own() {
        val rule = parse("valid/lyrics_v2.json")
        for (template in listOf("https://www.lyrics.example.com/?q={query}", "https://m.lyrics.example.com/s/{artist}/{title}")) {
            assertEquals(emptyList(), RuleValidator.validate(rule.copy(searchUrlTemplate = template)), template)
        }
    }

    @Test
    fun public_suffixes_are_rejected_and_do_not_match_neighboring_sites() {
        val base = parse("valid/lyrics_v2.json")
        for (suffix in listOf("co.uk", "github.io", "blogspot.com", "com.ua", "org.uk", "netlify.app")) {
            val bad = base.copy(domain = suffix, searchUrlTemplate = "https://$suffix/search?q={query}")
            assertTrue(RuleViolation.DOMAIN_INVALID in RuleValidator.validate(bad), "$suffix must be rejected")
            assertEquals(false, RuleValidator.hostMatchesDomain("evil.$suffix", suffix))
            assertEquals(false, RuleValidator.hostMatchesDomain(suffix, suffix))
        }
        assertTrue(RuleValidator.hostMatchesDomain("sub.mysite.github.io", "mysite.github.io"))
        assertEquals(false, RuleValidator.hostMatchesDomain("other.github.io", "mysite.github.io"))
    }
}
