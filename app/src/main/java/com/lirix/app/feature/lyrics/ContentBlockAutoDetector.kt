package com.lirix.app.feature.lyrics

import com.lirix.app.rules.RuleValidator
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.Normalizer
import java.util.Locale

/** Why [ContentBlockAutoDetector] refused to generate a rule for a page (SPEC-TEACH-H2-01, AGENTS 7.4). */
enum class AutoDetectRejection {
    EMPTY_PAGE,
    TITLE_MISMATCH,
    SONG_LIST_PAGE,
    BILINGUAL_AMBIGUOUS,
    COMMENTS_DOMINANT,
    NO_CHORDS_FOUND,
    NO_SYNCED_LRC_FOUND,
    UNSTABLE_SELECTOR,
    LOW_CONFIDENCE
}

/** Result of inspecting one song page with [ContentBlockAutoDetector] (pure Jsoup, zero network). */
sealed interface ContentBlockDetection {
    data class Detected(
        val contentSelector: String,
        val stripSelectors: List<String>,
        val mode: String,
        val extractedText: String,
        val confidence: Float,
        val lineCount: Int,
        val chordLineRatio: Float = 0f
    ) : ContentBlockDetection

    data class Rejected(
        val reason: AutoDetectRejection,
        val detail: String = ""
    ) : ContentBlockDetection
}

/**
 * Pure Jsoup auto-detector for Teach Mode rules (ROADMAP Н2, SPEC-TEACH-H2-01).
 *
 * Scores candidate containers by line rhythm/density, link density, heading alignment, chord
 * density (`CHORDS`) or LRC validity (`SYNCED`), synthesizes a page-resilient CSS selector
 * (attribute/class/parent-anchor, never positional `:nth-child`), identifies nested noise blocks
 * to strip, and declines with a typed [AutoDetectRejection] on non-song or ambiguous pages.
 */
object ContentBlockAutoDetector {

    private const val MIN_LYRICS_LINES = 4
    private const val MIN_CHORD_LINES = 3
    private const val MIN_CHORD_LINE_RATIO = 0.15f
    private const val MAX_LINK_TEXT_RATIO = 0.45f
    private const val MAX_LINK_LINE_RATIO = 0.50f
    private const val MIN_CONFIDENCE = 0.55f
    private const val MAX_MEDIAN_LINE_LENGTH = 110
    private const val MAX_AVG_LINE_LENGTH = 120.0

    private val SUPPORTED_MODES = setOf("LYRICS", "CHORDS", "SYNCED", "TRANSLATION")
    private val CHROME_TAGS = setOf("nav", "header", "footer", "aside", "form", "menu", "script", "style", "noscript", "svg", "iframe", "template")
    private val CANDIDATE_TAGS = setOf("pre", "div", "article", "section", "blockquote", "p", "td")

    private val COMMENT_TOKENS = setOf(
        "comment", "comments", "commentlist", "disqus", "reply", "replies",
        "review", "reviews", "discussion", "forum", "feedback", "guestbook"
    )
    private val NOISE_TOKENS = setOf(
        "ad", "ads", "adv", "advert", "advertisement", "banner", "sponsor", "sponsored",
        "promo", "sidebar", "ringtone", "share", "social", "noprint", "submit", "correction",
        "corrections", "button", "btn", "related", "recommend", "recommended", "similar",
        "popular", "trending", "breadcrumb", "breadcrumbs", "pagination", "pager", "menu",
        "nav", "navbar", "footer", "header", "cookie", "modal", "popup", "tooltip", "tip",
        "widget", "meta", "credit", "credits", "copyright", "smt", "inread", "outbrain", "taboola"
    )
    private val GENERIC_WRAPPER_IDS = setOf(
        "container", "content", "main", "app", "root", "page", "wrapper", "wrap", "body", "layout", "site"
    )
    private val UTILITY_CLASSES = setOf(
        "text-center", "text-left", "text-right", "clearfix", "hidden-xs", "hidden-sm",
        "hidden-md", "hidden-lg", "container", "row", "pull-left", "pull-right", "d-flex", "flex"
    )
    private val SEMANTIC_DATA_KEYS = listOf("lyrics", "text", "chords", "song", "content", "translation", "lrc", "podbor")
    private val ORIGINAL_COL_TOKENS = setOf("orig", "original", "source", "src")
    private val TRANSLATION_COL_TOKENS = setOf("trans", "translate", "translation", "translated", "target")

