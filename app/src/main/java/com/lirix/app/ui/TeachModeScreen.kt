package com.lirix.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewConfiguration
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lirix.app.R
import com.lirix.app.feature.lyrics.ContentBlockDetection
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.translations.TranslationLanguages
import com.lirix.app.ui.components.ExportRuleDialog
import com.lirix.app.ui.components.ImportRuleDialog
import com.lirix.app.ui.theme.LirixMobileTypography
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.json.JSONObject
import timber.log.Timber
import java.net.URLEncoder

/**
 * JS bridge receiving inspection events from teach_inspector.js. Every value comes from an
 * arbitrary web page: it is only stored as UI state and validated before use.
 */
class TeachJsBridge(
    private val onSelected: (parentSelector: String, stripSelectorsJson: String, text: String, linesCount: Int, parentsCount: Int, strippedCount: Int) -> Unit,
    private val onCleared: () -> Unit,
    private val onLinkFollowedFromPage: (selector: String) -> Unit,
    private val onNarrowAvailableChanged: (Boolean) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onElementSelected(
        parentSelector: String,
        stripSelectorsJson: String,
        text: String,
        linesCount: Int,
        @Suppress("UNUSED_PARAMETER") untrustedDomain: String,
        parentsCount: Int,
        strippedCount: Int
    ) {
        main.post { onSelected(parentSelector, stripSelectorsJson, text, linesCount, parentsCount, strippedCount) }
    }

    @JavascriptInterface
    fun onSelectionCleared() {
        main.post { onCleared() }
    }

    @JavascriptInterface
    fun onLinkFollowed(selector: String, @Suppress("UNUSED_PARAMETER") href: String) {
        main.post { onLinkFollowedFromPage(selector) }
    }

    @JavascriptInterface
    fun onNarrowAvailable(available: Boolean) {
        main.post { onNarrowAvailableChanged(available) }
    }
}

private data class PendingReplace(val text: String, val oldLines: Int, val newLines: Int, val targetLanguage: String = "ru")

private const val MAX_VISITED_URLS = 40
private const val MAX_LINK_SELECTOR_LENGTH = 200

