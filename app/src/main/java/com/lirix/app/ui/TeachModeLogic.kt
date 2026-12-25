package com.lirix.app.ui

import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.LrcWords
import com.lirix.app.feature.lyrics.RuleOutcome
import com.lirix.app.feature.lyrics.RuleRendererRegistry
import com.lirix.app.feature.lyrics.RuleUrlPolicy
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.LyricsAttribution
import com.lirix.app.storage.LyricsCacheEntity
import com.lirix.app.storage.LyricsSourceAttribution
import com.lirix.app.storage.TrackEntity
import com.lirix.app.storage.libraryTransaction
import com.lirix.app.translations.BilingualText
import com.lirix.app.translations.SongTranslation
import com.lirix.app.translations.SongTranslationEntity
import com.lirix.app.translations.TranslationBlock
import com.lirix.app.translations.TranslationDocuments
import com.lirix.app.translations.TranslationLanguages
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID

enum class TargetContentType {
    LYRICS,
    CHORDS,
    /** An LRC block with time tags (SPEC-RULES-HUB-01 §5); stored as synced lyrics. */
    SYNCED,
    /** A song translation (ROADMAP A1); stored in `song_translations`, leaves lyrics untouched. */
    TRANSLATION;

    /** The rule mode a rule taught on this type gets. */
    val ruleMode: String get() = name
}

/**
 * Turns selected page text into a validated [SongTranslation] document (ROADMAP A1).
 * Tab-separated bilingual columns (common on two-column translation sites) and lines that carry both
 * languages ([BilingualText]) are split into aligned original/translated blocks; anything else stays
 * standalone unaligned translation text.
 */
object TeachTranslationParser {
    private val SECTION_HEADER = Regex("""^\[[^\]]{1,60}]$""")
    private const val MAX_BLOCKS = 3000
    private const val MIN_TAB_RATIO = 0.6

    fun buildDocument(
        selectedText: String,
        trackTitle: String,
        trackArtist: String,
        targetLanguage: String,
        domain: String,
        sourceUrl: String?,
        manualSourceLabel: String = "Teach Mode"
    ): SongTranslation {
        val language = TranslationLanguages.validated(targetLanguage)
        val cleanDomain = domain.lowercase(Locale.ROOT).trim().removePrefix("www.")
            .takeUnless { it.isBlank() || TeachModeBindingHelper.isSearchEngineHost(it) }
        val effectiveUrl = sanitizeSourceUrl(sourceUrl)
            ?: "manual:teach:${cleanDomain ?: "manual"}:$language"
        val sourceName = cleanDomain ?: manualSourceLabel
        val rawLines = selectedText.replace("\r\n", "\n").replace('\r', '\n')
            .lines().map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_BLOCKS)
        require(rawLines.isNotEmpty()) { "Empty selection must not overwrite stored translation" }

        val tabLines = rawLines.count { line ->
            val tab = line.indexOf('\t')
            tab > 0 && tab < line.lastIndex && line.substring(0, tab).isNotBlank() && line.substring(tab + 1).isNotBlank()
        }
        val isBilingualColumns = rawLines.size >= 2 && tabLines >= rawLines.size * MIN_TAB_RATIO
        val blocks = if (isBilingualColumns) {
            rawLines.mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab in 1 until line.lastIndex) {
                    val left = line.substring(0, tab).trim()
                    val right = line.substring(tab + 1).trim()
                    if (right.isNotEmpty()) TranslationBlock(left, right, section = SECTION_HEADER.matches(right))
                    else null
                } else {
                    TranslationBlock("", line, section = SECTION_HEADER.matches(line))
                }
            }
        } else {
            rawLines.map { line ->
                TranslationBlock(original = "", translated = line, section = SECTION_HEADER.matches(line))
            }
        }
        require(blocks.isNotEmpty() && blocks.any { it.translated.isNotBlank() }) { "В документе нет перевода" }
        val safeTitle = trackTitle.trim().ifBlank { "Track" }
        return BilingualText.repair(SongTranslation(
            sourceUrl = effectiveUrl,
            title = safeTitle,
            artist = trackArtist.trim(),
            translatedTitle = "",
            translator = "",
            blocks = blocks,
            language = language,
            sourceName = sourceName,
            aligned = isBilingualColumns
        ))
    }

    private fun sanitizeSourceUrl(raw: String?): String? {
        val candidate = raw?.trim().orEmpty()
        if (candidate.isBlank() || candidate.length > 4000) return null
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty().removePrefix("www.")
        if (host.isBlank() || TeachModeBindingHelper.isSearchEngineHost(host)) return null
        return candidate
    }
}

