package com.brovsbro.app.game

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.brovsbro.app.data.model.CapturedResult

/**
 * Hosts a third-party daily game and reports the share text when the player taps Share.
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
) {
    val context = LocalContext.current
    val latestOnResult = rememberUpdatedState(onResultCaptured)
    val bridge = remember(gameId) {
        ResultCaptureBridge(gameId) { latestOnResult.value(it) }
    }

    val webView = remember(gameId) {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // games keep streaks/state in localStorage
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            addJavascriptInterface(bridge, ShareHookScript.BRIDGE_NAME)
            val documentStartSupported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
            if (documentStartSupported) {
                WebViewCompat.addDocumentStartJavaScript(this, ShareHookScript.source, setOf("*"))
            }

            webViewClient = object : WebViewClient() {
                // Keep game navigation inside the WebView.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false

                override fun onPageFinished(view: WebView, url: String?) {
                    // Fallback for old WebView builds: inject after load (idempotent script).
                    if (!documentStartSupported) view.evaluateJavascript(ShareHookScript.source, null)
                }
            }
            loadUrl(url)
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    AndroidView(factory = { webView }, modifier = modifier)
}