/**
 * Interactive WebView Teach Mode (SPEC-TEACH-06, §5):
 * - Tier A: bind the selected block to the track captured when the screen opened, with a
 *   confirmation only when it would replace noticeably longer stored text.
 * - Tier B: site rule whose search template comes from the user's own navigation; it can be
 *   turned on only after a successful check, otherwise it stays a non-executing draft.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TeachModeScreen(
    initialUrl: String?,
    targetTrack: TrackEntity?,
    onClose: () -> Unit,
    onRuleSaved: (CustomLyricsRuleEntity) -> Unit = {},
    onLyricsAttached: (String) -> Unit = {},
    initialTargetLanguage: String = "ru",
    initialContentType: TargetContentType = TargetContentType.LYRICS
) {
    val tokens = LirixThemeTokens.colors
    val onAccent = tokens.appBackground
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.getInstance(context) }

    // Track identity and initial target language are fixed when TeachMode opens (AGENTS 7.2):
    // a track or language change in the player while this screen is open cannot redirect the binding.
    val boundTrack = remember { targetTrack }
    val initialLanguage = remember { TranslationLanguages.validated(initialTargetLanguage) }

    var isInspectorMode by rememberSaveable { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var selectedBlocksCount by remember { mutableIntStateOf(0) }
    var strippedBlocksCount by remember { mutableIntStateOf(0) }
    var canNarrow by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    var selectedSelector by remember { mutableStateOf("") }
    var stripSelectorsJson by remember { mutableStateOf("[]") }
    var selectedText by remember { mutableStateOf("") }
    var selectedLinesCount by remember { mutableIntStateOf(0) }
    var detectedDomain by remember { mutableStateOf("") }
    var currentUrl by remember { mutableStateOf(initialUrl.orEmpty()) }
    var isAddressBarExpanded by rememberSaveable { mutableStateOf(false) }
    var addressInput by remember { mutableStateOf(initialUrl.orEmpty()) }
    var isSavingBinding by remember { mutableStateOf(false) }
    var pendingReplace by remember { mutableStateOf<PendingReplace?>(null) }

    val visitedUrls = remember { mutableStateListOf<String>() }
    val linkSelectorByPage = remember { mutableStateMapOf<String, String>() }

    var showSaveRuleDialog by remember { mutableStateOf(false) }
    var isSavingRule by remember { mutableStateOf(false) }
    var failedRuleActivation by remember { mutableStateOf<Boolean?>(null) }

    var contentType by rememberSaveable { mutableStateOf(initialContentType) }
    var targetLanguage by rememberSaveable { mutableStateOf(initialLanguage) }
    var showBindingPreview by remember(selectedText, contentType, targetLanguage) { mutableStateOf(false) }
    var bindingError by remember(selectedText, contentType, targetLanguage) { mutableStateOf(false) }
    var isAutoDetecting by remember { mutableStateOf(false) }
    var autoDetectSession by remember { mutableStateOf<TeachAutoDetectSession?>(null) }
    var pendingAutoRuleRequest by remember { mutableStateOf<AutoRuleRequest?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var isRuleOutdated by remember { mutableStateOf(false) }

    var showExportDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var ruleToExport by remember { mutableStateOf<CustomLyricsRuleEntity?>(null) }

    fun clearSelectionState() {
        selectedSelector = ""
        stripSelectorsJson = "[]"
        selectedText = ""
        selectedLinesCount = 0
        selectedBlocksCount = 0
        strippedBlocksCount = 0
        canNarrow = false
    }

    fun setInspector(enabled: Boolean) {
        isInspectorMode = enabled
        webViewRef?.evaluateJavascript("window.setTeachMode($enabled);", null)
    }

    fun contentDomain(): String = detectedDomain.ifBlank {
        TeachModeBindingHelper.extractContentDomain(webViewRef?.url ?: currentUrl)
    }

    fun detectTemplate(domain: String): DetectedSearchTemplate? {
        val track = boundTrack ?: return SearchTemplateDetector.detect(visitedUrls.toList(), domain, emptyList())
        val queries = listOf(CustomRuleLyricsProvider.buildQuery(track), "${track.artist} ${track.title}".trim(), track.title, track.artist)
        return SearchTemplateDetector.detect(visitedUrls.toList(), domain, queries)
    }

    fun linkSelectorFor(template: DetectedSearchTemplate?): String =
        template?.let { linkSelectorByPage[it.sourceUrl] }.orEmpty()

    fun applyAutoDetection(detected: ContentBlockDetection.Detected, type: TargetContentType) {
        val stripJson = encodeStripSelectorsJson(detected.stripSelectors)
        contentType = type
        selectedSelector = detected.contentSelector
        stripSelectorsJson = stripJson
        selectedText = detected.extractedText
        selectedLinesCount = detected.lineCount
        selectedBlocksCount = 1
        strippedBlocksCount = detected.stripSelectors.size
        canNarrow = false
        setInspector(false)
        webViewRef?.evaluateJavascript(
            "if (window.highlightTeachSelector) window.highlightTeachSelector(${JSONObject.quote(detected.contentSelector)}, ${JSONObject.quote(stripJson)});",
            null
        )
    }

    fun runAutoDetect() {
        if (isAutoDetecting || isSavingBinding) return
        val domain = contentDomain()
        val view = webViewRef
        if (domain.isBlank() || view == null) {
            Toast.makeText(context, R.string.teach_auto_detect_need_song_page, Toast.LENGTH_SHORT).show()
            return
        }
        val type = contentType
        val track = boundTrack
        isAutoDetecting = true
        scope.launch {
            try {
                val html = safePageHtml(view).orEmpty()
                val detection = withContext(Dispatchers.Default) {
                    detectContentBlockForTeach(html, type, track?.title, track?.artist)
                }
                isAutoDetecting = false
                autoDetectSession = TeachAutoDetectSession(html, domain, type, detection)
            } catch (e: CancellationException) {
                isAutoDetecting = false
                throw e
            } catch (e: Exception) {
                Timber.w(e, "TeachMode: auto-detect failed")
                isAutoDetecting = false
            }
        }
    }

    fun performBinding(track: TrackEntity, text: String, type: TargetContentType, lang: String = targetLanguage) {
        isSavingBinding = true
        bindingError = false
        val domain = contentDomain()
        val sourceUrl = webViewRef?.url ?: currentUrl
        val boundLang = TranslationLanguages.validated(lang)
        // Captured now: the screen closes after the binding, the site rule is built after that.
        val ruleSelector = selectedSelector
        val ruleStrip = TeachRuleFactory.parseStripSelectors(stripSelectorsJson)
        val ruleVisited = visitedUrls.toList()
        val ruleLinks = linkSelectorByPage.toMap()
        scope.launch {
            try {
                // The page is only a hint for the rule: failing to read it never stops the binding (7.3).
                val pageHtml = if (domain.isNotBlank() && ruleSelector.isNotBlank()) webViewRef?.let { safePageHtml(it) } else null
                withContext(Dispatchers.IO) {
                    if (type == TargetContentType.TRANSLATION) {
                        TeachModeBindingHelper.bindManualTranslationToTrack(db, track, text, boundLang, domain, sourceUrl)
                    } else {
                        TeachModeBindingHelper.bindManualContentToTrack(db, track, text, type, domain, sourceUrl)
                    }
                }
                isSavingBinding = false
                showBindingPreview = false
                autoDetectSession = null
                onLyricsAttached(text)
                val message = if (type == TargetContentType.TRANSLATION) {
                    val langLabel = TranslationLanguages.labels[boundLang] ?: boundLang
                    context.getString(R.string.teach_bound_translation, langLabel, track.title)
                } else {
                    context.getString(type.boundMessage(), track.title)
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                // The binding is saved and does not depend on what follows (AGENTS 7.3).
                // Stage 3 (ROADMAP A4 / A1) lets the user explicitly choose «Проверить сайт» or finish.
                if (domain.isNotBlank() && ruleSelector.isNotBlank()) {
                    setInspector(false)
                    pendingAutoRuleRequest = AutoRuleRequest(
                        domain, ruleSelector, ruleStrip, type, track, text, ruleVisited, ruleLinks, pageHtml, sourceUrl,
                        targetLanguage = boundLang.takeIf { type == TargetContentType.TRANSLATION }
                    )
                } else {
                    onClose()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // R1/R8: stay open, keep the selection, allow retry; no raw exception text in the UI.
                Timber.e(e, "TeachMode: manual binding failed")
                isSavingBinding = false
                bindingError = true
            }
        }
    }

    /**
     * "Save as rule" without binding: the search template is found and checked automatically
     * (owner request 2026-11-17). The manual form remains only when there is no track to check with.
     */
    fun startAutomaticRule() {
        val track = boundTrack
        val domain = contentDomain()
        if (track == null || selectedText.isBlank() || domain.isBlank()) {
            showSaveRuleDialog = true
            return
        }
        val boundLang = TranslationLanguages.validated(targetLanguage)
        val request = AutoRuleRequest(
            domain, selectedSelector, TeachRuleFactory.parseStripSelectors(stripSelectorsJson), contentType, track,
            selectedText, visitedUrls.toList(), linkSelectorByPage.toMap(), null, webViewRef?.url ?: currentUrl,
            targetLanguage = boundLang.takeIf { contentType == TargetContentType.TRANSLATION }
        )
        scope.launch {
            val pageHtml = webViewRef?.let { safePageHtml(it) }
            TeachAutoRule.launch(context, db, request.copy(pageHtml = pageHtml), onRuleSaved, textSaved = false)
        }
    }

    fun requestBinding() {
        val track = boundTrack
        val text = selectedText
        val type = contentType
        val boundLang = TranslationLanguages.validated(targetLanguage)
        if (text.isBlank()) {
            Toast.makeText(context, R.string.teach_need_selection, Toast.LENGTH_SHORT).show()
            return
        }
        if (track == null) {
            Toast.makeText(context, R.string.teach_no_target_track, Toast.LENGTH_SHORT).show()
            return
        }
        if (type == TargetContentType.SYNCED && CustomRuleLyricsProvider.normalizeSynced(text) == null) {
            Toast.makeText(context, R.string.teach_synced_need_lrc, Toast.LENGTH_LONG).show()
            return
        }
        if (isSavingBinding) return
        bindingError = false
        isSavingBinding = true
        scope.launch {
            val existing = try {
                withContext(Dispatchers.IO) {
                    if (type == TargetContentType.TRANSLATION) {
                        TeachModeBindingHelper.existingTranslationText(db.songTranslationDao().get(track.trackKey, boundLang))
                    } else {
                        TeachModeBindingHelper.existingContent(
                            type,
                            db.lyricsDao().getLyrics(track.trackKey),
                            db.musicDao().getTrackByKey(track.trackKey) ?: track
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "TeachMode: could not read stored lyrics before binding")
                isSavingBinding = false
                bindingError = true
                return@launch
            }
            if (TeachModeBindingHelper.isSignificantShrink(existing, text)) {
                isSavingBinding = false
                pendingReplace = PendingReplace(
                    text = text,
                    oldLines = TeachModeBindingHelper.nonBlankLines(existing),
                    newLines = TeachModeBindingHelper.nonBlankLines(text),
                    targetLanguage = boundLang
                )
            } else {
                performBinding(track, text, type, boundLang)
            }
        }
    }

    // A page left open must not keep running its scripts and timers while the app is hidden.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> webViewRef?.let { it.onPause(); it.pauseTimers() }
                Lifecycle.Event.ON_START -> webViewRef?.let { it.resumeTimers(); it.onResume() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // pauseTimers is process-wide: never leave it on for the hidden rule renderer.
            webViewRef?.resumeTimers()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.removeAllViews()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.appBackground)
    ) {
        // 1. Header: Close, title, menu
        Surface(
            color = tokens.surfaceCard,
            border = BorderStroke(1.dp, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.teach_close), tint = tokens.textPrimary)
                }

                Text(
                    text = if (boundTrack != null) {
                        stringResource(R.string.teach_title_track, boundTrack.title, boundTrack.artist)
                    } else {
                        stringResource(R.string.teach_title_generic)
                    },
                    style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )

                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.teach_menu), tint = tokens.textPrimary)
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier.background(tokens.surfaceElevated)
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(if (isInspectorMode) R.string.teach_menu_surfing else R.string.teach_menu_inspector),
                                    color = tokens.textPrimary
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isInspectorMode) Icons.Default.Language else Icons.Default.TouchApp,
                                    contentDescription = null,
                                    tint = tokens.accentPrimary
                                )
                            },
                            onClick = {
                                showMenu = false
                                setInspector(!isInspectorMode)
                            }
                        )

                        if (canGoBack) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.teach_menu_back), color = tokens.textPrimary) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = tokens.accentPrimary) },
                                onClick = {
                                    showMenu = false
                                    webViewRef?.goBack()
                                }
                            )
                        }

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.teach_menu_reset), color = tokens.textPrimary) },
                            leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null, tint = tokens.textSecondary) },
                            onClick = {
                                showMenu = false
                                webViewRef?.evaluateJavascript("window.clearTeachSelection();", null)
                                clearSelectionState()
                            }
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.teach_menu_import), color = tokens.textPrimary) },
                            leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null, tint = tokens.accentPrimary) },
                            onClick = {
                                showMenu = false
                                showImportDialog = true
                            }
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.teach_menu_export), color = tokens.textPrimary) },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, tint = tokens.accentPrimary) },
                            onClick = {
                                showMenu = false
                                val cleanDomain = contentDomain()
                                if (cleanDomain.isBlank()) {
                                    Toast.makeText(context, R.string.teach_export_need_page, Toast.LENGTH_SHORT).show()
                                    return@DropdownMenuItem
                                }
                                val detected = detectTemplate(cleanDomain)
                                val selector = selectedSelector.ifBlank { "body" }
                                val strip = TeachRuleFactory.parseStripSelectors(stripSelectorsJson)
                                val type = contentType
                                scope.launch {
                                    val entity = try {
                                        withContext(Dispatchers.IO) {
                                            db.lyricsDao().getRulesForDomain(cleanDomain).firstOrNull()
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        Timber.e(e, "TeachMode: could not read rules for export")
                                        null
                                    } ?: TeachRuleFactory.buildRule(
                                        id = TeachRuleFactory.newRuleId(cleanDomain),
                                        domain = cleanDomain,
                                        contentSelector = selector,
                                        stripSelectors = strip,
                                        contentType = type,
                                        searchTemplate = detected?.template,
                                        resultSelector = linkSelectorFor(detected),
                                        activate = false
                                    )
                                    ruleToExport = entity
                                    showExportDialog = true
                                }
                            }
                        )

                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.teach_menu_open_browser), color = tokens.textPrimary) },
                            leadingIcon = { Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = tokens.textSecondary) },
                            onClick = {
                                showMenu = false
                                val urlToOpen = currentUrl.ifBlank { webViewRef?.url.orEmpty() }
                                if (urlToOpen.startsWith("https://") || urlToOpen.startsWith("http://")) {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urlToOpen))) }
                                }
                            }
                        )
                    }
                }
            }
        }

        // Outdated rule banner: only on content sites, never on search engines.
        if (isRuleOutdated) {
            Surface(
                color = tokens.surfaceElevated,
                border = BorderStroke(1.dp, tokens.accentPrimary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = tokens.accentPrimary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.teach_outdated_banner),
                        style = LirixMobileTypography.bodySmall,
                        color = tokens.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { isRuleOutdated = false }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.teach_hide_hint), tint = tokens.textSecondary)
                    }
                }
            }
        }

        // Collapsible address bar (R4)
        Surface(
            color = tokens.surfaceElevated,
            border = BorderStroke(1.dp, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            AnimatedVisibility(visible = !isAddressBarExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canGoBack) {
                        IconButton(onClick = { webViewRef?.goBack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.teach_nav_back), tint = tokens.textPrimary)
                        }
                    }
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.teach_nav_reload), tint = tokens.textSecondary)
                    }

                    val displayDomain = detectedDomain.ifBlank {
                        runCatching { Uri.parse(currentUrl).host.orEmpty() }.getOrDefault("")
                    }.removePrefix("www.")
                    val expandLabel = stringResource(R.string.teach_address_expand)
                    Surface(
                        onClick = { isAddressBarExpanded = true },
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.surfaceCard,
                        border = BorderStroke(1.dp, tokens.borderSubtle),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Language, contentDescription = null, tint = tokens.accentPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = displayDomain.ifBlank { stringResource(R.string.teach_address_placeholder) },
                                style = LirixMobileTypography.bodySmall,
                                color = if (displayDomain.isNotBlank()) tokens.textPrimary else tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = expandLabel, tint = tokens.textSecondary, modifier = Modifier.size(16.dp))
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Surface(
                        onClick = { setInspector(!isInspectorMode) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isInspectorMode) tokens.accentPrimary else tokens.surfaceCard,
                        border = BorderStroke(1.dp, if (isInspectorMode) tokens.accentPrimary else tokens.borderSubtle)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = if (isInspectorMode) Icons.Default.TouchApp else Icons.Default.Language,
                                contentDescription = null,
                                tint = if (isInspectorMode) onAccent else tokens.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(if (isInspectorMode) R.string.teach_mode_select else R.string.teach_mode_surf),
                                style = LirixMobileTypography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (isInspectorMode) onAccent else tokens.textPrimary
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isAddressBarExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = addressInput,
                        onValueChange = { addressInput = it },
                        placeholder = {
                            Text(stringResource(R.string.teach_address_input_hint), style = LirixMobileTypography.bodySmall, color = tokens.textSecondary)
                        },
                        textStyle = LirixMobileTypography.bodySmall.copy(color = tokens.textPrimary),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = tokens.accentPrimary,
                            unfocusedBorderColor = tokens.borderSubtle
                        ),
                        modifier = Modifier.weight(1f)
                    )

                    val clipboard = LocalClipboardManager.current
                    IconButton(onClick = {
                        clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let { addressInput = it }
                    }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = stringResource(R.string.teach_paste), tint = tokens.accentPrimary)
                    }

                    IconButton(onClick = {
                        val raw = addressInput.trim()
                        if (raw.isNotBlank()) {
                            clearSelectionState()
                            autoDetectSession = null
                            isRuleOutdated = false
                            val targetUrl = when {
                                raw.startsWith("http://") || raw.startsWith("https://") -> raw
                                raw.contains(".") && !raw.contains(" ") -> "https://$raw"
                                else -> "https://www.google.com/search?q=" + URLEncoder.encode(raw, "UTF-8")
                            }
                            detectedDomain = TeachModeBindingHelper.extractContentDomain(targetUrl)
                            webViewRef?.loadUrl(targetUrl)
                            isAddressBarExpanded = false
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.teach_go), tint = tokens.accentPrimary)
                    }

                    IconButton(onClick = { isAddressBarExpanded = false }) {
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.teach_collapse), tint = tokens.textSecondary)
                    }
                }
            }
        }

        // 2. WebView and floating hints
        val isSelectorValid = selectedSelector.isNotBlank() &&
            !selectedSelector.contains("textarea", ignoreCase = true) &&
            !selectedSelector.contains("input", ignoreCase = true) &&
            selectedText.isNotBlank()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false

                        addJavascriptInterface(
                            TeachJsBridge(
                                onSelected = onSelected@{ parentSelector, stripJson, text, lines, parents, stripped ->
                                    if (!TeachBridgeGuard.acceptsSelection(isInspectorMode, parentSelector, stripJson, text)) return@onSelected
                                    selectedSelector = parentSelector
                                    stripSelectorsJson = stripJson
                                    selectedText = text
                                    selectedLinesCount = lines
                                    selectedBlocksCount = parents
                                    strippedBlocksCount = stripped
                                    // The domain comes from the native WebView URL, never from the page.
                                    val nativeDomain = TeachModeBindingHelper.extractContentDomain(webViewRef?.url ?: currentUrl)
                                    if (nativeDomain.isNotBlank()) detectedDomain = nativeDomain
                                },
                                onCleared = { if (isInspectorMode) clearSelectionState() },
                                onLinkFollowedFromPage = { selector ->
                                    val page = webViewRef?.url ?: currentUrl
                                    val clean = selector.trim()
                                    if (clean.isNotBlank() && clean.length <= MAX_LINK_SELECTOR_LENGTH &&
                                        CustomRuleLyricsProvider.isParsableSelector(clean) && page.isNotBlank()
                                    ) {
                                        linkSelectorByPage[page] = clean
                                    }
                                },
                                onNarrowAvailableChanged = { if (isInspectorMode) canNarrow = it }
                            ),
                            "TeachBridge"
                        )

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                clearSelectionState()
                                autoDetectSession = null
                                isRuleOutdated = false
                            }

                            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                                super.doUpdateVisitedHistory(view, url, isReload)
                                // Recorded so a site search can become the rule's search template (R2).
                                if (!url.isNullOrBlank() && visitedUrls.lastOrNull() != url) {
                                    visitedUrls.add(url)
                                    while (visitedUrls.size > MAX_VISITED_URLS) visitedUrls.removeAt(0)
                                }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return false
                                val scheme = uri.scheme?.lowercase().orEmpty()
                                // Block non-web schemes (javascript:, file:, content:, intent:, …).
                                if (scheme != "http" && scheme != "https") {
                                    Timber.w("TeachMode: blocked navigation with scheme '%s'", scheme)
                                    return true
                                }
                                val host = uri.host?.lowercase().orEmpty()
                                val path = uri.path.orEmpty()
                                // Google redirect wrapper (/url?q=… or /url?url=…)
                                if (host.contains("google.") && path.startsWith("/url")) {
                                    val targetParam = uri.getQueryParameter("q") ?: uri.getQueryParameter("url")
                                    val targetScheme = targetParam?.let { Uri.parse(it).scheme?.lowercase() }
                                    if (targetParam != null && (targetScheme == "http" || targetScheme == "https")) {
                                        view?.loadUrl(targetParam)
                                        return true
                                    }
                                }
                                // Google AMP wrapper (/amp/s/<host>/<path>)
                                if (host.contains("google.") && path.startsWith("/amp/s/")) {
                                    view?.loadUrl("https://" + uri.toString().substringAfter("/amp/s/"))
                                    return true
                                }
                                return false
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                canGoBack = view?.canGoBack() == true
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    addressInput = url
                                    detectedDomain = TeachModeBindingHelper.extractContentDomain(url)
                                    if (detectedDomain.isBlank()) isRuleOutdated = false
                                }
                                injectInspector(context, view, isInspectorMode)
                                val domain = detectedDomain
                                if (domain.isNotBlank()) {
                                    scope.launch {
                                        val selector = try {
                                            withContext(Dispatchers.IO) {
                                                db.lyricsDao().getRulesForDomain(domain).firstOrNull { it.isEnabled }?.let { rule ->
                                                    val config = CustomRuleLyricsProvider.parseConfig(rule.ruleJson, rule.domain, rule.name)
                                                    CustomRuleLyricsProvider.targetSelector(config).takeIf { it.isNotBlank() }
                                                }
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Timber.w(e, "TeachMode: outdated-rule check failed")
                                            null
                                        } ?: return@launch
                                        val quoted = JSONObject.quote(selector)
                                        view?.evaluateJavascript(
                                            "(function(){try{var el=document.querySelector($quoted);return el?el.innerText.trim().length:0;}catch(e){return 0;}})();"
                                        ) { len -> if ((len?.toIntOrNull() ?: 0) == 0) isRuleOutdated = true }
                                    }
                                }
                            }
                        }

                        val startUrl = initialUrl?.takeIf { it.isNotBlank() }
                            ?: ("https://www.google.com/search?q=" + URLEncoder.encode(
                                TeachModeBindingHelper.buildSearchQuery(
                                    boundTrack,
                                    contentType,
                                    targetLanguage,
                                    ctx.getString(R.string.teach_search_suffix),
                                    ctx.getString(R.string.teach_translation_search_suffix)
                                ),
                                "UTF-8"
                            ))
                        currentUrl = startUrl
                        loadUrl(startUrl)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 3. Staged bottom command dock (ROADMAP A4): Select -> Save for track -> Check site
        val activeDomain = pendingAutoRuleRequest?.domain ?: contentDomain()
        TeachStageDock(
            state = TeachDockState(
                isInspectorMode = isInspectorMode,
                hasValidSelection = isSelectorValid,
                hasSavedBinding = pendingAutoRuleRequest != null,
                hasTargetTrack = boundTrack != null,
                trackTitle = boundTrack?.title.orEmpty(),
                domain = activeDomain,
                selectedLinesCount = selectedLinesCount,
                strippedBlocksCount = strippedBlocksCount,
                canNarrow = canNarrow,
                contentType = contentType,
                isSavingBinding = isSavingBinding,
                bindingError = bindingError,
                targetLanguage = pendingAutoRuleRequest?.targetLanguage ?: targetLanguage,
                isAutoDetecting = isAutoDetecting,
                canAutoDetect = activeDomain.isNotBlank()
            ),
            onStartSelection = { setInspector(true) },
            onStopSelection = { setInspector(false) },
            onContentTypeSelected = { contentType = it },
            onTargetLanguageSelected = { targetLanguage = TranslationLanguages.validated(it) },
            onAutoDetect = { runAutoDetect() },
            onNarrow = { webViewRef?.evaluateJavascript("window.narrowTeachSelection();", null) },
            onExpand = { webViewRef?.evaluateJavascript("window.expandTeachSelectionToParent();", null) },
            onEnterStripMode = { if (!isInspectorMode) setInspector(true) },
            onResetSelection = {
                webViewRef?.evaluateJavascript("window.clearTeachSelection();", null)
                clearSelectionState()
            },
            onOpenPreview = { showBindingPreview = true },
            onSaveForTrack = { requestBinding() },
            onCheckSite = {
                val savedRequest = pendingAutoRuleRequest
                if (savedRequest != null) {
                    pendingAutoRuleRequest = null
                    TeachAutoRule.launch(context, db, savedRequest, onRuleSaved, textSaved = true)
                    onClose()
                } else if (selectedSelector.isBlank()) {
                    Toast.makeText(context, R.string.teach_need_container, Toast.LENGTH_SHORT).show()
                } else {
                    startAutomaticRule()
                }
            },
            onFinishWithoutSiteCheck = {
                pendingAutoRuleRequest = null
                onClose()
            }
        )
    }

    if (showBindingPreview && pendingReplace == null) {
        TeachSelectionPreviewSheet(
            selectedText = selectedText,
            linesCount = selectedLinesCount,
            canSave = boundTrack != null,
            isSaving = isSavingBinding,
            bindingError = bindingError,
            onSave = { requestBinding() },
            onDismiss = { if (!isSavingBinding) showBindingPreview = false },
            translationLanguage = targetLanguage.takeIf { contentType == TargetContentType.TRANSLATION },
            sourceDomain = contentDomain().takeIf { it.isNotBlank() }
        )
    }

    autoDetectSession?.let { session ->
        if (pendingReplace == null) {
            TeachAutoDetectPreviewSheet(
                session = session,
                canSave = boundTrack != null,
                isSaving = isSavingBinding,
                bindingError = bindingError,
                targetLanguage = targetLanguage,
                onContentTypeSelected = { newType ->
                    contentType = newType
                    val track = boundTrack
                    scope.launch {
                        val updated = withContext(Dispatchers.Default) {
                            detectContentBlockForTeach(session.pageHtml, newType, track?.title, track?.artist)
                        }
                        autoDetectSession = session.copy(contentType = newType, detection = updated)
                    }
                },
                onTargetLanguageSelected = { targetLanguage = TranslationLanguages.validated(it) },
                onApplyAndSave = { detected ->
                    applyAutoDetection(detected, session.contentType)
                    if (boundTrack != null) {
                        requestBinding()
                    } else {
                        autoDetectSession = null
                    }
                },
                onEditSelection = { detected ->
                    applyAutoDetection(detected, session.contentType)
                    autoDetectSession = null
                },
                onSelectManually = {
                    autoDetectSession = null
                    setInspector(true)
                },
                onDismiss = { if (!isSavingBinding) autoDetectSession = null }
            )
        }
    }

    pendingReplace?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingReplace = null },
            title = {
                Text(stringResource(R.string.teach_replace_title), style = LirixMobileTypography.titleSmall.copy(fontWeight = FontWeight.Bold), color = tokens.textPrimary)
            },
            text = {
                Text(
                    stringResource(
                        R.string.teach_replace_message,
                        pluralStringResource(R.plurals.teach_lines_count, pending.oldLines, pending.oldLines),
                        pluralStringResource(R.plurals.teach_lines_count, pending.newLines, pending.newLines)
                    ),
                    style = LirixMobileTypography.bodyMedium,
                    color = tokens.textPrimary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingReplace = null
                    boundTrack?.let { performBinding(it, pending.text, contentType, pending.targetLanguage) }
                }) {
                    Text(stringResource(R.string.teach_replace_confirm), color = tokens.accentPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingReplace = null }) {
                    Text(stringResource(R.string.teach_cancel), color = tokens.textSecondary)
                }
            },
            containerColor = tokens.surfaceElevated
        )
    }

    if (showSaveRuleDialog) {
        val domain = contentDomain()
        val detected = remember(showSaveRuleDialog) { detectTemplate(domain) }
        SaveRuleDialog(
            domain = domain,
            contentSelector = selectedSelector,
            stripSelectors = TeachRuleFactory.parseStripSelectors(stripSelectorsJson),
            contentType = contentType,
            detectedTemplate = detected?.template,
            initialLinkSelector = linkSelectorFor(detected),
            targetTrack = boundTrack,
            isSaving = isSavingRule,
            saveFailedActivation = failedRuleActivation,
            targetLanguage = targetLanguage.takeIf { contentType == TargetContentType.TRANSLATION },
            onDismiss = { if (!isSavingRule) showSaveRuleDialog = false },
            onSave = { entity ->
                if (isSavingRule) return@SaveRuleDialog
                isSavingRule = true
                failedRuleActivation = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { db.lyricsDao().saveRule(entity) }
                        isSavingRule = false
                        onRuleSaved(entity)
                        val message = context.getString(
                            if (entity.isEnabled) R.string.teach_rule_saved_active else R.string.teach_rule_saved_draft,
                            domain
                        )
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        showSaveRuleDialog = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.e(e, "TeachMode: failed to save rule")
                        isSavingRule = false
                        failedRuleActivation = entity.isEnabled
                    }
                }
            }
        )
    }

    if (showExportDialog && ruleToExport != null) {
        ExportRuleDialog(
            rule = ruleToExport!!,
            onDismiss = {
                showExportDialog = false
                ruleToExport = null
            }
        )
    }

    if (showImportDialog) {
        ImportRuleDialog(
            onDismiss = { showImportDialog = false },
            onRuleImported = { importedRule -> onRuleSaved(importedRule) },
            validationTrack = boundTrack
        )
    }
}

