package com.lirix.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.Text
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import com.lirix.app.R
import com.lirix.app.feature.lyrics.ContentBlockDetection
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.CustomLyricsRuleEntity
import com.lirix.app.storage.TrackEntity
import com.lirix.app.translations.TranslationLanguages
import com.lirix.app.ui.theme.LirixThemeTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
        TeachBrowserHeader(
            boundTrack = boundTrack,
            onClose = onClose,
            showMenu = showMenu,
            onShowMenuChange = { showMenu = it },
            isInspectorMode = isInspectorMode,
            onToggleInspector = { setInspector(!isInspectorMode) },
            canGoBack = canGoBack,
            onGoBack = { webViewRef?.goBack() },
            onReload = { webViewRef?.reload() },
            onResetSelection = {
                webViewRef?.evaluateJavascript("window.clearTeachSelection();", null)
                clearSelectionState()
            },
            onOpenImport = { showImportDialog = true },
            onExportRule = {
                val cleanDomain = contentDomain()
                if (cleanDomain.isBlank()) {
                    Toast.makeText(context, R.string.teach_export_need_page, Toast.LENGTH_SHORT).show()
                } else {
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
            },
            onOpenInBrowser = {
                val urlToOpen = currentUrl.ifBlank { webViewRef?.url.orEmpty() }
                if (urlToOpen.startsWith("https://") || urlToOpen.startsWith("http://")) {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(urlToOpen))) }
                }
            },
            isRuleOutdated = isRuleOutdated,
            onDismissOutdatedBanner = { isRuleOutdated = false },
            isAddressBarExpanded = isAddressBarExpanded,
            onAddressBarExpandedChange = { isAddressBarExpanded = it },
            detectedDomain = detectedDomain,
            currentUrl = currentUrl,
            addressInput = addressInput,
            onAddressInputChange = { addressInput = it },
            onNavigateToAddress = { rawInput ->
                val raw = rawInput.trim()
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
            }
        )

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

    TeachModeDialogs(
        db = db,
        boundTrack = boundTrack,
        contentDomain = { contentDomain() },
        selectedSelector = selectedSelector,
        stripSelectorsJson = stripSelectorsJson,
        selectedText = selectedText,
        selectedLinesCount = selectedLinesCount,
        contentType = contentType,
        onContentTypeSelected = { contentType = it },
        targetLanguage = targetLanguage,
        onTargetLanguageSelected = { targetLanguage = it },
        showBindingPreview = showBindingPreview,
        onDismissBindingPreview = { showBindingPreview = false },
        isSavingBinding = isSavingBinding,
        bindingError = bindingError,
        onRequestBinding = { requestBinding() },
        autoDetectSession = autoDetectSession,
        onAutoDetectSessionChange = { autoDetectSession = it },
        onApplyAutoDetection = { detected, type -> applyAutoDetection(detected, type) },
        onEnableInspector = { setInspector(true) },
        pendingReplace = pendingReplace,
        onDismissPendingReplace = { pendingReplace = null },
        onConfirmReplace = { track, pending -> performBinding(track, pending.text, contentType, pending.targetLanguage) },
        showSaveRuleDialog = showSaveRuleDialog,
        onDismissSaveRule = { showSaveRuleDialog = false },
        detectTemplate = { domain -> detectTemplate(domain) },
        linkSelectorFor = { detected -> linkSelectorFor(detected) },
        isSavingRule = isSavingRule,
        onIsSavingRuleChange = { isSavingRule = it },
        failedRuleActivation = failedRuleActivation,
        onFailedRuleActivationChange = { failedRuleActivation = it },
        onRuleSaved = onRuleSaved,
        showExportDialog = showExportDialog,
        ruleToExport = ruleToExport,
        onDismissExport = {
            showExportDialog = false
            ruleToExport = null
        },
        showImportDialog = showImportDialog,
        onDismissImport = { showImportDialog = false }
    )
}

private fun TargetContentType.boundMessage(): Int = when (this) {
    TargetContentType.LYRICS -> R.string.teach_bound_lyrics
    TargetContentType.CHORDS -> R.string.teach_bound_chords
    TargetContentType.SYNCED -> R.string.teach_bound_synced
    TargetContentType.TRANSLATION -> R.string.teach_bound_lyrics
}
