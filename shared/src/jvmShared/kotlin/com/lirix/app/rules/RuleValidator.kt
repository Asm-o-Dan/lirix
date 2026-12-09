package com.lirix.app.rules

import java.net.IDN
import java.net.URI
import java.util.Locale

/**
 * A site rule as data, before it is trusted. Spec: .sdd/specs/lyrics-engine/rules_hub_v1.md §4.3.
 * Every field may come from a stranger (a shared file, the rules hub).
 */
data class RuleDraft(
    val domain: String,
    val name: String,
    val mode: String,
    val contentSelector: String,
    val stripSelectors: List<String> = emptyList(),
    val chordsSelector: String? = null,
    val searchUrlTemplate: String? = null,
    val searchResultSelector: String? = null,
    val headers: Map<String, String> = emptyMap()
)

enum class RuleViolation {
    DOMAIN_INVALID, DOMAIN_LOCAL_OR_IP,
    NAME_INVALID, NAME_HIDDEN_CHARACTERS,
    MODE_UNKNOWN,
    SELECTOR_EMPTY, SELECTOR_TOO_LONG, SELECTOR_TOO_DEEP, SELECTOR_UNSAFE, TOO_MANY_STRIP_SELECTORS,
    TEMPLATE_MISSING, TEMPLATE_NOT_HTTPS, TEMPLATE_BAD_URL, TEMPLATE_CREDENTIALS, TEMPLATE_PORT,
    TEMPLATE_IP_OR_LOCAL, TEMPLATE_FOREIGN_HOST, TEMPLATE_PLACEHOLDER, TEMPLATE_TOO_LONG,
    HEADERS_NOT_ALLOWED, HEADER_FORBIDDEN, HEADER_INJECTION
}

/**
 * One validator for the app's import and the rules hub's CI (threats T1–T4 of the spec).
 * It only reads strings: no network, no DOM. The CI's verdict is never trusted by the app,
 * which runs the same checks again.
 */
object RuleValidator {
    val MODES = setOf("LYRICS", "SYNCED", "CHORDS", "MIXED", "TRANSLATION")
    const val MAX_NAME = 60
    const val MAX_SELECTOR = 500
    const val MAX_SELECTOR_PARTS = 12
    const val MAX_STRIP_SELECTORS = 20
    const val MAX_TEMPLATE = 500
    private val PLACEHOLDERS = setOf("{query}", "{artist}", "{title}")

    private val DOMAIN = Regex("""^(?=.{1,253}$)[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$""")
    private val IPV4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    private val LOCAL_SUFFIXES = listOf(".local", ".localhost", ".internal", ".lan", ".home", ".arpa", ".onion")
    private val PUBLIC_SUFFIXES = setOf(
        // Multi-label registry suffixes
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "net.uk", "sch.uk", "ltd.uk", "plc.uk",
        "com.au", "net.au", "org.au", "edu.au", "gov.au",
        "co.nz", "org.nz", "net.nz",
        "co.jp", "or.jp", "ne.jp", "ac.jp", "go.jp",
        "co.kr", "or.kr", "ne.kr",
        "co.in", "org.in", "net.in", "gov.in",
        "com.br", "org.br", "net.br",
        "com.ar", "com.mx", "co.za", "co.il", "org.il", "com.tr", "org.tr",
        "com.tw", "com.hk", "com.sg", "com.my", "co.th", "com.vn", "co.id", "com.ph",
        "com.ru", "net.ru", "org.ru", "pp.ru", "msk.ru", "spb.ru",
        "com.ua", "org.ua", "net.ua", "co.ua", "kiev.ua", "kyiv.ua",
        "com.by", "com.kz",
        "com.cn", "net.cn", "org.cn",
        "com.es", "com.pl", "co.it",
        "eu.org", "uk.com", "us.com", "de.com", "ru.com", "eu.com", "co.com",
        // Shared hosting / PaaS public suffixes
        "github.io", "gitlab.io", "bitbucket.io", "github.dev",
        "pages.dev", "workers.dev", "netlify.app", "vercel.app",
        "herokuapp.com", "onrender.com", "fly.dev", "railway.app",
        "web.app", "firebaseapp.com", "appspot.com",
        "blogspot.com", "wordpress.com", "tumblr.com", "wixsite.com", "webflow.io",
        "azurewebsites.net", "cloudfront.net", "s3.amazonaws.com"
    )
    private val SAFE_SELECTOR = Regex("""^[a-zA-Z0-9_\-.#:,>+~\s=*"'\[\]()^$/|]+$""")
    private val DANGEROUS_IN_SELECTOR = listOf(
        "javascript:", "vbscript:", "data:", "file:", "content:", "intent:", "expression(", "url(", "eval(", "<", "@import"
    )
    private val FORBIDDEN_HEADERS = setOf("cookie", "set-cookie", "authorization", "proxy-authorization", "host", "referer", "origin")
    private val PLACEHOLDER = Regex("""\{[^}]*\}""")