private suspend fun safePageHtml(webView: WebView): String? = try {
    readPageHtml(webView)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Timber.w(e, "TeachMode: page HTML not read")
    null
}

/** Rendered HTML of the open page, or null when it is too large or the page does not answer. */
private suspend fun readPageHtml(webView: WebView): String? = withTimeoutOrNull(1_500L) {
    val raw = suspendCancellableCoroutine<String?> { cont ->
        webView.evaluateJavascript("document.documentElement.outerHTML") { value -> if (cont.isActive) cont.resume(value) }
    }
    if (raw == null || raw == "null" || raw.length > 3_000_000) null
    else runCatching { org.json.JSONArray("[$raw]").getString(0) }.getOrNull()
}

private fun injectInspector(context: Context, view: WebView?, inspectorEnabled: Boolean) {
    try {
        val script = context.assets.open("teach_inspector.js").bufferedReader().use { it.readText() }
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        view?.evaluateJavascript(script) {
            view.evaluateJavascript("window.setTeachMode($inspectorEnabled);", null)
            view.evaluateJavascript("if (window.setTouchSlop) window.setTouchSlop($touchSlop);", null)
        }
    } catch (e: Exception) {
        Timber.e(e, "Failed to inject teach_inspector.js")
    }
}

private fun TargetContentType.boundMessage(): Int = when (this) {
    TargetContentType.LYRICS -> R.string.teach_bound_lyrics
    TargetContentType.CHORDS -> R.string.teach_bound_chords
    TargetContentType.SYNCED -> R.string.teach_bound_synced
    TargetContentType.TRANSLATION -> R.string.teach_bound_lyrics
}
