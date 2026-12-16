package com.brovsbro.app.game

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.ui.components.PlaceholderNote

/**
 * Hosts a third-party daily game and reports the share text when the player taps Share.
 *
 * Behaviour:
 * - System back walks the WebView history first (see [GameWebViewState.canGoBack]).
 * - A progress bar shows while loading; a main-frame load failure shows an error with Retry.
 * - If the page's renderer crashes, the same error shows and Retry builds a new WebView.
 * - Cookies and DOM storage persist across launches (game progress, NYT logins); cookies are
 *   flushed to disk on pause/dispose.
 * - Main-frame navigations to a different site than [url] open in a Custom Tab
 *   ([GameNavigationPolicy]). Server redirects during the first load stay in the WebView, so a
 *   game that moved domains still loads.
 *
 * Known limits (see docs/research/web-end.md):
 * - Google Sign-In is blocked inside WebViews; games needing a login (NYT accounts,
 *   or GeoGuessr if it returns) must use email/password there, or be opened in a
 *   Custom Tab instead.
 * - The JS bridge is visible to every frame the WebView loads; it only accepts text.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GameWebView(
    gameId: String,
    url: String,
    onResultCaptured: (CapturedResult) -> Unit,
    modifier: Modifier = Modifier,
    state: GameWebViewState = remember(gameId) { GameWebViewState() },
) {
    val context = LocalContext.current
    val latestOnResult = rememberUpdatedState(onResultCaptured)
    val bridge = remember(gameId) {
        ResultCaptureBridge(gameId) { latestOnResult.value(it) }
    }

    // Lint false positive: ResultCaptureBridge.onResult is annotated @JavascriptInterface, but lint
    // cannot see through the Kotlin generic argument here.
    @SuppressLint("JavascriptInterface")
    val webView = remember(gameId, state.generation) {
        WebView(context).apply {
            // Without this the WebView is wrap_content, so pages see a viewport height of 0: `100vh`
            // layouts collapse and NYT Connections refuses to render.
            layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // games keep streaks/state in localStorage
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            // Persist logins/progress; third-party cookies because NYT spreads its session across hosts.
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            addJavascriptInterface(bridge, ShareHookScript.BRIDGE_NAME)
            val documentStartSupported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
            if (documentStartSupported) {
                WebViewCompat.addDocumentStartJavaScript(this, ShareHookScript.source, setOf("*"))
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    state.progress = newProgress
                }
            }

            webViewClient = object : WebViewClient() {
                private var firstLoadFinished = false

                // The page being loaded, including through redirects; view.url lags behind it.
                private var pageUrl = url

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    // Let the very first load follow server redirects, even to another domain.
                    if (request.isRedirect && !firstLoadFinished) {
                        pageUrl = request.url.toString()
                        return false
                    }
                    return when (GameNavigationPolicy.decide(url, request.url.toString())) {
                        GameNavigationPolicy.Decision.STAY -> {
                            pageUrl = request.url.toString()
                            false
                        }
                        GameNavigationPolicy.Decision.OPEN_EXTERNAL -> {
                            ExternalBrowser.open(view.context, request.url.toString())
                            true
                        }
                        GameNavigationPolicy.Decision.BLOCK -> true
                    }
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                    if (url != null) pageUrl = url
                    state.error = null
                    state.canGoBack = view.canGoBack()
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                    state.canGoBack = view.canGoBack()
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    firstLoadFinished = true
                    state.canGoBack = view.canGoBack()
                    // Fallback for old WebView builds: inject after load (idempotent script).
                    if (!documentStartSupported) view.evaluateJavascript(ShareHookScript.source, null)
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (!request.isForMainFrame) return
                    state.error = GameLoadError(
                        url = request.url.toString(),
                        offline = error.errorCode in OFFLINE_ERROR_CODES,
                        description = error.description?.toString(),
                    )
                }

                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel() // never proceed past a bad certificate
                    // Also called for embedded ads and trackers; those must not hide a working game.
                    if (!GameNavigationPolicy.isPageHost(pageUrl, error.url)) return
                    state.error = GameLoadError(error.url, offline = false, description = "Secure connection failed")
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    state.onRendererGone()
                    return true // handled: without this the system kills the whole app
                }
            }

            state.attach(this, url)
            loadUrl(url)
        }
    }

    BackHandler(enabled = state.canGoBack) { state.goBack() }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        CookieManager.getInstance().flush()
        if (!state.crashed) webView.onPause()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (!state.crashed) webView.onResume() }

    DisposableEffect(webView) {
        onDispose {
            CookieManager.getInstance().flush()
            state.detach(webView)
            webView.destroy()
        }
    }

    Box(modifier) {
        // key: AndroidView keeps its first view, so a replaced WebView needs a new one.
        if (!state.crashed) {
            key(webView) { AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize()) }
        }

        if (state.isLoading) {
            LinearProgressIndicator(
                progress = { state.progress / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        state.error?.let { error ->
            LoadErrorOverlay(error = error, onRetry = state::reload)
        }
    }
}

@Composable
private fun LoadErrorOverlay(error: GameLoadError, onRetry: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlaceholderNote("load error visuals pending design")
            Text(
                if (error.offline) "Can't reach the game. Check your connection." else "The game didn't load.",
                style = MaterialTheme.typography.titleMedium,
            )
            error.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Button(onClick = onRetry) { Text("Retry") }
        }
    }
}

private val OFFLINE_ERROR_CODES = setOf(
    WebViewClient.ERROR_HOST_LOOKUP,
    WebViewClient.ERROR_CONNECT,
    WebViewClient.ERROR_TIMEOUT,
    WebViewClient.ERROR_IO,
)