    private val CHORD_TOKEN = Regex(
        """^[A-GH][#b]?(?:m|maj|min|dim|aug|sus|add)?[0-9]?(?:sus[24]|add[0-9]|maj[0-9]|dim[0-9]|aug)?(?:/[A-GH][#b]?)?$"""
    )
    private val INLINE_BRACKET_CHORD = Regex(
        """\[[A-GH][#b]?(?:m|maj|min|dim|aug|sus|add)?[0-9]?(?:/[A-GH][#b]?)?]"""
    )
    private val CAMEL_SPLIT = Regex("""(?<=[a-z0-9])(?=[A-Z])|[^a-zA-Z0-9]+""")
    private val NON_ALNUM = Regex("""[^\p{L}\p{Nd}]+""")
    private val CSS_IN_JS_HASH = Regex("""-sc-[a-z0-9]{4,}|^sc-[a-zA-Z0-9]{5,}|^css-[a-z0-9]{5,}""")

    private data class ScoredCandidate(
        val selector: String,
        val stripSelectors: List<String>,
        val extractedText: String,
        val score: Float,
        val lineCount: Int,
        val chordLineRatio: Float,
        val specificityPenalty: Float
    )

    fun detect(
        html: String,
        mode: String = "LYRICS",
        trackTitle: String? = null,
        trackArtist: String? = null
    ): ContentBlockDetection {
        val normalizedMode = mode.trim().uppercase(Locale.ROOT).ifBlank { "LYRICS" }
        if (normalizedMode !in SUPPORTED_MODES) {
            return ContentBlockDetection.Rejected(AutoDetectRejection.LOW_CONFIDENCE, "Unsupported mode: $normalizedMode")
        }
        if (html.isBlank()) {
            return ContentBlockDetection.Rejected(AutoDetectRejection.EMPTY_PAGE, "Blank HTML")
        }

        val doc = Jsoup.parse(html)
        val body = doc.body() ?: return ContentBlockDetection.Rejected(AutoDetectRejection.EMPTY_PAGE, "No body")
        val visibleBodyText = body.clone().apply { select("script, style, noscript, svg, iframe, template").remove() }.text().trim()
        if (visibleBodyText.length < 30) {
            return ContentBlockDetection.Rejected(AutoDetectRejection.EMPTY_PAGE, "Page has too little visible text")
        }

        // 1. Page-level song title check (when a target track title is provided).
        if (!trackTitle.isNullOrBlank() && !pageMatchesTrackTitle(doc, visibleBodyText, trackTitle, trackArtist)) {
            return ContentBlockDetection.Rejected(AutoDetectRejection.TITLE_MISMATCH, "Track title not present on page")
        }

        // 2. Detect comment sections and bilingual paired containers up-front.
        val commentElements = collectExcludedElements(body, COMMENT_TOKENS)
        val sawSubstantialComments = commentElements.any { el ->
            val lines = nonBlankLines(el.text())
            lines >= 3 || el.text().length >= 160
        }
        val bilingualContainers = findBilingualContainers(body, commentElements)
        val bilingualMembers = HashSet<Element>()
        bilingualContainers.forEach { info ->
            bilingualMembers.add(info.container)
            bilingualMembers.addAll(info.container.allElements)
        }

        var sawSongList = false
        var sawBilingualRejection = false
        var sawUnstableSelector = false
        var sawChordsMiss = false
        var sawSyncedMiss = false

        val scored = mutableListOf<ScoredCandidate>()
        val evaluatedSelectors = HashSet<String>()

        fun evaluateGroup(
            selector: String,
            elements: List<Element>,
            extraStrips: List<String> = emptyList(),
            isBilingualResolved: Boolean = false
        ) {
            if (selector.isBlank() || !evaluatedSelectors.add(selector)) return
            if (!isSafeParsableSelector(selector)) return
            if (elements.isEmpty()) return

            // Verify selector does not drag in chrome or comment regions unless explicitly stripped.
            val matched = runCatching { doc.select(selector) }.getOrNull() ?: return
            if (matched.isEmpty()) return
            if (matched.any { el -> isInsideAny(el, commentElements) }) return

            val strips = (extraStrips + detectNestedStripSelectors(matched)).distinct().take(RuleValidator.MAX_STRIP_SELECTORS)

            // Link-density check on the matched elements (after excluding nested noise).
            val (linkTextRatio, linkLineRatio) = measureLinkDensity(matched, strips)
            if (linkTextRatio >= MAX_LINK_TEXT_RATIO || linkLineRatio >= MAX_LINK_LINE_RATIO) {
                sawSongList = true
                return
            }

            // Real production extraction (zero train/serve skew!).
            val extracted = CustomRuleLyricsProvider.extractContentJsoup(html, selector, strips, normalizedMode)?.trim().orEmpty()
            if (extracted.isBlank()) return

            val lines = extracted.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (normalizedMode == "SYNCED") {
                val normalized = CustomRuleLyricsProvider.normalizeSynced(extracted)
                if (normalized == null) {
                    sawSyncedMiss = true
                    return
                }
                val timedLines = normalized.lines().count { it.isNotBlank() }
                val score = scoreSyncedCandidate(matched, timedLines, linkTextRatio)
                scored += ScoredCandidate(selector, strips, normalized, score, timedLines, 0f, depthPenalty(matched))
                return
            }

            if (lines.size < MIN_LYRICS_LINES) return

            // Prose / essay guard: lyrics have bounded line lengths.
            val lengths = lines.map { it.length }.sorted()
            val medianLen = lengths[lengths.size / 2]
            val avgLen = lengths.average()
            if (medianLen > MAX_MEDIAN_LINE_LENGTH || avgLen > MAX_AVG_LINE_LENGTH) return

            val chordMetrics = measureChordLines(lines)
            if (normalizedMode == "CHORDS") {
                if (chordMetrics.chordLines < MIN_CHORD_LINES || chordMetrics.ratio < MIN_CHORD_LINE_RATIO) {
                    sawChordsMiss = true
                    return
                }
            }

            val score = scoreLyricsCandidate(
                elements = matched,
                lines = lines,
                linkTextRatio = linkTextRatio,
                medianLineLen = medianLen,
                chordMetrics = chordMetrics,
                mode = normalizedMode,
                isBilingualResolved = isBilingualResolved,
                selector = selector
            )
            scored += ScoredCandidate(
                selector = selector,
                stripSelectors = strips,
                extractedText = extracted,
                score = score,
                lineCount = lines.size,
                chordLineRatio = chordMetrics.ratio,
                specificityPenalty = depthPenalty(matched)
            )
        }

        // 3. Handle bilingual paired containers explicitly (SPEC-TEACH-H2-01).
        for (bilingual in bilingualContainers) {
            if (normalizedMode == "TRANSLATION") {
                val containerSelector = synthesizeStableSelector(bilingual.container, doc, commentElements)
                if (containerSelector != null && bilingual.originalStripSelector != null) {
                    evaluateGroup(
                        selector = containerSelector,
                        elements = listOf(bilingual.container),
                        extraStrips = listOf(bilingual.originalStripSelector),
                        isBilingualResolved = true
                    )
                } else if (bilingual.translationDirectSelector != null) {
                    val colEls = runCatching { doc.select(bilingual.translationDirectSelector) }.getOrNull().orEmpty()
                    evaluateGroup(
                        selector = bilingual.translationDirectSelector,
                        elements = colEls,
                        isBilingualResolved = true
                    )
                } else {
                    sawBilingualRejection = true
                }
            } else {
                // Plain LYRICS/CHORDS/SYNCED must not mash two bilingual columns together.
                sawBilingualRejection = true
            }
        }

        // 4. Multi-element semantic attribute groups (e.g. split containers with data-lyrics-container="true").
        val attrGroups = LinkedHashMap<String, MutableList<Element>>()
        for (el in body.allElements) {
            if (el === body || el.tagName().lowercase(Locale.ROOT) in CHROME_TAGS) continue
            if (isInsideChrome(el) || isInsideAny(el, commentElements) || isNoiseElement(el)) continue
            if (el in bilingualMembers) continue
            semanticAttributeSelector(el)?.let { sel ->
                attrGroups.getOrPut(sel) { mutableListOf() }.add(el)
            }
        }
        for ((sel, els) in attrGroups) {
            if (els.size in 1..8) evaluateGroup(sel, els)
        }

        // 5. Single-element candidates across the page.
        for (el in body.allElements) {
            if (el === body) continue
            val tag = el.tagName().lowercase(Locale.ROOT)
            if (tag !in CANDIDATE_TAGS) continue
            if (isInsideChrome(el) || isInsideAny(el, commentElements) || isNoiseElement(el)) continue
            if (el in bilingualMembers) continue

            // Skip giant page wrappers if they contain excluded comment blocks or multiple distinct sections
            // unless we evaluate narrower children directly.
            val ownText = el.text().trim()
            if (ownText.length < 30) continue

            val sel = synthesizeStableSelector(el, doc, commentElements)
            if (sel == null) {
                if (looksLikeLyricBlock(el)) sawUnstableSelector = true
                continue
            }
            evaluateGroup(sel, listOf(el))
        }

        // 6. Pick the highest-scoring valid candidate (prefer narrower/more specific on close ties).
        val best = scored.maxWithOrNull(
            compareBy<ScoredCandidate> { it.score }
                .thenBy { -it.specificityPenalty }
                .thenBy { it.lineCount }
        )

        if (best != null && best.score >= MIN_CONFIDENCE) {
            return ContentBlockDetection.Detected(
                contentSelector = best.selector,
                stripSelectors = best.stripSelectors,
                mode = normalizedMode,
                extractedText = best.extractedText,
                confidence = best.score.coerceIn(0f, 1f),
                lineCount = best.lineCount,
                chordLineRatio = best.chordLineRatio
            )
        }

        // 7. Typed rejection priority so callers know why the page was refused.
        val reason = when {
            normalizedMode == "SYNCED" && sawSyncedMiss -> AutoDetectRejection.NO_SYNCED_LRC_FOUND
            normalizedMode == "CHORDS" && sawChordsMiss -> AutoDetectRejection.NO_CHORDS_FOUND
            sawBilingualRejection -> AutoDetectRejection.BILINGUAL_AMBIGUOUS
            sawSongList -> AutoDetectRejection.SONG_LIST_PAGE
            sawSubstantialComments -> AutoDetectRejection.COMMENTS_DOMINANT
            sawUnstableSelector -> AutoDetectRejection.UNSTABLE_SELECTOR
            normalizedMode == "CHORDS" -> AutoDetectRejection.NO_CHORDS_FOUND
            normalizedMode == "SYNCED" -> AutoDetectRejection.NO_SYNCED_LRC_FOUND
            else -> AutoDetectRejection.LOW_CONFIDENCE
        }
        return ContentBlockDetection.Rejected(reason)
    }