/**
 * Platform-light TeachMode logic (SPEC-TEACH-06 §5): domain detection, the single Tier A
 * binding transaction, the replacement guard and Tier B rule synthesis helpers.
 */
object TeachModeBindingHelper {

    /** New text shorter than this share of the stored text (lines or characters) needs confirmation. */
    const val SHRINK_CONFIRM_RATIO = 0.6

    fun isSearchEngineHost(host: String): Boolean {
        val h = host.lowercase(Locale.ROOT).removePrefix("www.")
        return h.contains("google.") || h.contains("yandex.") || h == "ya.ru" ||
            h.contains("bing.") || h.contains("duckduckgo.")
    }

    /** Content-site host of [url], or "" for non-web schemes and search engines. */
    fun extractContentDomain(url: String?): String {
        val uri = runCatching { URI(url.orEmpty().trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        if (scheme != "http" && scheme != "https") return ""
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty().removePrefix("www.")
        return if (host.isBlank() || isSearchEngineHost(host)) "" else host
    }

    /** Text of the given type that is already stored for the track (what a binding would replace). */
    fun existingContent(
        contentType: TargetContentType,
        cached: LyricsCacheEntity?,
        track: TrackEntity?
    ): String = when (contentType) {
        TargetContentType.LYRICS -> cached?.plainLyrics?.takeIf { it.isNotBlank() }
            ?: track?.plainLyrics?.takeIf { it.isNotBlank() }
            // A LYRICS binding also clears synced lyrics, so they count as stored text too.
            ?: (cached?.syncedLyricsLrc ?: track?.syncedLyrics).orEmpty()
                .replace(Regex("""\[[^\]]*]"""), "").lines().joinToString("\n") { it.trim() }.trim()
        TargetContentType.CHORDS -> cached?.chordsAmDm.orEmpty()
        TargetContentType.SYNCED -> LrcWords.strip((cached?.syncedLyricsLrc ?: track?.syncedLyrics).orEmpty())
        TargetContentType.TRANSLATION -> ""
    }

    /** Stored translation text for the given language, used by [isSignificantShrink]. */
    fun existingTranslationText(saved: List<SongTranslationEntity>): String {
        val latest = saved.firstOrNull() ?: return ""
        val doc = runCatching { TranslationDocuments.decode(latest.documentJson) }.getOrNull() ?: return ""
        return doc.blocks.mapNotNull { it.translated.takeIf { t -> t.isNotBlank() } }.joinToString("\n")
    }

    /** Builds the initial browser search query for Teach Mode, including language for translations. */
    fun buildSearchQuery(
        track: TrackEntity?,
        contentType: TargetContentType,
        targetLanguage: String,
        lyricsSuffix: String,
        translationSuffix: String
    ): String {
        val base = listOfNotNull(track?.artist?.trim()?.takeIf { it.isNotBlank() }, track?.title?.trim()?.takeIf { it.isNotBlank() })
            .joinToString(" ")
        return if (contentType == TargetContentType.TRANSLATION) {
            val langName = TranslationLanguages.labels[TranslationLanguages.validated(targetLanguage)].orEmpty()
            listOf(base, translationSuffix, langName).filter { it.isNotBlank() }.joinToString(" ")
        } else {
            listOf(base, lyricsSuffix).filter { it.isNotBlank() }.joinToString(" ")
        }
    }

    /**
     * True when replacing [existing] with [candidate] would silently drop a noticeable part of
     * the stored text (UI review S2: one tapped line replaced the whole song).
     */
    fun isSignificantShrink(existing: String, candidate: String): Boolean {
        val oldLines = nonBlankLines(existing)
        if (oldLines == 0) return false
        val newLines = nonBlankLines(candidate)
        val oldChars = existing.trim().length
        val newChars = candidate.trim().length
        return newLines < oldLines * SHRINK_CONFIRM_RATIO || newChars < oldChars * SHRINK_CONFIRM_RATIO
    }

    fun nonBlankLines(text: String): Int = text.lineSequence().count { it.isNotBlank() }

    /**
     * The only Tier A write path. Writes the selection to the track identified by [trackKey]
     * (captured when TeachMode opened, never the currently playing track) in one transaction.
     * LYRICS keeps the stored chords untouched; CHORDS keeps the stored plain lyrics.
     * SYNCED stores the timed lines as synced lyrics plus their plain words; a selection that is
     * not real LRC is refused rather than saved as plain text.
     */
    suspend fun bindManualContentToTrack(
        db: AppDatabase,
        targetTrack: TrackEntity,
        selectedText: String,
        contentType: TargetContentType,
        domain: String,
        sourceUrl: String? = null,
        now: Long = System.currentTimeMillis()
    ): LyricsCacheEntity {
        val text = selectedText.trim('\n', '\r')
        require(text.isNotBlank()) { "Empty selection must not overwrite stored content" }
        val synced = if (contentType == TargetContentType.SYNCED) {
            requireNotNull(CustomRuleLyricsProvider.normalizeSynced(text)) { "Selection is not an LRC block" }
        } else null
        val cleanDomain = domain.lowercase(Locale.ROOT).trim().removePrefix("www.")
        val effectiveDomain = if (cleanDomain.isBlank() || isSearchEngineHost(cleanDomain)) "manual" else cleanDomain
        val trackKey = targetTrack.trackKey
        val providerTag = "USER:teach:$effectiveDomain"

        return db.libraryTransaction {
            val existingTrack = db.musicDao().getTrackByKey(trackKey)
            val latestTrack = existingTrack ?: targetTrack
            val latestLyrics = db.lyricsDao().getLyrics(trackKey)

            val updatedPlain = when (contentType) {
                TargetContentType.LYRICS -> text
                TargetContentType.SYNCED -> CustomRuleLyricsProvider.syncedToPlain(synced)
                TargetContentType.CHORDS, TargetContentType.TRANSLATION -> latestLyrics?.plainLyrics ?: latestTrack.plainLyrics
            }
            val updatedChords = if (contentType == TargetContentType.CHORDS) text else latestLyrics?.chordsAmDm
            // New manual words invalidate the old timing (pre-WIP behaviour): a synced LRC of the
            // previous text must not keep showing under a manual provider tag (AGENTS 7.1).
            val syncedLrc = when (contentType) {
                TargetContentType.LYRICS -> null
                TargetContentType.SYNCED -> synced
                TargetContentType.CHORDS, TargetContentType.TRANSLATION -> latestLyrics?.syncedLyricsLrc ?: latestTrack.syncedLyrics
            }
            val userNotes = latestLyrics?.userNotes ?: latestTrack.userNotes

            if (existingTrack == null) {
                db.musicDao().insertOrUpdateTrack(latestTrack.copy(plainLyrics = updatedPlain, syncedLyrics = syncedLrc))
            } else {
                db.musicDao().updateLyrics(trackKey, updatedPlain, syncedLrc)
            }

            val existingAttr = LyricsAttribution.decode(latestLyrics?.sourceAttributionJson)
            val origin = LyricsSourceAttribution(sourceId = providerTag, sourceUrl = sourceUrl?.takeIf { it.isNotBlank() })
            val updatedAttr = if (contentType == TargetContentType.CHORDS) {
                existingAttr.copy(chords = origin)
            } else {
                existingAttr.copy(lyrics = origin)
            }

            val lyricsEntity = LyricsCacheEntity(
                trackKey = trackKey,
                plainLyrics = updatedPlain,
                syncedLyricsLrc = syncedLrc,
                chordsAmDm = updatedChords,
                userNotes = userNotes,
                provider = providerTag,
                updatedAt = now,
                sourceAttributionJson = updatedAttr.encode()
            )
            db.lyricsDao().saveLyrics(lyricsEntity)
            lyricsEntity
        }
    }

    /**
     * Manual Tier A translation write path (ROADMAP A1, AGENTS 7.2 & 7.3): stores the translation
     * in `song_translations` for the captured [targetTrack] and [targetLanguage], preserving
     * attribution and URL without touching original lyrics, chords or notes.
     */
    suspend fun bindManualTranslationToTrack(
        db: AppDatabase,
        targetTrack: TrackEntity,
        selectedText: String,
        targetLanguage: String,
        domain: String,
        sourceUrl: String? = null,
        manualSourceLabel: String = "Teach Mode",
        now: Long = System.currentTimeMillis()
    ): SongTranslationEntity {
        val document = TeachTranslationParser.buildDocument(
            selectedText = selectedText,
            trackTitle = targetTrack.title,
            trackArtist = targetTrack.artist,
            targetLanguage = targetLanguage,
            domain = domain,
            sourceUrl = sourceUrl,
            manualSourceLabel = manualSourceLabel
        )
        val encoded = TranslationDocuments.encode(document)
        val entity = SongTranslationEntity(
            trackKey = targetTrack.trackKey,
            language = document.language,
            sourceUrl = document.sourceUrl,
            documentJson = encoded,
            selectedAt = now
        )
        return db.libraryTransaction {
            if (db.musicDao().getTrackByKey(targetTrack.trackKey) == null) {
                db.musicDao().insertOrUpdateTrack(targetTrack)
            }
            db.songTranslationDao().save(entity)
            entity
        }
    }
}

/**
 * Derives a site search URL template from pages the user actually opened (R2): the encoded
 * query is replaced by `{query}`. Nothing is invented when no search page was visited.
 */
/**
 * Limits for values sent by teach_inspector.js. The bridge is reachable from any script of the
 * visited page, so selection events are accepted only in selection mode and within these sizes.
 */
object TeachBridgeGuard {
    const val MAX_SELECTOR_LENGTH = 2_000
    const val MAX_STRIP_JSON_LENGTH = 20_000
    const val MAX_TEXT_LENGTH = 200_000

    fun acceptsSelection(inspectorMode: Boolean, selector: String, stripSelectorsJson: String, text: String): Boolean =
        inspectorMode &&
            selector.isNotBlank() && selector.length <= MAX_SELECTOR_LENGTH &&
            stripSelectorsJson.length <= MAX_STRIP_JSON_LENGTH &&
            text.length <= MAX_TEXT_LENGTH
}

data class DetectedSearchTemplate(val template: String, val sourceUrl: String)

object SearchTemplateDetector {
    internal val SEARCH_PARAM_NAMES = setOf(
        "q", "query", "search", "s", "text", "k", "keyword", "keywords", "term", "searchtext", "search_query", "str"
    )
    internal val SEARCH_PATH_MARKERS = listOf("search", "find", "poisk", "поиск")

    /**
     * @param visitedUrls URLs opened in TeachMode, oldest first.
     * @param domain the rule's content domain (without `www.`).
     * @param knownQueries phrases the user may have typed (track title, artist, both).
     */
    fun detect(visitedUrls: List<String>, domain: String, knownQueries: List<String>): DetectedSearchTemplate? {
        val normalizedQueries = knownQueries.map(::normalize).filter { it.length >= 2 }.distinct()
        for (raw in visitedUrls.asReversed()) {
            val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: continue
            if (!uri.scheme.equals("https", ignoreCase = true)) continue
            val host = uri.host?.lowercase(Locale.ROOT) ?: continue
            if (!RuleUrlPolicy.hostMatchesDomain(host, domain)) continue
            (fromQuery(uri, normalizedQueries) ?: fromPath(uri, normalizedQueries))
                ?.let { return DetectedSearchTemplate(it, raw.trim()) }
        }
        return null
    }

    private fun fromQuery(uri: URI, queries: List<String>): String? {
        val rawQuery = uri.rawQuery ?: return null
        val pairs = rawQuery.split('&').mapNotNull { part ->
            val name = part.substringBefore('=', "")
            val value = part.substringAfter('=', "")
            if (name.isBlank()) null else name to value
        }
        val target = pairs.firstOrNull { (_, value) ->
            value.isNotBlank() && queries.any { matchesQuery(decode(value), it) }
        } ?: pairs.firstOrNull { (name, value) ->
            value.isNotBlank() && name.lowercase(Locale.ROOT) in SEARCH_PARAM_NAMES
        } ?: return null
        val rebuilt = pairs.joinToString("&") { (name, value) ->
            if (name == target.first && value == target.second) "$name={query}" else "$name=$value"
        }
        return "https://${uri.rawAuthority}${uri.rawPath.orEmpty()}?$rebuilt"
    }

    private fun fromPath(uri: URI, queries: List<String>): String? {
        val path = uri.rawPath ?: return null
        val segments = path.split('/')
        val lowerPath = decode(path).lowercase(Locale.ROOT)
        if (SEARCH_PATH_MARKERS.none { lowerPath.contains(it) }) return null
        val index = segments.indexOfFirst { seg -> seg.isNotBlank() && queries.any { matchesQuery(decode(seg), it) } }
        if (index < 0) return null
        val rebuiltPath = segments.mapIndexed { i, seg -> if (i == index) "{query}" else seg }.joinToString("/")
        val query = uri.rawQuery?.let { "?$it" }.orEmpty()
        return "https://${uri.rawAuthority}$rebuiltPath$query"
    }

    private fun matchesQuery(value: String, normalizedQuery: String): Boolean {
        val v = normalize(value)
        return v.isNotBlank() && (v == normalizedQuery || (v.length >= 3 && normalizedQuery.contains(v)) || v.contains(normalizedQuery))
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun normalize(s: String): String =
        s.lowercase(Locale.ROOT).replace('ё', 'е').replace(Regex("""[^\p{L}\p{Nd}]+"""), " ").trim()
}

/** Builds schema v2 rule entities from TeachMode state (SPEC-TEACH-06 §3, §5.2). */
object TeachRuleFactory {
    fun newRuleId(domain: String): String {
        val slug = domain.lowercase(Locale.ROOT).replace(Regex("""[^a-z0-9]"""), "_")
        return "rule_${slug}_${UUID.randomUUID().toString().take(8)}"
    }

    /**
     * A rule may be turned on only after a successful check. A success that needed the page
     * renderer is stored with `render.engine = WEBVIEW` (see [buildRule]) so the automatic
     * cascade repeats it the same way. Where no renderer took part in the check (rule import)
     * a rendered success cannot occur.
     */
    fun canActivate(outcome: RuleOutcome?): Boolean = outcome is RuleOutcome.Success

    /** Render deadline to store for a checked rule, or null when plain HTTP was enough. */
    fun renderTimeoutFor(outcome: RuleOutcome?): Long? =
        (outcome as? RuleOutcome.Success)?.takeIf { it.usedWebView }?.let { RuleRendererRegistry.timeoutFor(it.renderMs) }

    /**
     * @param activate true only after a successful validation run (R9/R10); otherwise a DRAFT
     * that the cascade never executes.
     */
    fun buildRule(
        id: String,
        domain: String,
        contentSelector: String,
        stripSelectors: List<String>,
        contentType: TargetContentType,
        searchTemplate: String?,
        resultSelector: String?,
        activate: Boolean,
        now: Long = System.currentTimeMillis(),
        /** Non-null for a site whose pages are built by scripts: see [renderTimeoutFor]. */
        renderTimeoutMs: Long? = null,
        /** Target language for [TargetContentType.TRANSLATION] rules (`ru`, `en`, `es`, `pt`, `zh`). */
        targetLanguage: String? = null
    ): CustomLyricsRuleEntity {
        val template = searchTemplate?.trim().orEmpty()
        val active = activate && template.isNotBlank()
        val status = if (active) "ACTIVE" else "DRAFT"
        val json = JSONObject().apply {
            put("schemaVersion", 2)
            put("status", status)
            put("site", JSONObject().apply {
                put("domain", domain)
                put("name", domain)
            })
            if (template.isNotBlank()) {
                put("search", JSONObject().apply {
                    put("urlTemplate", template)
                    resultSelector?.trim()?.takeIf { it.isNotBlank() }?.let { put("resultListSelector", it) }
                })
            }
            if (renderTimeoutMs != null) {
                put("render", JSONObject().apply {
                    put("engine", "WEBVIEW")
                    put("timeoutMs", renderTimeoutMs)
                })
            }
            put("content", JSONObject().apply {
                put("mode", contentType.ruleMode)
                if (contentType == TargetContentType.TRANSLATION) {
                    put("targetLanguage", TranslationLanguages.validated(targetLanguage.orEmpty()))
                }
                put("contentSelector", contentSelector)
                if (contentType == TargetContentType.CHORDS) put("chordsSelector", contentSelector)
                put("stripSelectors", JSONArray(stripSelectors))
                put("lineBreakStrategy", "PRESERVE_BR")
            })
        }.toString()
        return CustomLyricsRuleEntity(
            id = id,
            domain = domain,
            name = domain,
            ruleJson = json,
            isEnabled = active,
            priority = 100,
            createdAt = now,
            updatedAt = now
        )
    }

    fun parseStripSelectors(json: String): List<String> = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).mapNotNull { array.optString(it).takeIf { s -> s.isNotBlank() } }
    }.getOrDefault(emptyList())
}

/** Parameters captured at the moment a SaveRuleDialog check starts (SPEC-TEACH-06, review item 5). */
data class RuleValidationParams(
    val template: String,
    val linkSelector: String,
    val contentType: TargetContentType,
    val contentSelector: String,
    val stripSelectors: List<String> = emptyList()
)

sealed interface RuleValidationState {
    data object Idle : RuleValidationState
    data class Running(val params: RuleValidationParams) : RuleValidationState
    data class Done(val outcome: RuleOutcome, val params: RuleValidationParams) : RuleValidationState
}

/**
 * Pure state/guard helpers for SaveRuleDialog validation: freezes parameters while a check runs
 * and ensures preview/activation strictly match the currently displayed values.
 */
object SaveRuleValidationLogic {
    fun captureParams(
        template: String,
        linkSelector: String,
        contentType: TargetContentType,
        contentSelector: String,
        stripSelectors: List<String> = emptyList()
    ): RuleValidationParams = RuleValidationParams(
        template = template.trim(),
        linkSelector = linkSelector.trim(),
        contentType = contentType,
        contentSelector = contentSelector.trim(),
        stripSelectors = stripSelectors
    )

    fun canEditFields(state: RuleValidationState, isSaving: Boolean): Boolean =
        state !is RuleValidationState.Running && !isSaving

    fun canStartValidation(
        state: RuleValidationState,
        template: String,
        templateError: Boolean,
        isSaving: Boolean
    ): Boolean = canEditFields(state, isSaving) && template.isNotBlank() && !templateError

    fun matchingDone(
        state: RuleValidationState,
        current: RuleValidationParams
    ): RuleValidationState.Done? =
        (state as? RuleValidationState.Done)?.takeIf { it.params == current }

    fun validatedForActivation(
        state: RuleValidationState,
        current: RuleValidationParams
    ): RuleValidationState.Done? =
        matchingDone(state, current)?.takeIf { TeachRuleFactory.canActivate(it.outcome) }
}
