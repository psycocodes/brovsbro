# Keep the WebView JavaScript bridge: methods annotated with @JavascriptInterface
# are called by name from injected JS and must survive minification.
-keepclassmembers class com.brovsbro.app.game.ResultCaptureBridge {
    @android.webkit.JavascriptInterface <methods>;
}