    private fun pageMatchesTrackTitle(doc: Document, visibleBodyText: String, trackTitle: String, trackArtist: String?): Boolean {
        val titleTokens = normalizedTokens(trackTitle).filter { it.length >= 2 }
        if (titleTokens.isEmpty()) return true
        val headingSurface = buildString {
            append(doc.title()).append(' ')
            doc.select("h1, h2, h3, b, strong").take(12).forEach { append(it.text()).append(' ') }
            append(visibleBodyText.take(400))
        }
        val pageTokens = normalizedTokens(headingSurface).toSet()
        val matched = titleTokens.count { it in pageTokens }
        if (matched >= 1 && (titleTokens.size == 1 || matched * 2 >= titleTokens.size)) return true
        // Allow artist + partial title match if title had many words.
        val artistTokens = normalizedTokens(trackArtist.orEmpty()).filter { it.length >= 2 }
        val artistHit = artistTokens.isNotEmpty() && artistTokens.any { it in pageTokens }
        return matched >= 1 && artistHit
    }

    private fun collectExcludedElements(root: Element, tokenSet: Set<String>): Set<Element> {
        val result = LinkedHashSet<Element>()
        for (el in root.allElements) {
            if (el === root) continue
            val tokens = elementMarkerTokens(el)
            if (tokens.any { it in tokenSet }) {
                result.add(el)
            }
        }
        return result
    }

