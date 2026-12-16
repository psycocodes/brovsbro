# Keep the WebView JavaScript bridge: methods annotated with @JavascriptInterface
# are called by name from injected JS and must survive minification.
-keepclassmembers class com.brovsbro.app.game.ResultCaptureBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# kotlinx.serialization: keep generated serializers of the wire DTOs (data/remote).
-keepclassmembers class com.brovsbro.app.data.remote.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.brovsbro.app.data.remote.**$$serializer { *; }
# Retrofit reads the service interface's generic signatures reflectively.
-keep,allowobfuscation interface com.brovsbro.app.data.remote.BroVsBroApi

# Google sign-in (Credential Manager 1.6.0, googleid 1.2.1): no rules needed here. The AARs ship
# consumer rules (credentials-play-services-auth keeps CredentialProviderPlayServicesImpl, which
# Credential Manager loads by reflection). Re-check their proguard.txt when bumping the versions.