    /** [forHub]: rules from the hub carry no headers of their own (spec §4.1). */
    fun validate(rule: RuleDraft, forHub: Boolean = false): List<RuleViolation> {
        val found = linkedSetOf<RuleViolation>()
        val domain = normalizeDomain(rule.domain)
        when {
            domain == null -> found += RuleViolation.DOMAIN_INVALID
            isLocalOrIp(domain) -> found += RuleViolation.DOMAIN_LOCAL_OR_IP
            !DOMAIN.matches(domain) || isPublicSuffix(domain) -> found += RuleViolation.DOMAIN_INVALID
        }

        val name = rule.name.trim()
        if (name.isEmpty() || name.length > MAX_NAME || name.contains('<') || name.contains('>')) found += RuleViolation.NAME_INVALID
        if (hasHiddenCharacters(rule.name)) found += RuleViolation.NAME_HIDDEN_CHARACTERS

        if (rule.mode.uppercase(Locale.ROOT) !in MODES) found += RuleViolation.MODE_UNKNOWN

        if (rule.contentSelector.isBlank()) found += RuleViolation.SELECTOR_EMPTY
        if (rule.stripSelectors.size > MAX_STRIP_SELECTORS) found += RuleViolation.TOO_MANY_STRIP_SELECTORS
        (listOf(rule.contentSelector) + rule.stripSelectors + listOfNotNull(rule.chordsSelector, rule.searchResultSelector))
            .filter { it.isNotBlank() }
            .forEach { found += selectorViolations(it) }

        val template = rule.searchUrlTemplate?.trim().orEmpty()
        // A local draft may still lack its search; a hub rule must be complete.
        if (template.isEmpty()) { if (forHub) found += RuleViolation.TEMPLATE_MISSING }
        else if (domain != null) found += templateViolations(template, domain)

        if (forHub && rule.headers.isNotEmpty()) found += RuleViolation.HEADERS_NOT_ALLOWED
        rule.headers.forEach { (key, value) ->
            if (key.trim().lowercase(Locale.ROOT) in FORBIDDEN_HEADERS) found += RuleViolation.HEADER_FORBIDDEN
            if (listOf(key, value).any { it.contains('\r') || it.contains('\n') || hasHiddenCharacters(it) }) found += RuleViolation.HEADER_INJECTION
        }
        return found.toList()
    }

    /** Lower case, punycode, without scheme/path/port/"www."; null when it is not a host name at all. */
    fun normalizeDomain(raw: String): String? {
        val trimmed = raw.trim().lowercase(Locale.ROOT)
        if (trimmed.isEmpty() || trimmed.contains("://") || trimmed.any { it == '/' || it == ':' || it == '@' || it.isWhitespace() }) return null
        val ascii = runCatching { IDN.toASCII(trimmed.trimEnd('.'), IDN.USE_STD3_ASCII_RULES) }.getOrNull() ?: return null
        return ascii.removePrefix("www.")
    }

    /** Returns true when [rawHost] is a single-label TLD or a known multi-label public suffix. */
    fun isPublicSuffix(rawHost: String): Boolean {
        val host = normalizeDomain(rawHost) ?: return false
        return !host.contains('.') || host in PUBLIC_SUFFIXES
    }

    /**
     * Returns true when [host] equals [domain] or is its subdomain, never matching
     * a bare public suffix (e.g. `co.uk`, `github.io`).
     */
    fun hostMatchesDomain(host: String, domain: String): Boolean {
        val h = normalizeDomain(host) ?: return false
        val d = normalizeDomain(domain) ?: return false
        if (d.isBlank() || isPublicSuffix(d)) return false
        return h == d || h.endsWith(".$d")
    }