    private fun isInsideAny(el: Element, set: Set<Element>): Boolean {
        var cur: Element? = el
        while (cur != null) {
            if (cur in set) return true
            cur = cur.parent()
        }
        return false
    }

    private fun isInsideChrome(el: Element): Boolean {
        var cur: Element? = el
        while (cur != null) {
            if (cur.tagName().lowercase(Locale.ROOT) in CHROME_TAGS) return true
            cur = cur.parent()
        }
        return false
    }

    private fun isNoiseElement(el: Element): Boolean {
        val tokens = elementMarkerTokens(el)
        return tokens.any { it in NOISE_TOKENS || it in COMMENT_TOKENS }
    }

    private fun elementMarkerTokens(el: Element): List<String> {
        val raw = buildString {
            append(el.id()).append(' ')
            append(el.className()).append(' ')
            append(el.attr("role")).append(' ')
            append(el.attr("data-testid"))
        }
        return CAMEL_SPLIT.split(raw).map { it.lowercase(Locale.ROOT) }.filter { it.isNotBlank() }
    }

    private data class BilingualContainerInfo(
        val container: Element,
        val originalStripSelector: String?,
        val translationDirectSelector: String?
    )

    /**
     * Finds two-column bilingual containers:
     * 1. Repeated rows (e.g. `tr` or sibling `div.string_container`) where each row has 2 text columns;
     * 2. Two side-by-side column elements inside a parent with comparable multi-line text.
     */
    private fun findBilingualContainers(body: Element, commentElements: Set<Element>): List<BilingualContainerInfo> {
        val found = mutableListOf<BilingualContainerInfo>()

        // Pattern 1: repeated row containers with 2 sibling text columns per row (e.g. Amalgama, <table>).
        for (el in body.allElements) {
            if (el === body || isInsideChrome(el) || isInsideAny(el, commentElements)) continue
            val rows = if (el.tagName().equals("table", ignoreCase = true)) {
                el.select("> tbody > tr, > tr")
            } else {
                el.children().filter { it.tagName().lowercase(Locale.ROOT) !in CHROME_TAGS }
            }
            val pairedRows = rows.filter { row ->
                val cells = row.children().filter { it.tagName().lowercase(Locale.ROOT) !in CHROME_TAGS }
                cells.size == 2 && cells[0].text().trim().length >= 4 && cells[1].text().trim().length >= 4
            }
            if (pairedRows.size >= 3) {
                val leftCells = pairedRows.map { it.children().filter { c -> c.tagName().lowercase(Locale.ROOT) !in CHROME_TAGS }[0] }
                val rightCells = pairedRows.map { it.children().filter { c -> c.tagName().lowercase(Locale.ROOT) !in CHROME_TAGS }[1] }
                val leftIsOrig = leftCells.all { c -> elementMarkerTokens(c).any { it in ORIGINAL_COL_TOKENS } }
                val rightIsTrans = rightCells.all { c -> elementMarkerTokens(c).any { it in TRANSLATION_COL_TOKENS } }
                val rightIsOrig = rightCells.all { c -> elementMarkerTokens(c).any { it in ORIGINAL_COL_TOKENS } }
                val leftIsTrans = leftCells.all { c -> elementMarkerTokens(c).any { it in TRANSLATION_COL_TOKENS } }

                val origSelector = when {
                    leftIsOrig -> singleClassSelector(leftCells.first())
                    rightIsOrig -> singleClassSelector(rightCells.first())
                    else -> null
                }
                val transSelector = when {
                    rightIsTrans -> singleClassSelector(rightCells.first())
                    leftIsTrans -> singleClassSelector(leftCells.first())
                    else -> null
                }
                val distinctScripts = hasDistinctColumnScripts(
                    leftCells.joinToString("\n") { it.text() },
                    rightCells.joinToString("\n") { it.text() }
                )
                if (origSelector != null || transSelector != null || distinctScripts || el.tagName().equals("table", ignoreCase = true)) {
                    found += BilingualContainerInfo(el, origSelector, transSelector)
                }
            }
        }

        // Pattern 2: parent with 2 side-by-side multi-line column children (e.g. `<div class="bilingual"><div class="left">...</div><div class="right">...</div></div>`).
        for (el in body.allElements) {
            if (el === body || isInsideChrome(el) || isInsideAny(el, commentElements)) continue
            if (found.any { it.container === el || isInsideAny(el, setOf(it.container)) }) continue
            val kids = el.children().filter {
                it.tagName().lowercase(Locale.ROOT) !in CHROME_TAGS && !isNoiseElement(it) && !isInsideAny(it, commentElements)
            }
            if (kids.size == 2) {
                val linesA = breakAwareLines(kids[0])
                val linesB = breakAwareLines(kids[1])
                if (linesA.size >= 4 && linesB.size >= 4) {
                    val ratio = minOf(linesA.size, linesB.size).toDouble() / maxOf(linesA.size, linesB.size).toDouble()
                    val leftIsOrig = elementMarkerTokens(kids[0]).any { it in ORIGINAL_COL_TOKENS }
                    val rightIsTrans = elementMarkerTokens(kids[1]).any { it in TRANSLATION_COL_TOKENS }
                    val rightIsOrig = elementMarkerTokens(kids[1]).any { it in ORIGINAL_COL_TOKENS }
                    val leftIsTrans = elementMarkerTokens(kids[0]).any { it in TRANSLATION_COL_TOKENS }
                    val distinctScripts = hasDistinctColumnScripts(linesA.joinToString("\n"), linesB.joinToString("\n"))
                    if (ratio >= 0.5 && (distinctScripts || (leftIsOrig && rightIsTrans) || (rightIsOrig && leftIsTrans))) {
                        val origSel = when {
                            leftIsOrig -> singleClassSelector(kids[0])
                            rightIsOrig -> singleClassSelector(kids[1])
                            else -> null
                        }
                        val transSel = when {
                            rightIsTrans -> singleClassSelector(kids[1])
                            leftIsTrans -> singleClassSelector(kids[0])
                            else -> null
                        }
                        found += BilingualContainerInfo(el, origSel, transSel)
                    }
                }
            }
        }
        return found
    }

