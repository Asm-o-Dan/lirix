package com.lirix.app.feature

import com.lirix.app.feature.lyrics.AmDmChordParser
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.feature.lyrics.MyChordsParser
import com.lirix.app.feature.lyrics.AdditionalLyricsResult
import com.lirix.app.feature.lyrics.KugouLyricsProvider
import com.lirix.app.feature.lyrics.LrcLibWords
import com.lirix.app.feature.lyrics.LyricsOvhProvider
import com.lirix.app.feature.lyrics.AkkordsProProvider
import com.lirix.app.storage.LyricsAttribution
import com.lirix.app.storage.LyricsSourceAttribution
import kotlinx.coroutines.CancellationException
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.LyricsDao
import com.lirix.app.storage.AutomaticLookupCandidate
import com.lirix.app.storage.AutomaticLookupField
import com.lirix.app.feature.lyrics.LookupTarget
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.lirix.app.storage.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Result of lyrics lookup.
 * Contains both plain text lyrics and synchronized karaoke lyrics (LRC timestamps [mm:ss.xx]).
 */
data class LyricsResult(
    val hasLyrics: Boolean,
    val lyricsText: String,
    val source: String,
    val isUserNote: Boolean = false,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val sourceId: String = "",
    val chords: String? = null,
    val sourceAttributionJson: String? = null
)

object LyricsSourceIds {
    const val USER_NOTE = "note:user"
    const val ROOM_CACHE = "cache:room"
    const val LRCLIB = "builtin:lrclib"
    const val AMDM = "builtin:amdm"
    const val MYCHORDS = "builtin:mychords"
    const val KUGOU = "builtin:kugou"
    const val LYRICS_OVH = "builtin:lyrics-ovh"
    const val AKKORDS_PRO = "builtin:akkords-pro"
    const val VSE_PESNI = "builtin:vse-pesni"
    /** Community LRC from LRC Hub: `community:lrc-hub:<entry id>` (spec lrc_hub_v1.md). */
    const val LRC_HUB_PREFIX = "community:lrc-hub:"
    const val NONE = "none"
}

/**
 * Common interface for lyrics retrieval.
 */
interface LyricsProvider {
    suspend fun getLyrics(track: TrackEntity): LyricsResult = getLyrics(track, emptySet(), false)
    suspend fun getLyrics(
        track: TrackEntity,
        rejectedSourceIds: Set<String> = emptySet(),
        forceNetwork: Boolean = false
    ): LyricsResult = getLyrics(track)
}

/**
 * 100% Offline fallback: uses user notes if available.
 */
class OfflineLyricsAdapter : LyricsProvider {

    override suspend fun getLyrics(track: TrackEntity): LyricsResult = getLyrics(track, emptySet(), false)

    override suspend fun getLyrics(
        track: TrackEntity,
        rejectedSourceIds: Set<String>,
        forceNetwork: Boolean
    ): LyricsResult {
        if (LyricsSourceIds.USER_NOTE in rejectedSourceIds) {
            return LyricsResult(
                hasLyrics = false,
                lyricsText = "Текст не добавлен или отклонен",
                source = "Пользовательские заметки",
                isUserNote = false,
                sourceId = LyricsSourceIds.NONE
            )
        }
        return if (track.userNotes.isNotBlank()) {
            LyricsResult(
                hasLyrics = true,
                lyricsText = track.userNotes,
                source = "Пользовательские заметки",
                isUserNote = true,
                plainLyrics = track.userNotes,
                sourceId = LyricsSourceIds.USER_NOTE
            )
        } else {
            LyricsResult(
                hasLyrics = false,
                lyricsText = "Текст для «${track.title}» не добавлен. Вы можете записать свои мысли или любимые строки в заметках к треку.",
                source = "Локальный офлайн-режим",
                isUserNote = false,
                sourceId = LyricsSourceIds.NONE
            )
        }
    }
}

/**
 * HTTP helper for lightweight scraping without heavy external dependencies.
 */
internal object HttpTextClient {
    private const val CONNECT_TIMEOUT_MS = 6000
    private const val READ_TIMEOUT_MS = 8000
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 15; Poco M7 Build/AP3A.240905.015) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

    suspend fun get(urlStr: String, customHeaders: Map<String, String> = emptyMap()): String? = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val url = URL(urlStr)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json,*/*;q=0.8")
                setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
                customHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                instanceFollowRedirects = true
            }

            val code = connection.responseCode
            if (code in 200..299) {
                BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            } else {
                Timber.tag("HttpTextClient").w("HTTP %d for URL: %s", code, urlStr)
                null
            }
        } catch (e: Exception) {
            Timber.tag("HttpTextClient").e(e, "Error fetching %s: %s", urlStr, e.message)
            null
        } finally {
            connection?.disconnect()
        }
    }
}

/**
 * Primary lyrics provider using the free, open LrcLib API (https://lrclib.net).
 * Returns both plain text and synced karaoke LRC lyrics.
 */
