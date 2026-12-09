package com.lirix.app.ui

import android.content.Context
import android.widget.Toast
import com.lirix.app.R
import com.lirix.app.feature.blacklist.BlacklistMatcher
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.service.MediaIngressFilter
import com.lirix.app.storage.blacklist.BlacklistRuleEntity
import kotlinx.coroutines.withTimeoutOrNull
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.feature.lyrics.RuleUrlPolicy
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import timber.log.Timber
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

/** Why a site was not turned into a working rule after a binding. */
enum class AutoRuleFailure { NO_SEARCH, SONG_NOT_FOUND, DIFFERENT_TEXT, SITE_BLOCKED, FAILED, ONLY_THIS_SONG }

/** Another song from the library, used to check that a rule is not tied to the taught song. */
data class RuleProbe(val track: TrackEntity, val knownText: String?)

enum class ProbeVerdict { PASSED, FAILED, INCONCLUSIVE }

sealed interface AutoRuleResult {
    /** [dynamic]: the site builds pages with scripts, the rule runs through the hidden renderer. */
    /**
     * [checkedOnAnotherSong] is false when no other song of the library could be found on the site:
     * the rule then rests on the taught song alone and the user is told so (AGENTS 7.4).
     */
    data class Activated(
        val rule: CustomLyricsRuleEntity,
        val dynamic: Boolean,
        val checkedOnAnotherSong: Boolean = false,
        /** The user had switched this site's rule off: it is updated but stays off (7.1). */
        val keptOff: Boolean = false
    ) : AutoRuleResult
    /** [draft] is null when the user already has a rule for this site and type: it is left as is. */
    data class NotActivated(val reason: AutoRuleFailure, val draft: CustomLyricsRuleEntity?) : AutoRuleResult
    data object Skipped : AutoRuleResult
}

/** Everything the rule needs, captured at the moment of binding (the screen closes right after). */
data class AutoRuleRequest(
    val domain: String,
    val contentSelector: String,
    val stripSelectors: List<String>,
    val contentType: TargetContentType,
    val track: TrackEntity,
    /** The text the user bound: the rule is accepted only if it finds the same text by itself. */
    val boundText: String,
    val visitedUrls: List<String>,
    val linkSelectorByPage: Map<String, String>,
    /** Rendered HTML of the song page, used only to find the site's own search form. */
    val pageHtml: String?,
    val pageUrl: String,
    /** Target language when [contentType] is [TargetContentType.TRANSLATION]. */
    val targetLanguage: String? = null
)

/**
 * Finds GET search forms of the site in a page and turns them into search URL templates.
 * Used when the user reached the song from a search engine and never searched on the site.
 */
object SearchFormDetector {
    private val TEXT_TYPES = setOf("", "text", "search")

    fun detect(html: String, pageUrl: String, domain: String): List<String> {
        val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return emptyList()
        return doc.select("form").mapNotNull { templateOf(it, pageUrl, domain) }.distinct()
    }