    private fun hasDistinctColumnScripts(left: String, right: String): Boolean {
        val leftCyr = cyrillicShare(left)
        val rightCyr = cyrillicShare(right)
        return kotlin.math.abs(leftCyr - rightCyr) >= 0.5
    }

    private fun cyrillicShare(text: String): Double {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return 0.0
        return letters.count { it in '\u0400'..'\u04FF' }.toDouble() / letters.length
    }

    private fun singleClassSelector(el: Element): String? {
        val cls = stableClasses(el).firstOrNull() ?: return null
        return ".$cls"
    }

    private fun semanticAttributeSelector(el: Element): String? {
        val tag = el.tagName().lowercase(Locale.ROOT)
        val itemprop = el.attr("itemprop").trim()
        if (itemprop.isNotBlank() && isStableAttrValue(itemprop)) {
            return "$tag[itemprop=\"$itemprop\"]"
        }
        for (attr in el.attributes()) {
            val key = attr.key.lowercase(Locale.ROOT)
            if (!key.startsWith("data-")) continue
            if (SEMANTIC_DATA_KEYS.none { key.contains(it) }) continue
            val value = attr.value.trim()
            if (isStableAttrValue(value)) {
                return "$tag[$key=\"$value\"]"
            }
        }
        return null
    }

    private fun isStableAttrValue(value: String): Boolean {
        if (value.isBlank() || value.length > 32) return false
        if (value.all { it.isDigit() }) return false
        return Regex("""^[a-zA-Z0-9_-]+$""").matches(value)
    }

