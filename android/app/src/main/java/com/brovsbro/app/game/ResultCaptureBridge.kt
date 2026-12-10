package com.brovsbro.app.game

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.data.model.CapturedResult

/**
 * Exposed to page JS as `window.BroVsBroBridge` (see [ShareHookScript]).
 * JS calls arrive on a WebView binder thread; results are delivered on the main thread.
 */
class ResultCaptureBridge(
    private val gameId: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onCaptured: (CapturedResult) -> Unit,
) {
    private val deduper = ResultDeduper()
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onResult(text: String, source: String) {
        val now = clock()
        val accepted = deduper.accept(text, now) ?: return
        val captureSource = runCatching { CaptureSource.valueOf(source) }.getOrDefault(CaptureSource.CLIPBOARD)
        val result = CapturedResult(gameId, accepted, captureSource, now)
        mainHandler.post { onCaptured(result) }
    }
}