class LrcLibLyricsProvider(
    private val httpGet: suspend (String) -> String? = { url -> HttpTextClient.get(url) }
) : LyricsProvider {

    override suspend fun getLyrics(track: TrackEntity): LyricsResult = getLyrics(track, emptySet(), false)

    override suspend fun getLyrics(
        track: TrackEntity,
        rejectedSourceIds: Set<String>,
        forceNetwork: Boolean
    ): LyricsResult {
        if (LyricsSourceIds.LRCLIB in rejectedSourceIds) {
            return LyricsResult(
                hasLyrics = false,
                lyricsText = "Источник LRCLIB отклонен",
                source = "LrcLib",
                sourceId = LyricsSourceIds.NONE
            )
        }

        val cleanTitle = cleanTrackName(track.title)
        val cleanArtist = cleanArtistName(track.artist)

        if (cleanTitle.isBlank() && cleanArtist.isBlank()) {
            return LyricsResult(
                hasLyrics = false,
                lyricsText = "Название трека и исполнитель не указаны",
                source = "LrcLib",
                sourceId = LyricsSourceIds.NONE
            )
        }

        val encodedTrack = URLEncoder.encode(cleanTitle, "UTF-8")
        val encodedArtist = URLEncoder.encode(cleanArtist, "UTF-8")

        // 1. Direct match endpoint: /api/get (requires both artist and track title)
        if (cleanArtist.isNotBlank() && cleanTitle.isNotBlank()) {
            val directUrl = "https://lrclib.net/api/get?artist_name=$encodedArtist&track_name=$encodedTrack"
            try {
                val response = httpGet(directUrl)
                if (!response.isNullOrBlank()) {
                    val synced = JsonHelper.extractStringField(response, "syncedLyrics")
                    val plain = JsonHelper.extractStringField(response, "plainLyrics")

                    if (!synced.isNullOrBlank() || !plain.isNullOrBlank()) {
                        val textToDisplay = (synced ?: plain).orEmpty()
                        return LyricsResult(
                            hasLyrics = true,
                            lyricsText = textToDisplay,
                            source = "LrcLib",
                            isUserNote = false,
                            syncedLyrics = withWordTimes(synced, response),
                            plainLyrics = plain ?: cleanLrcToPlain(synced),
                            sourceId = LyricsSourceIds.LRCLIB
                        )
                    }
                }
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "LrcLib direct fetch failed for %s - %s", cleanArtist, cleanTitle)
            }
        }

        // 2. Search fallback endpoint: /api/search?q=
        val query = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isNotBlank()) {
            val queryUrl = "https://lrclib.net/api/search?q=" + URLEncoder.encode(query, "UTF-8")
            try {
                val searchResponse = httpGet(queryUrl)
                if (!searchResponse.isNullOrBlank()) {
                    val items = JsonHelper.extractJsonArrayObjects(searchResponse)
                    for (item in items) {
                        val synced = JsonHelper.extractStringField(item, "syncedLyrics")
                        val plain = JsonHelper.extractStringField(item, "plainLyrics")
                        if (!synced.isNullOrBlank() || !plain.isNullOrBlank()) {
                            return LyricsResult(
                                hasLyrics = true,
                                lyricsText = (synced ?: plain).orEmpty(),
                                source = "LrcLib (Search)",
                                isUserNote = false,
                                syncedLyrics = withWordTimes(synced, item),
                                plainLyrics = plain ?: cleanLrcToPlain(synced),
                                sourceId = LyricsSourceIds.LRCLIB
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "LrcLib search fallback failed for %s", query)
            }
        }

        return LyricsResult(
            hasLyrics = false,
            lyricsText = "Текст не найден на LrcLib",
            source = "LrcLib",
            sourceId = LyricsSourceIds.NONE
        )
    }

    companion object {
        private const val TAG = "LrcLibLyricsProvider"

        /** LRCLIB sends the times of single words in the same answer; without them the lines stay as they are. */
        private fun withWordTimes(synced: String?, record: String): String? = synced?.let { LrcLibWords.mergeRecord(it, record) }

        fun cleanTrackName(title: String): String {
            var current = title.trim()
            val suffixRegexes = listOf(
                Regex("""(?i)\s*\([^)]*?(remix|edit|mix|version|prod|feat|ft|live|ost|bonus|deluxe|official)[^)]*?\)$"""),
                Regex("""(?i)\s*\[[^\]]*?(remix|edit|mix|version|prod|feat|ft|live|ost|bonus|deluxe|official)[^\]]*?\]$"""),
                Regex("""(?i)\s*-\s*.*?(remix|edit|mix|version|live|radio edit|feat|prod).*?$""")
            )
            var changed = true
            while (changed) {
                changed = false
                for (regex in suffixRegexes) {
                    val replaced = current.replace(regex, "").trim()
                    if (replaced != current && replaced.isNotBlank()) {
                        current = replaced
                        changed = true
                    }
                }
            }
            return current
        }

        fun cleanArtistName(artist: String): String {
            return artist
                .replace(Regex("""(?i)\s*(feat\.|ft\.|,|&).*?$"""), "")
                .trim()
        }

        fun cleanLrcToPlain(lrc: String?): String? {
            if (lrc == null) return null
            return lrc.lines()
                .map { line -> line.replace(Regex("""^\[\d{2}:\d{2}\.\d{2,3}\]"""), "").trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n")
        }
    }
}

/**
 * Scraped content from AmDm.ru containing plain lyrics and formatted chords.
 */
data class AmDmScrapeResult(
    val plainLyrics: String,
    val chords: String?
)



/**
 * Fallback Web Scraper for Russian & Foreign tracks (Genius, Amalgama-Lab, Textpesni, MyChords).
 */
class FallbackLyricsScraper(
    private val httpGet: suspend (String) -> String? = { url -> HttpTextClient.get(url) },
    private val httpGetWithHeaders: suspend (String, Map<String, String>) -> String? = { url, headers -> HttpTextClient.get(url, headers) }
) : LyricsProvider {

    override suspend fun getLyrics(track: TrackEntity): LyricsResult = getLyrics(track, emptySet(), false)

    override suspend fun getLyrics(
        track: TrackEntity,
        rejectedSourceIds: Set<String>,
        forceNetwork: Boolean
    ): LyricsResult {
        val cleanTitle = LrcLibLyricsProvider.cleanTrackName(track.title)
        val cleanArtist = LrcLibLyricsProvider.cleanArtistName(track.artist)

        // 1. Textpesni.com (Russian hits, lyrics, translations)
        if ("builtin:textpesni" !in rejectedSourceIds) {
            val textpesniResult = scrapeTextpesni(cleanArtist, cleanTitle)
            if (textpesniResult != null) {
                return LyricsResult(
                    hasLyrics = true,
                    lyricsText = textpesniResult,
                    source = "Textpesni",
                    plainLyrics = textpesniResult,
                    sourceId = "builtin:textpesni"
                )
            }
        }

        // 2. AmDm.ru (Russian rock, indie, niche songs, chords & lyrics)
        if (LyricsSourceIds.AMDM !in rejectedSourceIds) {
            val amdmResult = scrapeAmDmDetails(cleanArtist, cleanTitle)
            if (amdmResult != null) {
                return LyricsResult(
                    hasLyrics = true,
                    lyricsText = amdmResult.plainLyrics,
                    source = "AmDm",
                    plainLyrics = amdmResult.plainLyrics,
                    sourceId = LyricsSourceIds.AMDM,
                    chords = amdmResult.chords
                )
            }
        }

        // 2.5. MyChords.net (Fallback for AmDm: Russian and foreign songs, chords & lyrics)
        if (LyricsSourceIds.MYCHORDS !in rejectedSourceIds) {
            val myChordsResult = scrapeMyChordsDetails(cleanArtist, cleanTitle)
            if (myChordsResult != null) {
                return LyricsResult(
                    hasLyrics = true,
                    lyricsText = myChordsResult.plainLyrics,
                    source = "MyChords",
                    plainLyrics = myChordsResult.plainLyrics,
                    sourceId = LyricsSourceIds.MYCHORDS,
                    chords = myChordsResult.chords
                )
            }
        }

        // 3. Vse-Pesni.com (Extensive niche & Russian catalog)
        if (LyricsSourceIds.VSE_PESNI !in rejectedSourceIds) {
            val vsePesniResult = scrapeVsePesni(cleanArtist, cleanTitle)
            if (vsePesniResult != null) {
                return LyricsResult(
                    hasLyrics = true,
                    lyricsText = vsePesniResult,
                    source = "Vse-Pesni",
                    plainLyrics = vsePesniResult,
                    sourceId = LyricsSourceIds.VSE_PESNI
                )
            }
        }

        // 4. LyricFind (Global international & multi-language lyrics catalog)
        if ("builtin:lyricfind" !in rejectedSourceIds) {
            val lyricFindResult = scrapeLyricFind(cleanArtist, cleanTitle)
            if (lyricFindResult != null) {
                return LyricsResult(
                    hasLyrics = true,
                    lyricsText = lyricFindResult,
                    source = "LyricFind",
                    plainLyrics = lyricFindResult,
                    sourceId = "builtin:lyricfind"
                )
            }
        }

        // 5. Amalgama-Lab (Foreign lyrics and translations, requires both artist and title)
        if ("builtin:amalgama" !in rejectedSourceIds && cleanArtist.isNotBlank() && cleanTitle.isNotBlank()) {
            val amalgamaResult = scrapeAmalgama(cleanArtist, cleanTitle)
            if (amalgamaResult != null) {
                return LyricsResult(
                    hasLyrics = true,
                    lyricsText = amalgamaResult,
                    source = "Amalgama",
                    plainLyrics = amalgamaResult,
                    sourceId = "builtin:amalgama"
                )
            }
        }

        // 6. Genius (Public web search & lyrics scraping)
        if ("builtin:genius" !in rejectedSourceIds) {
            val geniusResult = scrapeGenius(cleanArtist, cleanTitle)
            if (geniusResult != null) {
                return LyricsResult(
                    hasLyrics = true,
                    lyricsText = geniusResult,
                    source = "Genius",
                    plainLyrics = geniusResult,
                    sourceId = "builtin:genius"
                )
            }
        }

        return LyricsResult(
            hasLyrics = false,
            lyricsText = "Текст не найден в резервных источниках",
            source = "FallbackScraper",
            sourceId = LyricsSourceIds.NONE
        )
    }

    suspend fun scrapeTextpesni(artist: String, title: String): String? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        try {
            val q = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://textpesni.com/search?q=$q"
            val html = httpGet(searchUrl) ?: return null

            val songPathMatch = Regex("""<a\s+[^>]*href=["'](/song/[^"']+)["'][^>]*>(.*?)</a>""").find(html)
                ?: Regex("""<a\s+[^>]*href=["'](https?://textpesni\.com/[^"']+)["'][^>]*>(.*?)</a>""").find(html)
            val songUrl = songPathMatch?.let {
                val candidateText = sanitizeHtml(it.groupValues[2])
                if (!matchesSearchQuery(candidateText, "", title, artist)) return@let null
                val path = it.groupValues[1]
                if (path.startsWith("http")) path else "https://textpesni.com$path"
            } ?: return null

            val songHtml = httpGet(songUrl) ?: return null
            val rawContainers = extractBalancedTags(songHtml, "class=\"song-text\"")
                .ifEmpty { extractBalancedTags(songHtml, "id=\"song-text\"") }
                .ifEmpty { extractBalancedTags(songHtml, "song-text") }

            val rawLyrics = rawContainers.firstOrNull() ?: return null
            val clean = sanitizeHtml(rawLyrics)
            if (clean.length > 50) return clean
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Textpesni scrape error: %s", e.message)
        }
        return null
    }

    suspend fun scrapeAmDmDetails(artist: String, title: String): AmDmScrapeResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        try {
            val q = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://amdm.ru/search/?q=$q"
            val searchHtml = httpGet(searchUrl) ?: return null

            // 1. Strictly isolate search results table (prevents grabbing popular songs from the sidebar)
            val itemsTable = Regex("""(?s)<table[^>]*class=["'][^"']*items[^"']*["'][^>]*>(.*?)</table>""")
                .find(searchHtml)?.groupValues?.get(1) ?: return null

            // 2. Each result row contains artist and song links
            val rowMatches = Regex("""(?s)<td[^>]*>(.*?)</td>""")
                .findAll(itemsTable)

            var matchedSongUrl: String? = null
            for (match in rowMatches) {
                val tdContent = match.groupValues[1]
                val links = Regex("""<a\s+[^>]*href=["']((?:https?://[^/]*amdm\.ru)?/akkordi/[^"']+)["'][^>]*>(.*?)</a>""")
                    .findAll(tdContent)
                    .toList()
                if (links.isEmpty()) continue

                // Find song link (usually second link with more path segments, or with digits)
                val songLink = links.find { it.groupValues[1].contains(Regex("""/akkordi/[^/]+/\d+/|/akkordi/[^/]+/[^/]+/?$""")) && it != links.firstOrNull() }
                    ?: links.lastOrNull()
                    ?: continue

                val candidateUrl = songLink.groupValues[1]
                val candidateTitle = sanitizeHtml(songLink.groupValues[2])
                val candidateArtist = if (links.size > 1 && songLink != links.first()) {
                    sanitizeHtml(links.first().groupValues[2])
                } else {
                    ""
                }

                if (matchesSearchQuery(candidateTitle, candidateArtist, title, artist)) {
                    matchedSongUrl = if (candidateUrl.startsWith("http")) candidateUrl else "https://amdm.ru$candidateUrl"
                    break
                }
            }

            val songUrl = matchedSongUrl ?: return null
            val songHtml = httpGet(songUrl) ?: return null

            val rawContainers = extractBalancedTags(songHtml, "itemprop=\"chordsBlock\"", "pre")
                .ifEmpty { extractBalancedTags(songHtml, "chordsBlock", "pre") }
                .ifEmpty { extractBalancedTags(songHtml, "podbor__text", "pre") }
                .ifEmpty {
                    Regex("""(?s)<pre[^>]*itemprop=["']chordsBlock["'][^>]*>(.*?)</pre>""").find(songHtml)?.let { listOf(it.groupValues[1]) } ?: emptyList()
                }

            val rawLyrics = rawContainers.firstOrNull() ?: return null

            // Strip chords: <div class="podbor__chord"...>...</div>
            val withoutChords = rawLyrics
                .replace(Regex("""(?s)<div[^>]*class=["'][^"']*podbor__chord[^"']*["'][^>]*>.*?</div>"""), "")
                .replace(Regex("""(?s)<div[^>]*class=["'][^"']*podbor__keyword[^"']*["'][^>]*>(.*?)</div>"""), "$1\n")

            val clean = sanitizeHtml(withoutChords)
            if (clean.length < 25) return null

            val chords = AmDmChordParser.parseAmDmHtml(songHtml)
                ?: AmDmChordParser.parseAmDmHtml("<pre itemprop=\"chordsBlock\">$rawLyrics</pre>")

            return AmDmScrapeResult(
                plainLyrics = clean,
                chords = chords
            )
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "AmDm scrape error: %s", e.message)
        }
        return null
    }

    suspend fun scrapeAmDm(artist: String, title: String): String? {
        return scrapeAmDmDetails(artist, title)?.plainLyrics
    }

    suspend fun scrapeMyChordsDetails(artist: String, title: String): MyChordsScrapeResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        try {
            val q = URLEncoder.encode(query, "UTF-8")
            val autocompleteUrl = "https://mychords.net/ru/ajax/autocomplete?q=$q"
            val headers = mapOf("X-Requested-With" to "XMLHttpRequest")
            val jsonResponse = httpGetWithHeaders(autocompleteUrl, headers) ?: return null

            var songUrl: String? = null
            // JSON format: {"suggestions":[{"value":"...","data":{"url":"..."}}]}
            val urlPattern = Regex(""""url"\s*:\s*"([^"]+)"""")
            val urlMatches = urlPattern.findAll(jsonResponse)
            for (match in urlMatches) {
                val candidatePath = match.groupValues[1]
                if (candidatePath.contains("/ru/") && candidatePath.endsWith(".html")) {
                    songUrl = if (candidatePath.startsWith("http")) candidatePath else "https://mychords.net$candidatePath"
                    break
                }
            }

            if (songUrl == null) {
                // Fallback: search for candidate URL anywhere in suggestions
                val fallbackPattern = Regex("""/ru/[^"'\s]+\.html""")
                val fallbackMatch = fallbackPattern.find(jsonResponse)
                if (fallbackMatch != null) {
                    val path = fallbackMatch.value
                    songUrl = if (path.startsWith("http")) path else "https://mychords.net$path"
                }
            }

            val targetUrl = songUrl ?: return null
            val pageHtml = httpGet(targetUrl) ?: return null
            return MyChordsParser.parseMyChordsHtml(pageHtml)
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "MyChords scrape error: %s", e.message)
        }
        return null
    }

    suspend fun scrapeVsePesni(artist: String, title: String): String? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        try {
            val q = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://vse-pesni.com/?s=$q"
            val searchHtml = httpGet(searchUrl) ?: return null

            // 1. Strictly isolate search results list (prevents grabbing popular songs from the sidebar)
            val searchList = Regex("""(?s)<ul[^>]*class=["'][^"']*search-results-list[^"']*["'][^>]*>(.*?)</ul>""")
                .find(searchHtml)?.groupValues?.get(1) ?: return null

            val itemMatches = Regex("""<a\s+[^>]*href=["']((?:https?://vse-pesni\.com)?/song/[^"']+)["'][^>]*>(.*?)</a>""")
                .findAll(searchList)

            var matchedSongUrl: String? = null
            for (item in itemMatches) {
                val candidateUrl = item.groupValues[1]
                val candidateText = sanitizeHtml(item.groupValues[2])
                if (matchesSearchQuery(candidateText, "", title, artist)) {
                    matchedSongUrl = if (candidateUrl.startsWith("http")) candidateUrl else "https://vse-pesni.com$candidateUrl"
                    break
                }
            }

            val songUrl = matchedSongUrl ?: return null
            val songHtml = httpGet(songUrl) ?: return null

            val rawContainers = extractBalancedTags(songHtml, "itemprop=\"lyrics\"", "div")
                .ifEmpty { extractBalancedTags(songHtml, "class=\"can_copy\"", "div") }
                .ifEmpty { extractBalancedTags(songHtml, "song_text", "div") }
                .ifEmpty {
                    Regex("""(?s)<div[^>]*class=["'][^"']*can_copy[^"']*["'][^>]*>(.*?)</div>""").find(songHtml)?.let { listOf(it.groupValues[1]) } ?: emptyList()
                }

            val rawLyrics = rawContainers.firstOrNull() ?: return null

            val withoutWidgets = rawLyrics
                .replace(Regex("""(?s)<div[^>]*class=["'][^"']*custom-html-widget[^"']*["'][^>]*>.*?</div>"""), "")
                .replace(Regex("""(?s)<div[^>]*class=["'][^"']*textwidget[^"']*["'][^>]*>.*?</div>"""), "")
                .replace(Regex("""(?s)<button[^>]*class=["'][^"']*copy-button[^"']*["'][^>]*>.*?</button>"""), "")

            val clean = sanitizeHtml(withoutWidgets)
            if (clean.length > 50) return clean
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "VsePesni scrape error: %s", e.message)
        }
        return null
    }

    suspend fun scrapeLyricFind(artist: String, title: String): String? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        try {
            val q = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://lyrics.lyricfind.com/search?q=$q"
            val searchHtml = httpGet(searchUrl)

            var songUrl: String? = null

            if (searchHtml != null) {
                // Find candidate links like: <a href="/lyrics/artist-slug-title-slug">...</a>
                val linkMatches = Regex("""<a\s+[^>]*href=["']((?:https?://lyrics\.lyricfind\.com)?/lyrics/[^"']+)["'][^>]*>(.*?)</a>""")
                    .findAll(searchHtml)

                for (match in linkMatches) {
                    val candidateUrl = match.groupValues[1]
                    val candidateText = sanitizeHtml(match.groupValues[2])
                    if (matchesSearchQuery(candidateText, "", title, artist)) {
                        songUrl = if (candidateUrl.startsWith("http")) candidateUrl else "https://lyrics.lyricfind.com$candidateUrl"
                        break
                    }
                }
            }

            // Direct slug fallback if search HTML did not yield an exact result
            if (songUrl == null && artist.isNotBlank() && title.isNotBlank()) {
                val artistSlug = transliterateSlug(artist)
                val titleSlug = transliterateSlug(title)
                songUrl = "https://lyrics.lyricfind.com/lyrics/$artistSlug-$titleSlug"
            }

            val targetUrl = songUrl ?: return null
            val songHtml = httpGet(targetUrl) ?: return null

            val rawContainers = extractBalancedTags(songHtml, "class=\"track-lyrics\"", "div")
                .ifEmpty { extractBalancedTags(songHtml, "class=\"lyrics\"", "div") }
                .ifEmpty { extractBalancedTags(songHtml, "class=\"lf-lyrics\"", "div") }
                .ifEmpty { extractBalancedTags(songHtml, "id=\"lyrics\"", "div") }
                .ifEmpty {
                    Regex("""(?s)<(?:div|p)[^>]*class=["'][^"']*(?:track-lyrics|lyrics|lf-lyrics|song-lyrics)[^"']*["'][^>]*>(.*?)</(?:div|p)>""")
                        .findAll(songHtml)
                        .map { it.groupValues[1] }
                        .toList()
                }

            val rawLyrics = rawContainers.firstOrNull() ?: return null
            val clean = sanitizeHtml(rawLyrics)
            if (clean.length > 50) return clean
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "LyricFind scrape error: %s", e.message)
        }
        return null
    }

    private fun transliterateSlug(str: String): String {
        return str.lowercase()
            .replace(Regex("""[^a-z0-9]+"""), "-")
            .trim('-')
    }

    private fun matchesSearchQuery(
        candidateTitle: String,
        candidateArtist: String,
        queryTitle: String,
        queryArtist: String
    ): Boolean {
        if (queryTitle.isBlank() && queryArtist.isBlank()) return true

        fun tokenize(str: String): Set<String> {
            return str.lowercase()
                .replace(Regex("""[^\p{L}\p{Nd}]+"""), " ")
                .split(" ")
                .map { it.trim() }
                .filter { it.length >= 2 }
                .toSet()
        }

        val titleTokens = tokenize(queryTitle)
        val artistTokens = tokenize(queryArtist)
        val candidateTokens = tokenize("$candidateTitle $candidateArtist")

        if (titleTokens.isNotEmpty()) {
            val matchesTitle = titleTokens.any { it in candidateTokens }
            if (!matchesTitle) return false
        }

        if (artistTokens.isNotEmpty() && candidateArtist.isNotBlank()) {
            val matchesArtist = artistTokens.any { it in candidateTokens }
            if (!matchesArtist && titleTokens.isEmpty()) return false
        }

        return true
    }

    suspend fun scrapeAmalgama(artist: String, title: String): String? {
        if (artist.isBlank() || title.isBlank()) return null
        try {
            val translitArtist = transliterateForUrl(artist)
            val translitTitle = transliterateForUrl(title)
            val firstLetter = translitArtist.firstOrNull()?.toString() ?: "a"

            val url = "https://www.amalgama-lab.com/songs/$firstLetter/$translitArtist/$translitTitle.html"
            val html = httpGet(url) ?: return null

            val originalLines = Regex("""(?s)<div class=["']original["']>(.*?)</div>""").findAll(html)
                .map { sanitizeHtml(it.groupValues[1]) }
                .filter { it.isNotBlank() }
                .toList()

            if (originalLines.isNotEmpty()) {
                val fullLyrics = originalLines.joinToString("\n")
                if (fullLyrics.length > 50) return fullLyrics
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Amalgama scrape error: %s", e.message)
        }
        return null
    }

    suspend fun scrapeGenius(artist: String, title: String): String? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        try {
            val q = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://genius.com/api/search/multi?per_page=3&q=$q"
            val jsonStr = httpGet(searchUrl) ?: return null

            // Try extracting song URL via regex/JsonHelper for robust execution on JVM tests and Android ART
            val urlRegex = Regex(""""url"\s*:\s*"(https://genius\.com/[^"]+)"""")
            val songUrl = urlRegex.find(jsonStr)?.groupValues?.get(1)
                ?: run {
                    try {
                        val root = JSONObject(jsonStr)
                        val sections = root.optJSONObject("response")?.optJSONArray("sections")
                        if (sections != null) {
                            for (i in 0 until sections.length()) {
                                val section = sections.getJSONObject(i)
                                if (section.optString("type") == "song") {
                                    val hits = section.optJSONArray("hits")
                                    if (hits != null && hits.length() > 0) {
                                        return@run hits.getJSONObject(0).optJSONObject("result")?.optString("url")
                                    }
                                }
                            }
                        }
                        null
                    } catch (e: Throwable) {
                        null
                    }
                }

            if (songUrl.isNullOrBlank()) return null

            val pageHtml = httpGet(songUrl) ?: return null

            // Extract all balanced data-lyrics-container divs without truncation from internal divs
            val rawContainers = extractBalancedTags(pageHtml, "data-lyrics-container=\"true\"")
                .ifEmpty {
                    // Fallback regex if data-lyrics-container has alternative formatting
                    Regex("""(?s)<div[^>]*data-lyrics-container=["']true["'][^>]*>(.*?)</div>""")
                        .findAll(pageHtml)
                        .map { it.groupValues[1] }
                        .toList()
                }

            val containers = rawContainers
                .map { sanitizeHtml(it) }
                .filter { it.isNotBlank() }

            if (containers.isNotEmpty()) {
                val full = containers.joinToString("\n\n")
                if (full.length > 50) return full
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Genius scrape error: %s", e.message)
        }
        return null
    }

    private fun sanitizeHtml(html: String): String {
        val textWithoutTags = html
            // Remove Genius contributor headers / excluded sections
            .replace(Regex("""(?s)<div[^>]*data-exclude-from-selection=["']true["'][^>]*>.*?</div>"""), "")
            .replace(Regex("""(?s)<script.*?</script>"""), "")
            .replace(Regex("""(?s)<style.*?</style>"""), "")
            .replace(Regex("""(?i)<br\s*/?>"""), "\n")
            .replace(Regex("""(?i)</p>"""), "\n\n")
            .replace(Regex("""<[^>]+>"""), "")

        return decodeHtmlEntities(textWithoutTags)
            .lines()
            .map { it.trimEnd() }
            .filterNot { line ->
                // Filter out non-lyric Genius artifacts
                val trimmed = line.trim()
                trimmed.contains("Contributors") || trimmed.contains("Translations")
            }
            .fold(mutableListOf<String>()) { acc, line ->
                if (line.isNotBlank() || (acc.isNotEmpty() && acc.last().isNotBlank())) {
                    acc.add(line)
                }
                acc
            }
            .joinToString("\n")
            .trim()
    }

    private fun decodeHtmlEntities(text: String): String {
        return text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&laquo;", "«")
            .replace("&raquo;", "»")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("""&#(\d+);""")) { match ->
                val code = match.groupValues[1].toIntOrNull()
                if (code != null && code in 1..0x10FFFF) {
                    try {
                        String(Character.toChars(code))
                    } catch (e: Exception) {
                        match.value
                    }
                } else match.value
            }
            .replace(Regex("""&#x([0-9a-fA-F]+);""")) { match ->
                val code = match.groupValues[1].toIntOrNull(16)
                if (code != null && code in 1..0x10FFFF) {
                    try {
                        String(Character.toChars(code))
                    } catch (e: Exception) {
                        match.value
                    }
                } else match.value
            }
    }

    private fun transliterateForUrl(str: String): String {
        return str.lowercase()
            .replace(Regex("""[^a-z0-9_]+"""), "_")
            .trim('_')
    }

    companion object {
        private const val TAG = "FallbackLyricsScraper"

        /**
         * Extracts full content of HTML tags matching an attribute marker,
         * correctly tracking tag nesting depth so nested tags don't prematurely close the container.
         */
        fun extractBalancedTags(
            html: String,
            attributeMarker: String,
            tagName: String = "div"
        ): List<String> {
            val results = mutableListOf<String>()
            val openPrefix = "<$tagName"
            val closeTag = "</$tagName>"
            var idx = 0

            while (idx < html.length) {
                val markerIdx = html.indexOf(attributeMarker, idx)
                if (markerIdx == -1) break

                val tagStart = html.lastIndexOf(openPrefix, markerIdx)
                if (tagStart == -1) {
                    idx = markerIdx + attributeMarker.length
                    continue
                }

                val contentStart = html.indexOf('>', markerIdx)
                if (contentStart == -1) break
                val innerStart = contentStart + 1

                var depth = 1
                var curr = innerStart

                while (depth > 0 && curr < html.length) {
                    val nextOpen = html.indexOf(openPrefix, curr)
                    val nextClose = html.indexOf(closeTag, curr)

                    if (nextClose == -1) break

                    if (nextOpen != -1 && nextOpen < nextClose) {
                        depth++
                        curr = nextOpen + openPrefix.length
                    } else {
                        depth--
                        if (depth == 0) {
                            results.add(html.substring(innerStart, nextClose))
                        }
                        curr = nextClose + closeTag.length
                    }
                }
                idx = curr.coerceAtLeast(markerIdx + attributeMarker.length)
            }
            return results
        }
    }
}