    /**
     * Synthesizes a CSS selector resilient across sibling pages of the same site:
     * 1. Semantic `itemprop` / `data-*` attribute;
     * 2. Stable class(es) on the element;
     * 3. Non-generic, non-numeric `id`;
     * 4. Nearest classed parent + `> tag:not([class])` for unclassed inner blocks.
     * Never emits positional `:nth-child` / `:nth-of-type` or CSS-in-JS hashed class names.
     */
    private fun synthesizeStableSelector(el: Element, doc: Document, commentElements: Set<Element>): String? {
        val tag = el.tagName().lowercase(Locale.ROOT)

        // 1. Semantic attribute (highest stability across pages and CSS-in-JS builds).
        semanticAttributeSelector(el)?.let { sel ->
            if (matchesWithoutPollution(doc, sel, el, commentElements)) return sel
        }

        // 2. Clean stable classes on the element itself.
        val classes = stableClasses(el)
        if (classes.isNotEmpty()) {
            val single = "$tag.${classes.first()}"
            if (matchesWithoutPollution(doc, single, el, commentElements)) return single
            if (classes.size >= 2) {
                val pair = "$tag.${classes[0]}.${classes[1]}"
                if (matchesWithoutPollution(doc, pair, el, commentElements)) return pair
            }
        }

        // 3. Clean non-numeric, non-generic id.
        val id = el.id().trim()
        if (id.isNotBlank() && isStableId(id)) {
            val idSel = "#$id"
            if (matchesWithoutPollution(doc, idSel, el, commentElements)) return idSel
        }

        // 4. Unclassed element anchored by nearest classed/id parent: `parent > tag:not([class])`.
        if (el.classNames().isEmpty() && id.isBlank()) {
            val parent = el.parent()
            if (parent != null && parent.tagName().lowercase(Locale.ROOT) !in setOf("body", "html")) {
                val parentClasses = stableClasses(parent, allowGrid = true)
                if (parentClasses.isNotEmpty()) {
                    val parentPrefix = "${parent.tagName().lowercase(Locale.ROOT)}.${parentClasses.take(2).joinToString(".")}"
                    val childSel = "$parentPrefix > $tag:not([class])"
                    if (matchesExactOrCleanGroup(doc, childSel, el, commentElements)) return childSel
                }
                val parentId = parent.id().trim()
                if (parentId.isNotBlank() && isStableId(parentId, allowGeneric = true)) {
                    val childSel = "#$parentId > $tag:not([class])"
                    if (matchesExactOrCleanGroup(doc, childSel, el, commentElements)) return childSel
                }
            }
        }

        return null
    }

    private fun matchesWithoutPollution(doc: Document, selector: String, target: Element, commentElements: Set<Element>): Boolean {
        if (!isSafeParsableSelector(selector)) return false
        val matched = runCatching { doc.select(selector) }.getOrNull() ?: return false
        if (target !in matched || matched.size > 8) return false
        return matched.none { isInsideChrome(it) || isInsideAny(it, commentElements) || isNoiseElement(it) }
    }

    private fun matchesExactOrCleanGroup(doc: Document, selector: String, target: Element, commentElements: Set<Element>): Boolean {
        if (!isSafeParsableSelector(selector)) return false
        val matched = runCatching { doc.select(selector) }.getOrNull() ?: return false
        if (target !in matched || matched.size > 3) return false
        return matched.none { isInsideChrome(it) || isInsideAny(it, commentElements) || isNoiseElement(it) }
    }

    private fun isSafeParsableSelector(selector: String): Boolean {
        if (selector.isBlank() || selector.length > RuleValidator.MAX_SELECTOR) return false
        if (selector.contains(":nth-child", ignoreCase = true) || selector.contains(":nth-of-type", ignoreCase = true)) return false
        return CustomRuleLyricsProvider.isParsableSelector(selector)
    }

