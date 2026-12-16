import java.io.StringReader
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Gradle properties may also come from android/local.properties (git-ignored).
val localProperties: Properties = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.orNull
    ?.let { text -> Properties().apply { load(StringReader(text)) } } ?: Properties()

// Backend base URL, e.g. http://10.0.2.2:3000 for the emulator. Empty (the default) keeps the
// in-memory fakes. Set `brovsbro.apiBaseUrl` with -P or in android/local.properties.
val apiBaseUrl: String = providers.gradleProperty("brovsbro.apiBaseUrl").orNull
    ?: localProperties.getProperty("brovsbro.apiBaseUrl")
    ?: ""

// The *Web* OAuth client id of the Google Cloud project (not the Android one), passed to Google as
// the server client id. Not a secret, but not committed either. Empty (the default) hides Google
// sign-in and keeps the email-code flow. Set `brovsbro.googleWebClientId` with -P or in local.properties.
val googleWebClientId: String = providers.gradleProperty("brovsbro.googleWebClientId").orNull
    ?: localProperties.getProperty("brovsbro.googleWebClientId")
    ?: ""

android {
    namespace = "com.brovsbro.app"
    // Current AndroidX (navigation 2.10, material3 1.5, compose 1.13) requires API 37.1+.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.brovsbro.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "API_BASE_URL", "\"${apiBaseUrl.trim().trimEnd('/')}\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"${googleWebClientId.trim()}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.google.googleid)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
