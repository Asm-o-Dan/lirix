package com.lirix.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.lirix.app.R
import com.lirix.app.feature.lyrics.CustomRuleLyricsProvider
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

private const val MAX_LINK_SELECTOR_LENGTH = 200

/**
 * Embedded WebView pane with JS inspector bridge and URL safety guards for [TeachModeScreen].
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TeachWebViewPane(
    db: AppDatabase,
    boundTrack: TrackEntity?,
    initialUrl: String?,
    contentType: TargetContentType,
    targetLanguage: String,
    isInspectorMode: Boolean,
    currentUrl: String,
    getCurrentWebViewUrl: () -> String?,
    onWebViewCreated: (WebView) -> Unit,
    onCanGoBackChange: (Boolean) -> Unit,
    onUrlUpdated: (url: String, domain: String) -> Unit,
    onDetectedDomainChange: (String) -> Unit,
    onSelected: (parentSelector: String, stripJson: String, text: String, lines: Int, parents: Int, stripped: Int) -> Unit,
    onClearSelection: () -> Unit,
    onClearAutoDetectSession: () -> Unit,
    onRuleOutdatedChange: (Boolean) -> Unit,
    onVisitedUrl: (String) -> Unit,
    onLinkFollowed: (page: String, selector: String) -> Unit,
    onNarrowAvailableChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestInspectorMode by rememberUpdatedState(isInspectorMode)
    val latestCurrentUrl by rememberUpdatedState(currentUrl)

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                onWebViewCreated(this)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false

                addJavascriptInterface(
                    TeachJsBridge(
                        onSelected = onSelected@{ parentSelector, stripJson, text, lines, parents, stripped ->
                            if (!TeachBridgeGuard.acceptsSelection(latestInspectorMode, parentSelector, stripJson, text)) return@onSelected
                            onSelected(parentSelector, stripJson, text, lines, parents, stripped)
                            // The domain comes from the native WebView URL, never from the page.
                            val nativeDomain = TeachModeBindingHelper.extractContentDomain(getCurrentWebViewUrl() ?: latestCurrentUrl)
                            if (nativeDomain.isNotBlank()) onDetectedDomainChange(nativeDomain)
                        },
                        onCleared = { if (latestInspectorMode) onClearSelection() },
                        onLinkFollowedFromPage = { selector ->
                            val page = getCurrentWebViewUrl() ?: latestCurrentUrl
                            val clean = selector.trim()
                            if (clean.isNotBlank() && clean.length <= MAX_LINK_SELECTOR_LENGTH &&
                                CustomRuleLyricsProvider.isParsableSelector(clean) && page.isNotBlank()
                            ) {
                                onLinkFollowed(page, clean)
                            }
                        },
                        onNarrowAvailableChanged = { if (latestInspectorMode) onNarrowAvailableChange(it) }
                    ),
                    "TeachBridge"
                )

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        onClearSelection()
                        onClearAutoDetectSession()
                        onRuleOutdatedChange(false)
                    }

                    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                        super.doUpdateVisitedHistory(view, url, isReload)
                        // Recorded so a site search can become the rule's search template (R2).
                        if (!url.isNullOrBlank()) {
                            onVisitedUrl(url)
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
                        onCanGoBackChange(view?.canGoBack() == true)
                        val domain = if (!url.isNullOrBlank()) {
                            val extracted = TeachModeBindingHelper.extractContentDomain(url)
                            onUrlUpdated(url, extracted)
                            if (extracted.isBlank()) onRuleOutdatedChange(false)
                            extracted
                        } else {
                            ""
                        }
                        injectInspector(context, view, latestInspectorMode)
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
                                ) { len -> if ((len?.toIntOrNull() ?: 0) == 0) onRuleOutdatedChange(true) }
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
                onUrlUpdated(startUrl, TeachModeBindingHelper.extractContentDomain(startUrl))
                loadUrl(startUrl)
            }
        },
        modifier = modifier
    )
}
