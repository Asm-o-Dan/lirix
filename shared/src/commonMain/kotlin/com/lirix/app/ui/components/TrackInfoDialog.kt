package com.lirix.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.lirix.app.storage.*
import com.lirix.app.translations.*
import com.lirix.app.ui.i18n.LirixStrings
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine

data class TrackInfoSource(val kind: String, val source: String, val author: String?, val url: String?)

/** Source id prefix of community LRC entries (`community:lrc-hub:<entry id>`, spec lrc_hub_v1.md). */
private const val LRC_HUB_SOURCE_PREFIX = "community:lrc-hub:"

/** Presentation only: no source lookup or network request is performed by track information. */
fun trackInfoSources(cache: LyricsCacheEntity?, translations: List<SongTranslationEntity>): List<TrackInfoSource> {
    fun isLrcHub(id: String): Boolean = id.lowercase().let { it.startsWith(LRC_HUB_SOURCE_PREFIX) || it == "lrc hub" }
    fun name(id: String): String = when (id.lowercase()) {
        "builtin:lrclib", "lrclib" -> "LRCLIB"
        "builtin:amdm", "amdm" -> "AmDm"
        "builtin:mychords", "mychords" -> "MyChords"
        "builtin:akkords-pro" -> "Akkords.pro"
        "builtin:lyrics-ovh" -> "lyrics.ovh"
        "builtin:kugou" -> "KuGou"
        else -> when {
            isManualLyricsProvider(id) -> LirixStrings.message("Сохранено вами")
            isLrcHub(id) -> LirixStrings.message("Хаб LRC")
            else -> id
        }
    }
    /** A hub entry is signed by an anonymous key; its stored author is `key:<key id>`. */
    fun author(id: String, value: String?): String? {
        val author = value?.takeIf { it.isNotBlank() } ?: return null
        return if (isLrcHub(id) && author.startsWith("key:")) LirixStrings.message("ID ключа {0}", author.removePrefix("key:")) else author
    }
    val attribution = LyricsAttribution.decode(cache?.sourceAttributionJson)
    val sources = mutableListOf<TrackInfoSource>()
    fun add(kind: String, value: LyricsSourceAttribution?, hasContent: Boolean) {
        val id = value?.sourceId ?: cache?.provider?.takeIf { hasContent && it.isNotBlank() } ?: return
        val knownChordProvider = id.lowercase() in setOf("builtin:amdm", "amdm", "builtin:mychords", "mychords",
            "builtin:akkords-pro", "akkords.pro", "amdm / mychords") || isManualLyricsProvider(id)
        val sourceName = if (kind == LirixStrings.message("Аккорды") && value == null && !knownChordProvider) LirixStrings.message("Источник не сохранён") else name(id)
        sources += TrackInfoSource(kind, sourceName, author(id, value?.author), value?.sourceUrl)
    }
    add(LirixStrings.message("Текст"), attribution.lyrics, !cache?.plainLyrics.isNullOrBlank() || !cache?.syncedLyricsLrc.isNullOrBlank())
    add(LirixStrings.message("Аккорды"), attribution.chords, !cache?.chordsAmDm.isNullOrBlank())
    translations.take(8).forEach { row ->
        val document = runCatching { TranslationDocuments.decode(row.documentJson) }.getOrNull() ?: return@forEach
        sources += TrackInfoSource(LirixStrings.message("Перевод · {0}", TranslationLanguages.labels[document.language] ?: document.language),
            document.sourceName, document.translator.takeIf { it.isNotBlank() }, document.sourceUrl)
    }
    return sources.distinct()
}

fun trackInfoPublicUrl(value: String?): String? = value?.takeIf {
    it.length <= 4000 && Regex("https://[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?(?::443)?(?:/[^\\s]*)?").matches(it) &&
        !Regex("[?&](?:accesskey|token|secret)=", RegexOption.IGNORE_CASE).containsMatchIn(it)
}

/** Host of a public source link without `www.` ("amalgama-lab.com"); null for anything [trackInfoPublicUrl] refuses. */
fun trackInfoHost(value: String?): String? = trackInfoPublicUrl(value)
    ?.removePrefix("https://")?.substringBefore('/')?.substringBefore(':')?.lowercase()?.removePrefix("www.")

/**
 * A public source link as one readable line: host and path without scheme, `www.`, query,
 * fragment or trailing slash ("amalgama-lab.com/songs/s/slipknot/nero_forte.html").
 */
fun trackInfoDisplayUrl(value: String?): String? {
    val url = trackInfoPublicUrl(value) ?: return null
    val host = trackInfoHost(url) ?: return null
    val path = url.removePrefix("https://").substringAfter('/', "").substringBefore('?').substringBefore('#').trimEnd('/')
    return if (path.isEmpty()) host else "$host/$path"
}

/** Side of the album cover at the top of «Инфо о треке»; callers size their picture to it. */
val TrackInfoArtworkSize = 176.dp