    private fun templateOf(form: Element, pageUrl: String, domain: String): String? {
        if (form.attr("method").equals("post", ignoreCase = true)) return null
        val inputs = form.select("input[name]").filter { it.attr("name").isNotBlank() }
        if (form.select("input[type=password]").isNotEmpty()) return null
        fun type(e: Element) = e.attr("type").lowercase(Locale.ROOT)
        val textual = inputs.filter { type(it) in TEXT_TYPES }
        val field = textual.firstOrNull { type(it) == "search" }
            ?: textual.firstOrNull { it.attr("name").lowercase(Locale.ROOT) in SearchTemplateDetector.SEARCH_PARAM_NAMES }
            ?: textual.singleOrNull()?.takeIf { looksLikeSearch(form) }
            ?: return null

        val action = form.absUrl("action").ifBlank { pageUrl }
        val uri = runCatching { URI(action) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (!RuleUrlPolicy.hostMatchesDomain(host, domain)) return null

        val params = mutableListOf<String>()
        // A GET form replaces the action's own query string with its fields.
        // Tokens and session ids are not part of a search: they would end up in exported and
        // published rules (review 2026-11-18), so only short, plain constants are kept.
        inputs.filter { type(it) == "hidden" && isPlainConstant(it.attr("name"), it.attr("value")) }.forEach {
            params += "${encode(it.attr("name"))}=${encode(it.attr("value"))}"
        }
        params += "${encode(field.attr("name"))}={query}"
        val template = "https://${uri.rawAuthority}${uri.rawPath.orEmpty().ifBlank { "/" }}?${params.joinToString("&")}"
        return template.takeIf { CustomRuleLyricsProvider.validateSearchTemplate(it, domain) == null }
    }

    private fun looksLikeSearch(form: Element): Boolean {
        if (form.attr("role").equals("search", ignoreCase = true)) return true
        val hint = "${form.className()} ${form.id()} ${form.attr("action")}".lowercase(Locale.ROOT)
        return SearchTemplateDetector.SEARCH_PATH_MARKERS.any { hint.contains(it) }
    }

    private val SECRET_NAME = Regex("""csrf|xsrf|token|nonce|session|sess|sid|auth|key|sign|hash|uid|user|captcha""", RegexOption.IGNORE_CASE)
    const val MAX_HIDDEN_VALUE = 24

    /** A hidden field worth repeating in every search: not secret-looking and not random-looking. */
    internal fun isPlainConstant(name: String, value: String): Boolean {
        if (SECRET_NAME.containsMatchIn(name)) return false
        if (value.length > MAX_HIDDEN_VALUE) return false
        // Long runs mixing letters and digits are ids or tokens, not search options.
        val compact = value.filter { !it.isWhitespace() }
        return !(compact.length >= 12 && compact.any { it.isDigit() } && compact.any { it.isLetter() })
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

/**
 * Turns a manual binding into a permanent site rule without asking the user anything
 * (owner request 2026-11-13). The binding itself is already saved and never depends on this
 * (AGENTS 7.3). A rule is switched on only when the real rule engine, starting from the track's
 * artist and title alone, arrives at the same text the user selected (AGENTS 7.4).
 */
object TeachAutoRule {
    const val MAX_ATTEMPTS = 3
    const val SAME_SONG_RATIO = 0.7

    /** Search templates to try, best first: the user's own site search, then the page's search forms. */
    fun candidates(request: AutoRuleRequest): List<Pair<String, String?>> {
        val track = request.track
        val queries = listOf(CustomRuleLyricsProvider.buildQuery(track), "${track.artist} ${track.title}".trim(), track.title, track.artist)
        val detected = SearchTemplateDetector.detect(request.visitedUrls, request.domain, queries)
        val fromNavigation = detected?.let { it.template to request.linkSelectorByPage[it.sourceUrl]?.takeIf { s -> s.isNotBlank() } }
        val fromForms = request.pageHtml
            ?.let { SearchFormDetector.detect(it, request.pageUrl, request.domain) }
            .orEmpty()
            .map { it to null as String? }
        return (listOfNotNull(fromNavigation) + fromForms).distinctBy { it.first }.take(MAX_ATTEMPTS)
    }

    /**
     * Common site-search addresses, tried after what the user's own navigation and the page's
     * forms suggest (owner request 2026-11-17: no manual template). A guess is accepted only when
     * the real engine finds the same text through it, and it is never stored as a draft.
     */
    fun guessedTemplates(request: AutoRuleRequest, known: Collection<String>): List<String> {
        val origin = runCatching { URI(request.pageUrl) }.getOrNull()
            ?.takeIf { it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrBlank() }
            ?.let { "https://${it.host.lowercase(Locale.ROOT)}" }
            ?.takeIf { RuleUrlPolicy.normalizeDomain(it.removePrefix("https://")) == RuleUrlPolicy.normalizeDomain(request.domain) }
            ?: "https://${request.domain}"
        return GUESSED_SEARCH_PATHS.map { origin + it }.filter { it !in known }
    }

    internal val GUESSED_SEARCH_PATHS = listOf(
        "/search?q={query}", "/search/?q={query}", "/?s={query}", "/search/{query}",
        "/search?query={query}", "/search.php?q={query}", "/index.php?do=search&subaction=search&story={query}"
    )

    /** True when [extracted] is essentially the text the user bound (same words, any layout). */
    fun sameSong(bound: String, extracted: String): Boolean = similarity(bound, extracted) >= SAME_SONG_RATIO

    /** Share of words two texts have in common, relative to the longer one (0..1). */
    fun similarity(first: String, second: String): Double {
        val a = words(first)
        val b = words(second)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val left = b.groupingBy { it }.eachCount().toMutableMap()
        var common = 0
        for (word in a) {
            val n = left[word] ?: 0
            if (n > 0) {
                common++
                left[word] = n - 1
            }
        }
        return common.toDouble() / maxOf(a.size, b.size)
    }

    const val MAX_PROBES = 3
    const val PROBE_MIN_LINES = 8
    /**
     * Share of word triples above which the answer for another song is the taught block again.
     * Single words are not used: two different songs share many common words (review 2026-11-18),
     * but almost no runs of three.
     */
    const val PROBE_MAX_OVERLAP = 0.5
    private const val PROBE_LIBRARY_SIZE = 300
    /** The whole background check, all searches and probes included. */
    const val SYNTHESIS_DEADLINE_MS = 120_000L

    /**
     * Picks up to [MAX_PROBES] other songs to try the rule on (owner request 2026-11-17): a rule
     * that only works for the taught song must not be switched on. Songs whose words are known
     * come first, then songs in the script of the taught text; [library] is most recent first.
     *
     * Their titles and artists go to the taught site, so only what is clearly a song is used
     * (review 2026-11-18): songs whose words were already found, or tracks of a known music
     * player. Blacklisted tracks, messenger voice notes and videos are never sent.
     */
    fun pickProbes(
        target: TrackEntity?,
        boundText: String,
        library: List<TrackEntity>,
        /** A rules hub entry has no taught text: its language decides instead. */
        cyrillic: Boolean = isMostlyCyrillic(boundText),
        blacklist: List<BlacklistRuleEntity> = emptyList()
    ): List<RuleProbe> {
        fun same(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)
        val targetTitle = target?.let { baseTitle(it.title) }
        return library.asSequence()
            .filter { target == null || (it.trackKey != target.trackKey && !(same(it.title, target.title) && same(it.artist, target.artist))) }
            // A live, remastered or covered version has the taught words and would look like a broken rule.
            .filter { targetTitle == null || baseTitle(it.title) != targetTitle }
            // Only songs that automatic lookup itself would search for; an unknown artist cannot be checked.
            .filter { !com.lirix.app.analytics.WrappedStatsEngine.isUnknownArtist(it.artist) && it.title.isNotBlank() }
            .filter { com.lirix.app.feature.lyrics.AutomaticLookupEligibility.isEligible(it.title, it.artist) }
            .filter { !BlacklistMatcher.isBlacklisted(it.title, it.artist, it.sourcePackage, blacklist) }
            .filter { knownWords(it) != null || MediaIngressFilter.isKnownMusicPlayer(it.sourcePackage) }
            .distinctBy { it.title.trim().lowercase(Locale.ROOT) + "|" + it.artist.trim().lowercase(Locale.ROOT) }
            .map { RuleProbe(it, knownWords(it)) }
            .toList()
            .sortedWith(compareBy<RuleProbe>({ it.knownText == null }, { isMostlyCyrillic(it.knownText ?: (it.track.artist + " " + it.track.title)) != cyrillic }))
            .take(MAX_PROBES)
    }

    private fun knownWords(track: TrackEntity): String? =
        track.plainLyrics?.takeIf { it.isNotBlank() }
            ?: track.syncedLyrics?.takeIf { it.isNotBlank() }?.let { CustomRuleLyricsProvider.syncedToPlain(it) }?.takeIf { it.isNotBlank() }

    private val VERSION_NOTE = Regex("""\s*[(\[][^)\]]*[)\]]""")

    /** The title without "(Live)", "[Remastered]" or " - Acoustic": versions of one song share it. */
    internal fun baseTitle(title: String): String =
        title.replace(VERSION_NOTE, " ").substringBefore(" - ").lowercase(Locale.ROOT).replace('ё', 'е')
            .split(Regex("""[^\p{L}\p{Nd}]+""")).filter { it.isNotBlank() }.joinToString(" ")

    /**
     * Share of the shorter text's word triples that also occur in the other text (0..1). The same
     * block shown on two pages scores near 1; two different songs, even full of the same common
     * words, score near 0. Texts of fewer than three words fall back to [similarity].
     */
    fun blockOverlap(first: String, second: String): Double {
        fun triples(text: String) = words(text).windowed(3).map { it.joinToString(" ") }.toSet()
        val a = triples(first)
        val b = triples(second)
        if (a.isEmpty() || b.isEmpty()) return similarity(first, second)
        return a.count { it in b }.toDouble() / minOf(a.size, b.size)
    }

    /** Words to compare in [mode]: time tags of a synced text are not words. */
    private fun comparable(mode: String, raw: String) =
        if (mode.equals("SYNCED", ignoreCase = true)) CustomRuleLyricsProvider.syncedToPlain(raw) else raw

    private fun isMostlyCyrillic(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        return letters.count { it in 'Ѐ'..'ӿ' } * 2 > letters.length
    }

    /**
     * Judges the rule's answer for another song. Only a confident match counts; for lyrics with a
     * known text it must be that text, otherwise it must look like a song of its own.
     */
    fun judgeProbe(mode: String, taughtText: String, probe: RuleProbe, outcome: RuleOutcome): ProbeVerdict {
        if (outcome !is RuleOutcome.Success) {
            return if (outcome is RuleOutcome.SelectorNotMatched || outcome is RuleOutcome.EmptyContent) ProbeVerdict.FAILED
            else ProbeVerdict.INCONCLUSIVE
        }
        val text = comparable(mode, outcome.text)
        if (taughtText.isNotBlank() && blockOverlap(comparable(mode, taughtText), text) > PROBE_MAX_OVERLAP) return ProbeVerdict.FAILED
        val known = probe.knownText
        if (known != null && !mode.equals("CHORDS", ignoreCase = true) && !mode.equals("TRANSLATION", ignoreCase = true)) {
            return if (sameSong(known, text)) ProbeVerdict.PASSED else ProbeVerdict.FAILED
        }
        return if (text.lines().count { it.isNotBlank() } >= PROBE_MIN_LINES) ProbeVerdict.PASSED else ProbeVerdict.FAILED
    }

    private fun words(text: String): List<String> =
        text.lowercase(Locale.ROOT).replace('ё', 'е').split(Regex("""[^\p{L}\p{Nd}#]+""")).filter { it.isNotBlank() }

    /**
     * @param existing rules already stored for the request's domain.
     * @param check runs the real engine for a draft rule and the request's track.
     */
    suspend fun synthesize(
        request: AutoRuleRequest,
        existing: List<CustomLyricsRuleEntity>,
        now: Long = System.currentTimeMillis(),
        probes: List<RuleProbe> = emptyList(),
        checkProbe: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome = { _, _ -> RuleOutcome.Cancelled },
        check: suspend (CustomLyricsRuleEntity) -> RuleOutcome
    ): AutoRuleResult {
        if (request.domain.isBlank() || request.contentSelector.isBlank() || request.boundText.isBlank()) {
            return AutoRuleResult.Skipped
        }
        val mode = request.contentType.ruleMode
        val ruleLang = request.targetLanguage?.takeIf { request.contentType == TargetContentType.TRANSLATION }
        val previous = existing.firstOrNull {
            val parsed = CustomRuleLyricsProvider.parseConfig(it.ruleJson, it.domain, it.name)
            parsed.mode.equals(mode, ignoreCase = true) && (ruleLang == null || parsed.targetLanguage == ruleLang)
        }

        fun build(template: String?, linkSelector: String?, outcome: RuleOutcome?) = TeachRuleFactory.buildRule(
            id = previous?.id ?: TeachRuleFactory.newRuleId(request.domain),
            domain = request.domain,
            contentSelector = request.contentSelector,
            stripSelectors = request.stripSelectors,
            contentType = request.contentType,
            searchTemplate = template,
            resultSelector = linkSelector,
            activate = outcome != null,
            now = now,
            renderTimeoutMs = TeachRuleFactory.renderTimeoutFor(outcome),
            targetLanguage = ruleLang
        )

        val candidates = candidates(request)
        val guesses = guessedTemplates(request, candidates.map { it.first }).map { it to null as String? }
        var failure: AutoRuleFailure? = null
        for ((index, attempt) in (candidates + guesses).withIndex()) {
            val (template, linkSelector) = attempt
            val outcome = check(build(template, linkSelector, null))
            if (outcome == RuleOutcome.Cancelled) return AutoRuleResult.Skipped
            if (outcome is RuleOutcome.Success && sameSong(comparable(mode, request.boundText), comparable(mode, outcome.text))) {
                // One more song: a rule that works only for the taught one is not switched on.
                val verdict = probeVerdict(probes, mode, outcome.text) { checkProbe(build(template, linkSelector, null), it) }
                    ?: return AutoRuleResult.Skipped
                if (verdict == ProbeVerdict.FAILED) {
                    val draft = if (previous == null) build(template, linkSelector, null) else null
                    return AutoRuleResult.NotActivated(AutoRuleFailure.ONLY_THIS_SONG, draft)
                }
                val keptOff = previous != null && com.lirix.app.ui.rules.SiteRules.rowOf(previous).state == com.lirix.app.ui.rules.SiteRuleState.OFF
                val rule = build(template, linkSelector, outcome).let {
                    if (previous == null) it else it.copy(createdAt = previous.createdAt, priority = previous.priority, isEnabled = !keptOff)
                }
                return AutoRuleResult.Activated(rule, dynamic = outcome.usedWebView, checkedOnAnotherSong = verdict == ProbeVerdict.PASSED, keptOff = keptOff)
            }
            // The first candidate comes from what the user did, so its failure is the one to report.
            // A failed guess says nothing about the site: without a real candidate it stays NO_SEARCH.
            if (failure == null && index < candidates.size) failure = failureOf(outcome)
        }
        val reason = failure ?: AutoRuleFailure.NO_SEARCH
        // A rule the user already has is never replaced by an unchecked draft (AGENTS 7.1).
        val draft = if (previous == null) build(candidates.firstOrNull()?.first, candidates.firstOrNull()?.second, null) else null
        return AutoRuleResult.NotActivated(reason, draft)
    }

    /**
     * Tries [probes] in order (review 2026-11-18). A wrong text for another song decides at once.
     * A page without the content block does not: one instrumental must not sink a good rule, so
     * the next song is tried, and the rule fails only if no song confirms it. Songs missing on the
     * site say nothing. Null when the work was cancelled.
     */
    internal suspend fun probeVerdict(
        probes: List<RuleProbe>,
        mode: String,
        taughtText: String,
        run: suspend (TrackEntity) -> RuleOutcome
    ): ProbeVerdict? {
        var missingBlock = false
        for (probe in probes) {
            val outcome = run(probe.track)
            if (outcome == RuleOutcome.Cancelled) return null
            when (judgeProbe(mode, taughtText, probe, outcome)) {
                ProbeVerdict.PASSED -> return ProbeVerdict.PASSED
                ProbeVerdict.FAILED ->
                    if (outcome is RuleOutcome.Success) return ProbeVerdict.FAILED else missingBlock = true
                ProbeVerdict.INCONCLUSIVE -> Unit
            }
        }
        return if (missingBlock) ProbeVerdict.FAILED else ProbeVerdict.INCONCLUSIVE
    }

    /**
     * True when the rule [synthesize] started from is still the one stored: the check can take a
     * minute, and an edit, switch-off or new rule the user made meanwhile wins (AGENTS 7.1).
     */
    fun unchangedSince(
        before: List<CustomLyricsRuleEntity>,
        after: List<CustomLyricsRuleEntity>,
        mode: String,
        targetLanguage: String? = null
    ): Boolean {
        fun ofMode(rules: List<CustomLyricsRuleEntity>) = rules.firstOrNull {
            val parsed = CustomRuleLyricsProvider.parseConfig(it.ruleJson, it.domain, it.name)
            parsed.mode.equals(mode, ignoreCase = true) && (targetLanguage == null || parsed.targetLanguage == targetLanguage)
        }?.let { Triple(it.id, it.updatedAt, it.isEnabled) to it.ruleJson }
        return ofMode(before) == ofMode(after)
    }

    private fun failureOf(outcome: RuleOutcome): AutoRuleFailure = when (outcome) {
        is RuleOutcome.Success -> AutoRuleFailure.DIFFERENT_TEXT
        is RuleOutcome.NotFound, is RuleOutcome.LowConfidence, is RuleOutcome.AmbiguousMatch -> AutoRuleFailure.SONG_NOT_FOUND
        is RuleOutcome.Blocked -> AutoRuleFailure.SITE_BLOCKED
        else -> AutoRuleFailure.FAILED
    }

    // --- Android glue: outlives the TeachMode screen, which closes right after the binding ---

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val running = HashMap<String, Job>()

    /** Starts the synthesis in the background and reports the result with a toast. Main thread. */
    fun launch(
        context: Context,
        db: AppDatabase,
        request: AutoRuleRequest,
        onRuleSaved: (CustomLyricsRuleEntity) -> Unit = {},
        textSaved: Boolean = true
    ) {
        val appContext = context.applicationContext
        // Said before anything is sent: other songs of the library are searched on this site.
        Toast.makeText(appContext, appContext.getString(R.string.teach_auto_rule_started, request.domain), Toast.LENGTH_LONG).show()
        val key = "${request.domain}|${request.contentType}|${request.targetLanguage.orEmpty()}"
        running.remove(key)?.cancel()
        running[key] = scope.launch {
            try {
                val result = run(appContext, db, request)
                val saved = (result as? AutoRuleResult.Activated)?.rule ?: (result as? AutoRuleResult.NotActivated)?.draft
                saved?.let(onRuleSaved)
                messageFor(result, textSaved)?.let { Toast.makeText(appContext, appContext.getString(it, request.domain), Toast.LENGTH_LONG).show() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "TeachMode: automatic rule was not created")
            } finally {
                if (running[key] == coroutineContext[Job]) running.remove(key)
            }
        }
    }

    suspend fun run(appContext: Context, db: AppDatabase, request: AutoRuleRequest): AutoRuleResult {
        val existing = withContext(Dispatchers.IO) { db.lyricsDao().getRulesForDomain(request.domain) }
        val library = withContext(Dispatchers.IO) { db.musicDao().getRecentTracks(PROBE_LIBRARY_SIZE) }
        val blacklist = withContext(Dispatchers.IO) { runCatching { db.blacklistDao().getActiveRules() }.getOrDefault(emptyList()) }
        val probes = pickProbes(request.track, request.boundText, library, blacklist = blacklist)
        fun engine(draft: CustomLyricsRuleEntity) =
            CustomRuleLyricsProvider(draft, explicitRenderer = RuleWebViewRenderer(appContext, request.domain))
        val result = withTimeoutOrNull(SYNTHESIS_DEADLINE_MS) {
            synthesize(
                request, existing,
                probes = probes,
                checkProbe = { draft, track -> engine(draft).resolve(track, allowDraft = true) }
            ) { draft -> engine(draft).resolve(request.track, allowDraft = true) }
        } ?: return AutoRuleResult.NotActivated(AutoRuleFailure.FAILED, null)
        val toSave = (result as? AutoRuleResult.Activated)?.rule ?: (result as? AutoRuleResult.NotActivated)?.draft
            ?: return result
        val saved = withContext(Dispatchers.IO) {
            val now = db.lyricsDao().getRulesForDomain(request.domain)
            val ruleLang = request.targetLanguage?.takeIf { request.contentType == TargetContentType.TRANSLATION }
            if (unchangedSince(existing, now, request.contentType.ruleMode, ruleLang)) { db.lyricsDao().saveRule(toSave); true } else false
        }
        return if (saved) result else AutoRuleResult.Skipped
    }

    private fun messageFor(result: AutoRuleResult, textSaved: Boolean): Int? = when (result) {
        is AutoRuleResult.Activated -> when {
            result.keptOff -> R.string.teach_auto_rule_kept_off
            !result.checkedOnAnotherSong -> R.string.teach_auto_rule_on_unchecked
            result.dynamic -> R.string.teach_auto_rule_on_dynamic
            else -> R.string.teach_auto_rule_on
        }
        is AutoRuleResult.NotActivated -> if (!textSaved) when (result.reason) {
            AutoRuleFailure.NO_SEARCH -> R.string.teach_rule_only_no_search
            AutoRuleFailure.ONLY_THIS_SONG -> R.string.teach_rule_only_one_song
            else -> R.string.teach_rule_only_failed
        } else when (result.reason) {
            AutoRuleFailure.ONLY_THIS_SONG -> R.string.teach_auto_rule_one_song
            AutoRuleFailure.NO_SEARCH -> R.string.teach_auto_rule_no_search
            AutoRuleFailure.SONG_NOT_FOUND, AutoRuleFailure.DIFFERENT_TEXT -> R.string.teach_auto_rule_not_found
            AutoRuleFailure.SITE_BLOCKED -> R.string.teach_auto_rule_blocked
            AutoRuleFailure.FAILED -> R.string.teach_auto_rule_failed
        }
        AutoRuleResult.Skipped -> null
    }
}

/**
 * Looks up a song translation across active user-taught `TRANSLATION` site rules matching
 * [language] (ROADMAP A1). Returns null when no rule matches so built-in providers run as usual.
 */
object CustomRuleTranslationLookup {
    suspend fun find(
        db: AppDatabase,
        title: String,
        artist: String,
        language: String,
        resolveRule: suspend (CustomLyricsRuleEntity, TrackEntity) -> RuleOutcome = { rule, track ->
            CustomRuleLyricsProvider(rule).resolve(track)
        }
    ): com.lirix.app.translations.TranslationSearchResult? {
        val activeRules = withContext(Dispatchers.IO) { db.lyricsDao().getActiveRules() }
        val matching = activeRules.filter { rule ->
            val cfg = CustomRuleLyricsProvider.parseConfig(rule.ruleJson, rule.domain, rule.name)
            cfg.mode.equals("TRANSLATION", ignoreCase = true) &&
                (cfg.targetLanguage == null || cfg.targetLanguage.equals(language, ignoreCase = true))
        }
        if (matching.isEmpty()) return null
        val syntheticTrack = TrackEntity(
            trackKey = "translation-lookup",
            title = title,
            artist = artist,
            sourcePackage = "rule"
        )
        for (rule in matching) {
            val outcome = try {
                resolveRule(rule, syntheticTrack)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue
            }
            if (outcome is RuleOutcome.Success && outcome.text.isNotBlank()) {
                val doc = runCatching {
                    TeachTranslationParser.buildDocument(
                        selectedText = outcome.text,
                        trackTitle = title,
                        trackArtist = artist,
                        targetLanguage = language,
                        domain = rule.domain,
                        sourceUrl = outcome.songUrl
                    )
                }.getOrNull() ?: continue
                return com.lirix.app.translations.TranslationSearchResult.Found(doc)
            }
        }
        return null
    }
}
