package com.lirix.app.rules

import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tool of the lirix-rules repository (SPEC-RULES-HUB-01 §4.3, H7). Rule files are written here by
 * hand; the expected verdicts follow the spec's threat list, not the tool's output.
 */
class RulesCatalogTest {
    private val repo: File = Files.createTempDirectory("lirix-rules").toFile()

    @AfterTest fun cleanUp() { repo.deleteRecursively() }

    private fun write(path: String, text: String) = File(repo, path).apply { parentFile.mkdirs(); writeText(text) }

    private fun ruleText(
        domain: String = "lyrics.example.com", mode: String = "LYRICS", version: String = "1",
        template: String = "https://$domain/search?q={query}", checks: String = """[{"artist":"Echo Lane","title":"Rain"},{"artist":"Quiet Bells","title":"Harbour"}]""",
        extra: String = ""
    ) = """{"schemaVersion":2,"mode":"$mode","name":"Example","domain":"$domain","contentSelector":"div.song-text",
        "stripSelectors":[".ad"],"searchUrlTemplate":"$template","searchResultSelector":"a.result",
        "version":$version,"language":["en"],"checks":$checks$extra}"""

    private fun problems() = RulesCatalog.checkTree(repo).problems

    @Test
    fun a_proper_rule_passes_and_becomes_an_index_the_app_reads() {
        write("rules/lyrics.example.com/LYRICS.json", ruleText())
        write("rules/chords.example.org/CHORDS.json", ruleText(domain = "chords.example.org", mode = "CHORDS", version = "3"))
        val tree = RulesCatalog.checkTree(repo)
        assertEquals(emptyList(), tree.problems)
        val index = RulesCatalog.buildIndex(tree.rules, generatedAt = 1_763_400_000_000)
        val parsed = RulesHubClient.parseIndex(index, appVersionCode = 22) as HubResult.Ok
        assertEquals(listOf("chords.example.org/CHORDS", "lyrics.example.com/LYRICS"), parsed.value.entries.map { it.hubId })
        assertEquals(0, parsed.value.hidden)
        val lyrics = parsed.value.entries.last()
        assertEquals(1, lyrics.version)
        assertEquals(RulesCatalog.DEFAULT_MIN_APP, lyrics.minAppVersionCode)
        assertEquals(listOf("en"), lyrics.language)
        assertEquals(RulesHubClient.sha256Hex(File(repo, "rules/lyrics.example.com/LYRICS.json").readBytes()), lyrics.sha256)
        assertEquals(emptyList(), RulesCatalog.checkIndex(tree.rules, index))
    }

    @Test
    fun dangerous_or_sloppy_rules_are_refused() {
        write("rules/a.example.com/LYRICS.json", ruleText(domain = "a.example.com", template = "https://192.168.0.1/s?q={query}"))
        write("rules/b.example.com/LYRICS.json", ruleText(domain = "b.example.com", template = "https://other.example.net/s?q={query}"))
        write("rules/c.example.com/LYRICS.json", ruleText(domain = "c.example.com", extra = ""","headers":{"Cookie":"x"}"""))
        write("rules/d.example.com/LYRICS.json", ruleText(domain = "d.example.com", checks = """[{"artist":"Only","title":"One"}]"""))
        write("rules/e.example.com/LYRICS.json", ruleText(domain = "e.example.com", version = "0"))
        write("rules/f.example.com/CHORDS.json", ruleText(domain = "f.example.com", mode = "LYRICS"))
        write("rules/g.example.com/notes.txt", "hello")
        val found = problems()
        fun about(path: String) = found.filter { it.startsWith(path) }
        assertTrue(about("rules/a.example.com").isNotEmpty(), "IP address in the search template")
        assertTrue(about("rules/b.example.com").isNotEmpty(), "search on another site")
        assertTrue(about("rules/c.example.com").isNotEmpty(), "own headers")
        assertTrue(about("rules/d.example.com").isNotEmpty(), "one check song")
        assertTrue(about("rules/e.example.com").isNotEmpty(), "version 0")
        assertTrue(about("rules/f.example.com").isNotEmpty(), "file name and mode disagree")
        assertTrue(about("rules/g.example.com").isNotEmpty(), "a file that is not a rule")
    }

    @Test
    fun an_index_that_does_not_match_the_rules_is_refused() {
        write("rules/lyrics.example.com/LYRICS.json", ruleText())
        val tree = RulesCatalog.checkTree(repo)
        val index = RulesCatalog.buildIndex(tree.rules, 1)
        write("rules/lyrics.example.com/LYRICS.json", ruleText(version = "2"))
        val changed = RulesCatalog.checkTree(repo)
        assertTrue(RulesCatalog.checkIndex(changed.rules, index).isNotEmpty())
        assertTrue(RulesCatalog.checkIndex(changed.rules, "{}").isNotEmpty())
    }

    @Test
    fun a_changed_rule_must_raise_its_version() {
        write("rules/lyrics.example.com/LYRICS.json", ruleText(version = "2"))
        val base = RulesCatalog.checkTree(repo)
        write("rules/lyrics.example.com/LYRICS.json", ruleText(version = "2", template = "https://lyrics.example.com/find?q={query}"))
        assertTrue(RulesCatalog.checkVersions(base, RulesCatalog.checkTree(repo)).isNotEmpty())
        write("rules/lyrics.example.com/LYRICS.json", ruleText(version = "3", template = "https://lyrics.example.com/find?q={query}"))
        assertEquals(emptyList(), RulesCatalog.checkVersions(base, RulesCatalog.checkTree(repo)))
    }

    @Test
    fun the_signature_is_what_the_app_verifies() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val index = "{\"schemaVersion\":1,\"generatedAt\":1,\"rules\":[]}\n".toByteArray()
        val sig = RulesCatalog.sign(index, pair.private.encoded).toByteArray()
        val pub = Base64.getEncoder().encodeToString(pair.public.encoded)
        val otherPub = Base64.getEncoder().encodeToString(other.public.encoded)
        assertTrue(RulesHubClient.verify(index, sig, listOf(pair.public)))
        assertTrue(RulesCatalog.verify(index, sig, listOf(otherPub, pub)), "a second key allows rotation")
        assertFalse(RulesCatalog.verify(index, sig, listOf(otherPub)))
        assertFalse(RulesCatalog.verify(index + ' '.code.toByte(), sig, listOf(pub)), "one byte more")
        assertFalse(RulesCatalog.verify(index, sig, emptyList()))
    }
}