    private fun stableClasses(el: Element, allowGrid: Boolean = false): List<String> =
        el.classNames()
            .map { it.trim() }
            .filter { cls ->
                cls.length >= 2 &&
                    Regex("""^[a-zA-Z_-][a-zA-Z0-9_-]*$""").matches(cls) &&
                    !CSS_IN_JS_HASH.containsMatchIn(cls) &&
                    !looksLikeRandomHashClass(cls) &&
                    cls.lowercase(Locale.ROOT) !in UTILITY_CLASSES &&
                    (allowGrid || !Regex("""^col-(?:xs|sm|md|lg|xl)-\d+$""").matches(cls)) &&
                    CAMEL_SPLIT.split(cls).map { it.lowercase(Locale.ROOT) }.none { it in NOISE_TOKENS || it in COMMENT_TOKENS }
            }

    private fun looksLikeRandomHashClass(cls: String): Boolean {
        if (cls.length in 5..12 && cls.none { it == '-' || it == '_' }) {
            val hasUpper = cls.any { it.isUpperCase() }
            val hasLower = cls.any { it.isLowerCase() }
            val vowels = cls.count { it.lowercaseChar() in "aeiouy" }
            if (hasUpper && hasLower && vowels <= 1) return true
        }
        return Regex("""\d{4,}""").containsMatchIn(cls)
    }

    private fun isStableId(id: String, allowGeneric: Boolean = false): Boolean {
        if (!Regex("""^[a-zA-Z][a-zA-Z0-9_-]{1,48}$""").matches(id)) return false
        if (Regex("""\d{3,}""").containsMatchIn(id)) return false
        val lower = id.lowercase(Locale.ROOT)
        if (!allowGeneric && lower in GENERIC_WRAPPER_IDS) return false
        return CAMEL_SPLIT.split(id).map { it.lowercase(Locale.ROOT) }.none { it in NOISE_TOKENS || it in COMMENT_TOKENS }
    }

    private fun detectNestedStripSelectors(matched: List<Element>): List<String> {
        val strips = LinkedHashSet<String>()
        for (root in matched) {
            for (desc in root.allElements) {
                if (desc === root) continue
                val tokens = elementMarkerTokens(desc)
                val isNoise = tokens.any { it in NOISE_TOKENS || it in COMMENT_TOKENS }
                if (!isNoise) continue
                // Skip if an ancestor inside root is already marked to be stripped.
                val noiseClass = desc.classNames().firstOrNull { cls ->
                    cls.length >= 2 &&
                        Regex("""^[a-zA-Z_-][a-zA-Z0-9_-]*$""").matches(cls) &&
                        !CSS_IN_JS_HASH.containsMatchIn(cls) &&
                        !looksLikeRandomHashClass(cls)
                }
                if (noiseClass != null) {
                    strips += ".$noiseClass"
                } else if (desc.id().isNotBlank() && Regex("""^[a-zA-Z][a-zA-Z0-9_-]{1,40}$""").matches(desc.id())) {
                    strips += "#${desc.id()}"
                }
            }
        }
        return strips.toList()
    }

    private fun measureLinkDensity(elements: List<Element>, strips: List<String>): Pair<Float, Float> {
        var totalChars = 0
        var linkChars = 0
        var totalLines = 0
        var linkLines = 0
        for (el in elements) {
            val clone = el.clone()
            clone.select("script, style, noscript, svg, iframe").remove()
            for (strip in strips) runCatching { clone.select(strip).remove() }
            val text = clone.text().trim()
            totalChars += text.length
            val links = clone.select("a[href]")
            linkChars += links.sumOf { it.text().trim().length }
            val lines = breakAwareLines(clone)
            totalLines += lines.size
            linkLines += links.count { it.text().trim().isNotEmpty() }
        }
        val textRatio = if (totalChars == 0) 1f else (linkChars.toFloat() / totalChars.toFloat()).coerceIn(0f, 1f)
        val lineRatio = if (totalLines == 0) 1f else (linkLines.toFloat() / totalLines.toFloat()).coerceIn(0f, 1f)
        return textRatio to lineRatio
    }