/**
 * «Инфо о треке» as an editorial sheet, identical on Android and Desktop: the track title as the
 * serif heading, artist and album as the lead, then a ledger per source (where the lyrics,
 * chords and translations came from, who made them and a link out) and the stored catalogue
 * data. Reads only the local database; no network request is made.
 *
 * [artwork] is the album cover drawn by the platform (Android passes `AlbumArtImage` for a
 * locally stored cover; null — no cover, nothing is drawn). It is framed here at
 * [TrackInfoArtworkSize] above the heading and scrolls with the body, so «Закрыть» stays in view.
 */
@Composable
fun TrackInfoDialog(track: TrackEntity, lyricsDao: LyricsDao, translationsDao: SongTranslationDao,
                    language: String = "ru",
                    /** Stored catalogue metadata of this track; null hides the section (platforms without the feature). */
                    metadata: kotlinx.coroutines.flow.Flow<com.lirix.app.storage.TrackMetadataEntity?>? = null,
                    metadataEnabled: Boolean = false,
                    artwork: (@Composable () -> Unit)? = null,
                    onSaveManualGenre: ((String) -> Unit)? = null,
                    onDismiss: () -> Unit) {
    val c = LirixThemeTokens.colors
    val uri = LocalUriHandler.current
    var sources by remember(track.trackKey, language) { mutableStateOf<List<TrackInfoSource>>(emptyList()) }
    var loading by remember(track.trackKey, language) { mutableStateOf(true) }
    var error by remember(track.trackKey, language) { mutableStateOf<String?>(null) }
    LaunchedEffect(track.trackKey, lyricsDao, translationsDao, language) {
        try {
            combine(lyricsDao.observeLyrics(track.trackKey), translationsDao.observe(track.trackKey, language)) { cache, saved ->
                trackInfoSources(cache, saved)
            }.collect { currentSources ->
                sources = currentSources
                loading = false
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { loading = false; error = LirixStrings.message("Не удалось прочитать информацию об источниках") }
    }
    val trackMetadata = metadata?.let { flow -> remember(track.trackKey, flow) { flow }.collectAsState(initial = null).value }
    val lead = listOf(track.artist, track.album).map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · ").ifEmpty { null }
    val sourceLabel = LirixStrings.message("Источник")
    val authorLabel = LirixStrings.message("Автор")
    val openLabel = LirixStrings.message("Открыть источник")
    EditorialSheet(
        onDismiss = onDismiss,
        kicker = LirixStrings.message("Инфо о треке"),
        title = track.title,
        lead = lead,
        titleModifier = Modifier.testTag("track-info-title"),
        modifier = Modifier.testTag("track-info"),
        artwork = artwork?.let { cover -> @Composable { TrackInfoArtwork(cover) } },
        actions = { EditorialPrimaryButton(LirixStrings.message("Закрыть"), onClick = onDismiss, modifier = Modifier.testTag("track-info-close")) }
    ) {
        when {
            loading -> Note(LirixStrings.message("Загружаем информацию…"))
            sources.isEmpty() -> Note(LirixStrings.message("Сведения об источниках пока не сохранены"))
        }
        sources.forEach { source ->
            EditorialLabel(source.kind)
            EditorialLedgerRow(sourceLabel, source.source, spoken = LirixStrings.message("Источник: {0}", source.source))
            source.author?.let { EditorialLedgerRow(authorLabel, it, spoken = LirixStrings.message("Автор: {0}", it)) }
            trackInfoPublicUrl(source.url)?.let { url ->
                Spacer(Modifier.height(8.dp))
                EditorialLinkRow(
                    title = openLabel,
                    detail = trackInfoDisplayUrl(url) ?: url,
                    spoken = "$openLabel: ${trackInfoHost(url) ?: url}",
                    onClick = { runCatching { uri.openUri(url) }.onFailure { error = LirixStrings.message("Не удалось открыть источник") } },
                    modifier = Modifier.testTag("track-info-link")
                )
            }
        }
        error?.let { Note(it) }
        if (metadata != null || onSaveManualGenre != null) {
            TrackMetadataSection(trackMetadata, metadataEnabled, Modifier.padding(top = 4.dp), onSaveManualGenre = onSaveManualGenre)
        }
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * The cover as a print on the sheet: a square of [TrackInfoArtworkSize], the theme's card corner
 * (kept crisp, 8–14 dp) and a 1 dp `borderSubtle` frame drawn over the picture's edge.
 */
@Composable
private fun TrackInfoArtwork(cover: @Composable () -> Unit) {
    val c = LirixThemeTokens.colors
    val shape = RoundedCornerShape(c.cardCornerRadius.coerceIn(8.dp, 14.dp))
    Box(
        Modifier.size(TrackInfoArtworkSize).testTag("track-info-artwork")
            .clip(shape).background(c.surfaceElevated).border(1.dp, c.borderSubtle, shape),
        contentAlignment = Alignment.Center
    ) { cover() }
}

@Composable
private fun Note(text: String) {
    Text(text, style = EditorialType.caption, color = LirixThemeTokens.colors.textSecondary, modifier = Modifier.padding(top = 14.dp))
}