    private fun isLocalOrIp(host: String): Boolean =
        host == "localhost" || IPV4.matches(host) || host.contains(':') || LOCAL_SUFFIXES.any { host.endsWith(it) } || !host.contains('.')

    private fun selectorViolations(selector: String): List<RuleViolation> {
        val out = mutableListOf<RuleViolation>()
        if (selector.length > MAX_SELECTOR) out += RuleViolation.SELECTOR_TOO_LONG
        val lower = selector.lowercase(Locale.ROOT)
        if (DANGEROUS_IN_SELECTOR.any { lower.contains(it) } || !SAFE_SELECTOR.matches(selector) || hasHiddenCharacters(selector)) {
            out += RuleViolation.SELECTOR_UNSAFE
        }
        // Compound parts across all comma-separated alternatives: a cheap bound on matching work.
        val parts = selector.split(',').sumOf { alt -> alt.trim().split(Regex("""\s*[>+~]\s*|\s+""")).count { it.isNotBlank() } }
        if (parts > MAX_SELECTOR_PARTS) out += RuleViolation.SELECTOR_TOO_DEEP
        return out
    }

    private fun templateViolations(template: String, domain: String): List<RuleViolation> {
        if (template.length > MAX_TEMPLATE) return listOf(RuleViolation.TEMPLATE_TOO_LONG)
        if (hasHiddenCharacters(template) || template.any { it.isWhitespace() }) return listOf(RuleViolation.TEMPLATE_BAD_URL)
        val placeholders = PLACEHOLDER.findAll(template).map { it.value }.toList()
        if (placeholders.isEmpty() || placeholders.any { it !in PLACEHOLDERS }) return listOf(RuleViolation.TEMPLATE_PLACEHOLDER)
        if (!template.lowercase(Locale.ROOT).startsWith("https://")) return listOf(RuleViolation.TEMPLATE_NOT_HTTPS)
        val filled = PLACEHOLDER.replace(template, "x")
        // An internationalised host (тексты.рф) is parsed in its punycode form; anything with
        // credentials or a port keeps its raw form so those checks below still see it.
        val authority = filled.substring(8).takeWhile { it != '/' && it != '?' && it != '#' }
        val asciiAuthority = if (authority.any { it.code > 127 } && authority.none { it == '@' || it == ':' || it == '[' }) {
            runCatching { IDN.toASCII(authority.lowercase(Locale.ROOT), IDN.USE_STD3_ASCII_RULES) }.getOrNull()
                ?: return listOf(RuleViolation.TEMPLATE_BAD_URL)
        } else authority
        val uri = runCatching { URI("https://" + asciiAuthority + filled.substring(8 + authority.length)) }.getOrNull()
            ?: return listOf(RuleViolation.TEMPLATE_BAD_URL)
        if (uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) return listOf(RuleViolation.TEMPLATE_CREDENTIALS)
        if (uri.port != -1 && uri.port != 443) return listOf(RuleViolation.TEMPLATE_PORT)
        if (uri.rawFragment != null) return listOf(RuleViolation.TEMPLATE_BAD_URL)
        val rawHost = uri.host ?: return listOf(RuleViolation.TEMPLATE_BAD_URL)
        val host = runCatching { IDN.toASCII(rawHost.lowercase(Locale.ROOT).trimEnd('.')) }.getOrNull() ?: return listOf(RuleViolation.TEMPLATE_BAD_URL)
        if (rawHost.startsWith('[') || isLocalOrIp(host)) return listOf(RuleViolation.TEMPLATE_IP_OR_LOCAL)
        if (!hostMatchesDomain(host, domain)) return listOf(RuleViolation.TEMPLATE_FOREIGN_HOST)
        return emptyList()
    }

    /** Control characters and the invisible direction marks used to disguise text (Trojan Source). */
    fun hasHiddenCharacters(text: String): Boolean = text.any { c ->
        (Character.isISOControl(c) && c != '\t') ||
            c in '‪'..'‮' || c in '⁦'..'⁩' || c == '‎' || c == '‏' || c == '؜' ||
            c == '​' || c == '‌' || c == '‍' || c == '﻿'
    }
}
