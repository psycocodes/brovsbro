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

    val isLoading: Boolean get() = error == null && progress in 0..99

    private var webView: WebView? = null
    private var startUrl: String? = null

    internal fun attach(view: WebView, url: String) {
        webView = view
        startUrl = url
    }

    internal fun detach() {
        webView = null
    }

    /** Reloads the current page, or retries the failed one if the last load errored. */
    fun reload() {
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