    private fun breakAwareLines(el: Element): List<String> {
        if (el.tagName().equals("pre", ignoreCase = true)) {
            return el.wholeText().lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
        val html = el.html()
            .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("""</(?:p|div|li|tr|h[1-6])>""", RegexOption.IGNORE_CASE), "\n")
        return Jsoup.parse(html).wholeText().lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun looksLikeLyricBlock(el: Element): Boolean {
        val lines = breakAwareLines(el)
        if (lines.size < MIN_LYRICS_LINES) return false
        val median = lines.map { it.length }.sorted()[lines.size / 2]
        return median in 6..MAX_MEDIAN_LINE_LENGTH
    }

    private data class ChordMetrics(val chordLines: Int, val ratio: Float)

    private fun measureChordLines(lines: List<String>): ChordMetrics {
        if (lines.isEmpty()) return ChordMetrics(0, 0f)
        var chordLines = 0
        for (line in lines) {
            if (isChordLine(line)) chordLines++
        }
        return ChordMetrics(chordLines, chordLines.toFloat() / lines.size.toFloat())
    }

    internal fun isChordLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        if (INLINE_BRACKET_CHORD.findAll(trimmed).count() >= 2) return true
        val rawTokens = trimmed.split(Regex("""[\s|,()–—-]+""")).filter { it.isNotBlank() }
        if (rawTokens.isEmpty()) return false
        val chordTokens = rawTokens.count { token -> CHORD_TOKEN.matches(token) }
        val nonBareAChords = rawTokens.count { token -> CHORD_TOKEN.matches(token) && token != "A" }
        if (chordTokens == 0 || nonBareAChords == 0) return false
        return when {
            rawTokens.size == 1 -> nonBareAChords == 1
            chordTokens >= 2 && chordTokens * 2 >= rawTokens.size -> true
            chordTokens >= 3 -> true
            else -> false
        }
    }

    private fun scoreSyncedCandidate(elements: List<Element>, timedLines: Int, linkTextRatio: Float): Float {
        var score = 0.70f
        if (timedLines >= 8) score += 0.12f else if (timedLines >= 5) score += 0.06f
        if (elements.any { it.tagName().equals("pre", ignoreCase = true) }) score += 0.10f
        score -= linkTextRatio * 0.4f
        return score.coerceIn(0f, 0.99f)
    }

    private fun scoreLyricsCandidate(
        elements: List<Element>,
        lines: List<String>,
        linkTextRatio: Float,
        medianLineLen: Int,
        chordMetrics: ChordMetrics,
        mode: String,
        isBilingualResolved: Boolean,
        selector: String
    ): Float {
        var score = 0.35f

        // Line count rhythm (real songs have ~6–80 lines).
        score += when {
            lines.size in 8..120 -> 0.25f
            lines.size in 4..7 -> 0.18f
            lines.size > 120 -> 0.15f
            else -> 0f
        }

        // Line length rhythm typical of verse lines (12–70 chars).
        if (medianLineLen in 10..75) score += 0.15f
        else if (medianLineLen in 6..95) score += 0.08f

        // Explicit line break structure (<br>, <pre>, or child rows).
        val hasLineStructure = elements.any { el ->
            el.tagName().equals("pre", ignoreCase = true) ||
                el.select("br").size >= 3 ||
                el.children().size >= 3
        }
        if (hasLineStructure) score += 0.10f

        // Low link density bonus.
        if (linkTextRatio < 0.05f) score += 0.08f
        else if (linkTextRatio < 0.20f) score += 0.04f
        else score -= linkTextRatio * 0.4f

        // Semantic selector bonus (data-lyrics-container, itemprop, lrc, podbor, translate).
        val selLower = selector.lowercase(Locale.ROOT)
        if (SEMANTIC_DATA_KEYS.any { selLower.contains(it) } || TRANSLATION_COL_TOKENS.any { selLower.contains(it) }) {
            score += 0.10f
        }

        // Mode-specific scoring.
        if (mode == "CHORDS") {
            if (elements.any { it.tagName().equals("pre", ignoreCase = true) }) score += 0.15f
            score += (chordMetrics.ratio * 0.35f).coerceAtMost(0.20f)
        }
        if (mode == "TRANSLATION" && isBilingualResolved) {
            score += 0.12f
        }

        // Penalize large wrapper containers that also contain headings or many unrelated child divs.
        val hasHeadingInside = elements.any { it.select("h1, h2").isNotEmpty() }
        if (hasHeadingInside) score -= 0.18f
        val hasCommentsInside = elements.any { el -> el.allElements.any { d -> d !== el && elementMarkerTokens(d).any { it in COMMENT_TOKENS } } }
        if (hasCommentsInside) score -= 0.35f

        return score.coerceIn(0f, 0.99f)
    }

    private fun depthPenalty(elements: List<Element>): Float {
        // Prefer narrower leaf-like blocks over outer wrapper containers.
        val avgChildren = elements.map { it.allElements.size }.average().toFloat()
        return (avgChildren / 100f).coerceAtMost(0.5f)
    }

    private fun nonBlankLines(text: String): Int = text.lines().count { it.isNotBlank() }

    private fun normalizedTokens(raw: String): List<String> {
        val stripped = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')
        return NON_ALNUM.split(stripped).filter { it.isNotBlank() }
    }
}