/**
 * Aggregated lyrics engine that chains:
 * 1. Room Cache (plainLyrics / syncedLyrics from TrackEntity)
 * 2. User Notes
 * 3. LrcLib Provider (Fast API with synced LRC karaoke)
 * 4. Fallback Scrapers (Genius / Amalgama / Textpesni)
 *
 * Automatically saves retrieved lyrics back to Room via onLyricsDiscovered callback.
 */
// Reuse source cooldown/missing caches across per-screen/per-track aggregator instances.
private val additionalKugou by lazy { KugouLyricsProvider() }
private val additionalAkkords by lazy { AkkordsProProvider() }
private val additionalOvh by lazy { LyricsOvhProvider() }

class AggregatedLyricsProvider(
    private val lrcLibProvider: LyricsProvider? = LrcLibLyricsProvider(),
    private val fallbackScraper: LyricsProvider? = FallbackLyricsScraper(),
    private val offlineAdapter: LyricsProvider = OfflineLyricsAdapter(),
    private val lyricsDao: LyricsDao? = null,
    private val customRuleFactory: ((CustomLyricsRuleEntity) -> LyricsProvider)? = null,
    private val onLyricsDiscovered: (suspend (trackKey: String, plain: String?, synced: String?) -> Unit)? = null,
    private val additionalLookup: (suspend (String, TrackEntity) -> AdditionalLyricsResult?)? = null,
    /** Community LRC (LRC Hub), asked after the user's rules and before LRCLIB; inactive unless switched on. */
    private val lrcHubProvider: LyricsProvider? = null
) : LyricsProvider {

    /** Automatic recovery is side-effect free and never treats private notes as song words. */
    suspend fun acquireAutomatic(track: TrackEntity, target: LookupTarget, rejectedSourceIds: Set<String>): AutomaticLookupCandidate {
        currentCoroutineContext().ensureActive()
        val cleanTrack = track.copy(userNotes = "", plainLyrics = null, syncedLyrics = null)
        val rejected = rejectedSourceIds + LyricsSourceIds.USER_NOTE
        // "Wrong chords" rejects a source for chords only; its words stay acceptable.
        val chordRejected = com.lirix.app.storage.ContentRejection.forChords(rejected)
        if (target == LookupTarget.CHORDS) return AutomaticLookupCandidate(chords = fetchAutomaticChordTabs(cleanTrack, chordRejected))
        suspend fun attempt(provider: LyricsProvider?, knownId: String? = null): LyricsResult? {
            currentCoroutineContext().ensureActive()
            if (knownId != null && knownId in rejected) return null
            val result = try { provider?.getLyrics(cleanTrack, rejected, true) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            currentCoroutineContext().ensureActive()
            val id = result?.sourceId.orEmpty()
            return result?.copy(sourceId = id)?.takeIf { !it.isUserNote && id.isNotBlank() &&
                id !in rejected && id !in setOf(LyricsSourceIds.NONE, LyricsSourceIds.ROOM_CACHE) &&
                (!it.plainLyrics.isNullOrBlank() || !it.syncedLyrics.isNullOrBlank() || it.hasLyrics && it.lyricsText.isNotBlank()) }
        }
        suspend fun candidate(result: LyricsResult): AutomaticLookupCandidate {
            val plain = result.plainLyrics ?: result.lyricsText.takeIf { result.syncedLyrics.isNullOrBlank() }
            val attribution = LyricsAttribution.decode(result.sourceAttributionJson)
            fun field(text: String, origin: LyricsSourceAttribution?) = AutomaticLookupField(text,
                origin?.sourceId ?: result.sourceId, origin?.sourceUrl, origin?.author)
            val ownChords = result.chords?.takeIf { it.isNotBlank() }?.let { field(it, attribution.chords) }
                ?.takeIf { it.sourceId !in chordRejected }
            return AutomaticLookupCandidate(plain?.takeIf { it.isNotBlank() }?.let { field(it, attribution.lyrics) },
                result.syncedLyrics?.takeIf { it.isNotBlank() }?.let { field(it, attribution.lyrics) },
                ownChords ?: fetchAutomaticChordTabs(cleanTrack, chordRejected))
        }
        for (rule in lyricsDao?.getActiveRules().orEmpty()) {
            val id = "rule:${rule.id}"
            if (id in rejected) continue
            attempt(customRuleFactory?.invoke(rule) ?: CustomRuleLyricsProvider(rule), id)?.let { return candidate(it) }
        }
        attempt(lrcHubProvider)?.takeIf { it.sourceId.startsWith(LyricsSourceIds.LRC_HUB_PREFIX) }?.let { return candidate(it) }
        val primary = attempt(lrcLibProvider, LyricsSourceIds.LRCLIB)
        if (!primary?.syncedLyrics.isNullOrBlank()) return candidate(primary!!)
        currentCoroutineContext().ensureActive()
        val extra = if (LyricsSourceIds.KUGOU in rejected) null
            else if (additionalLookup != null) additionalLookup.invoke(LyricsSourceIds.KUGOU, cleanTrack)
            else if (fallbackScraper is FallbackLyricsScraper && LyricsSourceIds.KUGOU !in rejected)
                additionalKugou.find(cleanTrack.title, cleanTrack.artist) else null
        if (extra != null && extra.sourceId !in rejected) {
            return AutomaticLookupCandidate(
                primary?.plainLyrics?.let { AutomaticLookupField(it, primary.sourceId) }
                    ?: extra.plainLyrics?.let { AutomaticLookupField(it, extra.sourceId, extra.sourceUrl, extra.author) },
                extra.syncedLyricsLrc?.let { AutomaticLookupField(it, extra.sourceId, extra.sourceUrl, extra.author) },
                extra.chordsText?.takeIf { extra.sourceId !in chordRejected }?.let { AutomaticLookupField(it, extra.sourceId, extra.sourceUrl, extra.author) }
                    ?: fetchAutomaticChordTabs(cleanTrack, chordRejected))
        }
        if (primary != null) return candidate(primary)
        attempt(fallbackScraper)?.let { return candidate(it) }
        for (id in listOf(LyricsSourceIds.AKKORDS_PRO, LyricsSourceIds.LYRICS_OVH)) {
            currentCoroutineContext().ensureActive()
            if (id in rejected) continue
            val extra = if (additionalLookup != null) additionalLookup.invoke(id, cleanTrack)
                else if (fallbackScraper is FallbackLyricsScraper) when (id) {
                    LyricsSourceIds.AKKORDS_PRO -> additionalAkkords.find(cleanTrack.title, cleanTrack.artist)
                    else -> additionalOvh.find(cleanTrack.title, cleanTrack.artist)
                } else null
            if (extra != null && extra.sourceId !in rejected) return AutomaticLookupCandidate(
                extra.plainLyrics?.let { AutomaticLookupField(it, extra.sourceId, extra.sourceUrl, extra.author) },
                extra.syncedLyricsLrc?.let { AutomaticLookupField(it, extra.sourceId, extra.sourceUrl, extra.author) },
                extra.chordsText?.takeIf { extra.sourceId !in chordRejected }?.let { AutomaticLookupField(it, extra.sourceId, extra.sourceUrl, extra.author) })
        }
        return AutomaticLookupCandidate()
    }

    private suspend fun fetchAutomaticChordTabs(track: TrackEntity, rejectedSourceIds: Set<String>): AutomaticLookupField? {
        currentCoroutineContext().ensureActive()
        try {
            if (fallbackScraper is FallbackLyricsScraper) {
                val artist = LrcLibLyricsProvider.cleanArtistName(track.artist)
                val title = LrcLibLyricsProvider.cleanTrackName(track.title)
                if (LyricsSourceIds.AMDM !in rejectedSourceIds) {
                    val chords = fallbackScraper.scrapeAmDmDetails(artist, title)?.chords
                    currentCoroutineContext().ensureActive()
                    if (!chords.isNullOrBlank()) return AutomaticLookupField(chords, LyricsSourceIds.AMDM)
                }
                currentCoroutineContext().ensureActive()
                if (LyricsSourceIds.MYCHORDS !in rejectedSourceIds) {
                    val chords = fallbackScraper.scrapeMyChordsDetails(artist, title)?.chords
                    currentCoroutineContext().ensureActive()
                    if (!chords.isNullOrBlank()) return AutomaticLookupField(chords, LyricsSourceIds.MYCHORDS)
                }
            } else {
                val result = fallbackScraper?.getLyrics(track, rejectedSourceIds + LyricsSourceIds.USER_NOTE, true)
                currentCoroutineContext().ensureActive()
                if (result != null && !result.isUserNote && result.sourceId !in rejectedSourceIds &&
                    result.sourceId !in setOf("", LyricsSourceIds.NONE, LyricsSourceIds.USER_NOTE) && !result.chords.isNullOrBlank())
                    return AutomaticLookupField(result.chords, result.sourceId)
            }
            currentCoroutineContext().ensureActive()
            if (LyricsSourceIds.AKKORDS_PRO !in rejectedSourceIds) {
                val extra = if (additionalLookup != null) additionalLookup.invoke(LyricsSourceIds.AKKORDS_PRO, track)
                    else if (fallbackScraper is FallbackLyricsScraper) additionalAkkords.find(track.title, track.artist) else null
                val chords = extra?.chordsText
                if (extra != null && extra.sourceId !in rejectedSourceIds && !chords.isNullOrBlank())
                    return AutomaticLookupField(chords, extra.sourceId, extra.sourceUrl, extra.author)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* A legacy null/error remains unresolved, never confirmed absence. */ }
        currentCoroutineContext().ensureActive()
        return null
    }

    override suspend fun getLyrics(track: TrackEntity) = getLyrics(track, emptySet(), false)

    override suspend fun getLyrics(track: TrackEntity, rejectedSourceIds: Set<String>, forceNetwork: Boolean): LyricsResult {
        val extra = mutableMapOf<String, AdditionalLyricsResult?>()
        suspend fun additional(id: String): AdditionalLyricsResult? {
            if (id in rejectedSourceIds) return null
            if (extra.containsKey(id)) return extra[id]
            val hit = if (additionalLookup != null) additionalLookup.invoke(id, track)
                else if (fallbackScraper is FallbackLyricsScraper) when (id) {
                    LyricsSourceIds.KUGOU -> {
                        val snapshot = com.lirix.app.ingestion.MediaSessionCollector.livePlaybackFlow.value
                        val duration = snapshot?.takeIf { it.title == track.title && it.artist == track.artist }?.durationMs
                        additionalKugou.find(track.title, track.artist, duration)
                    }
                    LyricsSourceIds.AKKORDS_PRO -> additionalAkkords.find(track.title, track.artist)
                    LyricsSourceIds.LYRICS_OVH -> additionalOvh.find(track.title, track.artist)
                    else -> null
                } else null // Explicitly disabling/replacing web scrapers also disables their new default backends.
            extra[id] = hit
            return hit
        }
        fun converted(hit: AdditionalLyricsResult): LyricsResult {
            val attribution = LyricsSourceAttribution(hit.sourceId, hit.sourceUrl, hit.author)
            return LyricsResult(true, hit.syncedLyricsLrc ?: hit.plainLyrics ?: hit.chordsText.orEmpty(), hit.sourceName,
                syncedLyrics = hit.syncedLyricsLrc, plainLyrics = hit.plainLyrics, sourceId = hit.sourceId, chords = hit.chordsText,
                sourceAttributionJson = LyricsAttribution(
                    attribution.takeIf { !hit.plainLyrics.isNullOrBlank() || !hit.syncedLyricsLrc.isNullOrBlank() },
                    attribution.takeIf { !hit.chordsText.isNullOrBlank() }).encode())
        }
        suspend fun finish(result: LyricsResult): LyricsResult {
            var enriched = result
            if (result.chords.isNullOrBlank()) {
                val oldChords = fetchChordTabs(track, rejectedSourceIds, forceNetwork)
                if (!oldChords.isNullOrBlank()) enriched = result.copy(chords = oldChords)
                else additional(LyricsSourceIds.AKKORDS_PRO)?.takeIf { !it.chordsText.isNullOrBlank() }?.let { chords ->
                    val old = LyricsAttribution.decode(result.sourceAttributionJson)
                    enriched = result.copy(chords = chords.chordsText,
                        sourceAttributionJson = old.copy(chords = LyricsSourceAttribution(chords.sourceId, chords.sourceUrl, chords.author)).encode())
                }
            }
            onLyricsDiscovered?.invoke(track.trackKey, enriched.plainLyrics, enriched.syncedLyrics)
            return enriched
        }
        if (!forceNetwork && LyricsSourceIds.ROOM_CACHE !in rejectedSourceIds && (!track.syncedLyrics.isNullOrBlank() || !track.plainLyrics.isNullOrBlank())) {
            val cache = lyricsDao?.getLyrics(track.trackKey)
            return LyricsResult(true, track.syncedLyrics ?: track.plainLyrics.orEmpty(), "Локальный кэш Room",
                syncedLyrics = track.syncedLyrics, plainLyrics = track.plainLyrics, sourceId = LyricsSourceIds.ROOM_CACHE,
                chords = cache?.chordsAmDm, sourceAttributionJson = cache?.sourceAttributionJson)
        }
        if (LyricsSourceIds.USER_NOTE !in rejectedSourceIds && track.userNotes.isNotBlank()) {
            val note = offlineAdapter.getLyrics(track, rejectedSourceIds, forceNetwork)
            if (note.hasLyrics && note.sourceId !in rejectedSourceIds) return note
        }
        for (rule in lyricsDao?.getActiveRules().orEmpty()) {
            if ("rule:${rule.id}" in rejectedSourceIds) continue
            val result = (customRuleFactory?.invoke(rule) ?: CustomRuleLyricsProvider(rule)).getLyrics(track, rejectedSourceIds, forceNetwork)
            if (result.hasLyrics && result.sourceId !in rejectedSourceIds) return finish(result.copy(sourceId = result.sourceId.ifBlank { "rule:${rule.id}" }))
        }
        val community = try { lrcHubProvider?.getLyrics(track, rejectedSourceIds, forceNetwork) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        if (community != null && community.hasLyrics && community.sourceId.startsWith(LyricsSourceIds.LRC_HUB_PREFIX) &&
            community.sourceId !in rejectedSourceIds) return finish(community)
        val primary = if (LyricsSourceIds.LRCLIB !in rejectedSourceIds) lrcLibProvider?.getLyrics(track, rejectedSourceIds, forceNetwork)
            ?.takeIf { it.hasLyrics && it.sourceId !in rejectedSourceIds } else null
        if (!primary?.syncedLyrics.isNullOrBlank()) return finish(primary!!.copy(sourceId = primary.sourceId.ifBlank { LyricsSourceIds.LRCLIB }))
        // A plain-only LRCLIB hit must still allow a genuine synced backend to contribute.
        additional(LyricsSourceIds.KUGOU)?.let { hit ->
            val result = converted(hit)
            return finish(result.copy(plainLyrics = primary?.plainLyrics ?: result.plainLyrics))
        }
        if (primary != null) return finish(primary.copy(sourceId = primary.sourceId.ifBlank { LyricsSourceIds.LRCLIB }))
        fallbackScraper?.getLyrics(track, rejectedSourceIds, forceNetwork)?.takeIf { it.hasLyrics && it.sourceId !in rejectedSourceIds }?.let {
            return finish(it.copy(sourceId = it.sourceId.ifBlank { LyricsSourceIds.AMDM }))
        }
        additional(LyricsSourceIds.AKKORDS_PRO)?.let { return finish(converted(it)) }
        additional(LyricsSourceIds.LYRICS_OVH)?.let { return finish(converted(it)) }
        return if (LyricsSourceIds.USER_NOTE !in rejectedSourceIds) offlineAdapter.getLyrics(track, rejectedSourceIds, forceNetwork)
            else LyricsResult(false, "Текст не найден в доступных базах", "Система", sourceId = LyricsSourceIds.NONE)
    }

    private suspend fun fetchChordTabs(track: TrackEntity, rejected: Set<String>, forceNetwork: Boolean): String? {
        return try {
            if (fallbackScraper is FallbackLyricsScraper) {
                val artist = LrcLibLyricsProvider.cleanArtistName(track.artist)
                val title = LrcLibLyricsProvider.cleanTrackName(track.title)
                if (LyricsSourceIds.AMDM !in rejected) fallbackScraper.scrapeAmDmDetails(artist, title)?.chords?.takeIf { it.isNotBlank() }?.let { return it }
                if (LyricsSourceIds.MYCHORDS !in rejected) fallbackScraper.scrapeMyChordsDetails(artist, title)?.chords?.takeIf { it.isNotBlank() }?.let { return it }
                null
            } else fallbackScraper?.getLyrics(track, rejected, forceNetwork)?.chords
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }
}

/**
 * Lightweight zero-dependency JSON parser helper for strings and objects.
 * Guarantees correct execution on both Android ART and JVM unit test runners.
 */
internal object JsonHelper {

    fun extractStringField(json: String, fieldName: String): String? {
        val pattern = Regex(""""$fieldName"\s*:\s*("(?:\\.|[^"\\])*"|null)""")
        val match = pattern.find(json) ?: return null
        val rawValue = match.groupValues[1]
        if (rawValue == "null") return null

        // Unescape standard JSON escape sequences
        val unquoted = rawValue.substring(1, rawValue.length - 1)
        return unquoted
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace(Regex("""\\u([0-9a-fA-F]{4})""")) { m ->
                m.groupValues[1].toInt(16).toChar().toString()
            }
    }

    fun extractJsonArrayObjects(json: String): List<String> {
        val list = mutableListOf<String>()
        var depth = 0
        var inQuotes = false
        var isEscaped = false
        var startIdx = -1

        for (i in json.indices) {
            val c = json[i]
            if (isEscaped) {
                isEscaped = false
                continue
            }
            if (c == '\\') {
                isEscaped = true
                continue
            }
            if (c == '"') {
                inQuotes = !inQuotes
                continue
            }
            if (!inQuotes) {
                if (c == '{') {
                    if (depth == 0) startIdx = i
                    depth++
                } else if (c == '}') {
                    depth--
                    if (depth == 0 && startIdx != -1) {
                        list.add(json.substring(startIdx, i + 1))
                        startIdx = -1
                    }
                }
            }
        }
        return list
    }
}
