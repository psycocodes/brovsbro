package com.brovsbro.app.game

import android.webkit.WebView
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A main-frame load failure shown by [GameWebView] with a Retry action. */
data class GameLoadError(
    /** The URL that failed; Retry loads it again. */
    val url: String?,
    /** True when the failure looks like no connection / host unreachable. */
    val offline: Boolean,
    val description: String?,
)

/**
 * Observable state + controls for one [GameWebView]. Hoisted so the screen can offer Reload from
 * its toolbar and read loading/error state without touching the WebView directly.
 */
@Stable
class GameWebViewState {
    /** 0..100, from `WebChromeClient.onProgressChanged`. */
    var progress by mutableIntStateOf(0)
        internal set

    var error by mutableStateOf<GameLoadError?>(null)
        internal set

    var canGoBack by mutableStateOf(false)
        internal set

    /** True once the page's renderer process died; that WebView is unusable and must be replaced. */
    var crashed by mutableStateOf(false)
        private set

    /** Bumped to make [GameWebView] build a fresh WebView after a crash. */
    internal var generation by mutableIntStateOf(0)
        private set

    val isLoading: Boolean get() = error == null && progress in 0..99

    private var webView: WebView? = null
    private var startUrl: String? = null

    internal fun attach(view: WebView, url: String) {
        webView = view
        startUrl = url
    }

    /** No-op if [view] was already replaced: after a crash the new one attaches before the old is disposed. */
    internal fun detach(view: WebView) {
        if (webView === view) webView = null
    }

    internal fun onRendererGone() {
        webView = null
        crashed = true
        canGoBack = false
        error = GameLoadError(startUrl, offline = false, description = "The game stopped working.")
    }

    /** Reloads the current page, or retries the failed one if the last load errored. */
    fun reload() {
        if (crashed) {
            crashed = false
            error = null
            progress = 0
            generation++
            return
        }
        val view = webView ?: return
        val failedUrl = error?.url ?: startUrl.takeIf { error != null }
        error = null
        if (failedUrl != null) view.loadUrl(failedUrl) else view.reload()
    }

    /** Goes back in the WebView's history; false if there was nothing to go back to. */
    fun goBack(): Boolean {
        val view = webView ?: return false
        if (!view.canGoBack()) return false
        view.goBack()
        return true
    }
}
