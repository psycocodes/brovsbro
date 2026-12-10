package com.brovsbro.app.game

/**
 * JS injected into every game page at document start.
 *
 * Almost every daily game finishes with a "Share" button that either calls
 * `navigator.share({ text })` or copies text to the clipboard. Android WebView has no
 * Web Share support, so we install our own `navigator.share` and wrap the clipboard
 * paths. Whatever the game shares is forwarded to [ResultCaptureBridge] — that text is
 * our proof of completion and is parsed/scored by the backend.
 *
 * The game is never modified; we only observe what the player chose to share.
 */
internal object ShareHookScript {
    const val BRIDGE_NAME = "BroVsBroBridge"

    val source: String = """
        (function () {
          if (window.__bvbHooked) return;
          window.__bvbHooked = true;

          function send(text, source) {
            try {
              if (text && window.$BRIDGE_NAME) window.$BRIDGE_NAME.onResult(String(text), source);
            } catch (e) {}
          }

          // 1. Web Share API: games call this on mobile. Capture and resolve as "shared".
          navigator.share = function (data) {
            data = data || {};
            var text = [data.title, data.text, data.url].filter(Boolean).join('\n');
            send(text, 'WEB_SHARE');
            return Promise.resolve();
          };
          navigator.canShare = function () { return true; };

          // 2. Async Clipboard API.
          if (navigator.clipboard && navigator.clipboard.writeText) {
            var origWrite = navigator.clipboard.writeText.bind(navigator.clipboard);
            navigator.clipboard.writeText = function (text) {
              send(text, 'CLIPBOARD');
              return origWrite(text).catch(function () {});
            };
          }

          // 3. Legacy document.execCommand('copy') from a selected textarea/input or selection.
          document.addEventListener('copy', function () {
            var el = document.activeElement;
            var text = '';
            if (el && (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') &&
                typeof el.selectionStart === 'number') {
              text = el.value.substring(el.selectionStart, el.selectionEnd);
            } else {
              text = String(window.getSelection() || '');
            }
            send(text, 'CLIPBOARD');
          }, true);
        })();
    """.trimIndent()
}
