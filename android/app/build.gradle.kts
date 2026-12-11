// AGP 9 compiles Kotlin itself (built-in Kotlin), so no kotlin-android plugin here.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.honeytranslate.app"
    // Compose BOM 2026.12 needs Android API 37.1+ to compile against.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.honeytranslate.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1"

        // Server address and app key for release builds. Set them in
        // ~/.gradle/gradle.properties (not committed):
        //   honey.serverUrl=https://honey-translate-xxxx.run.app
        //   honey.appKey=...
        // Without them the app targets a backend on the emulator's host computer.
        val serverUrl = providers.gradleProperty("honey.serverUrl").orElse("http://10.0.2.2:8000").get()
        val appKey = providers.gradleProperty("honey.appKey").orElse("").get()
        // Public URL of docs/privacy-policy.md once hosted (Play requires one).
        val privacyUrl = providers.gradleProperty("honey.privacyPolicyUrl").orElse("").get()
        buildConfigField("String", "DEFAULT_SERVER_URL", "\"${serverUrl.replace("\"", "")}\"")
        buildConfigField("String", "DEFAULT_APP_KEY", "\"${appKey.replace("\"", "")}\"")
        // "Connect YouTube" needs an Android OAuth client in Google Cloud first
        // (docs/youtube-connect.md). Debug builds always show it; release builds only
        // with honey.youtubeConnect=true.
        val youtubeConnect = providers.gradleProperty("honey.youtubeConnect").orElse("false").get().toBoolean()
        buildConfigField("boolean", "YOUTUBE_CONNECT", youtubeConnect.toString())
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"${privacyUrl.replace("\"", "")}\"")
    }

    // A fixed debug key, so every CI test build installs over the previous one without
    // uninstalling. It is only for test builds; Play releases are signed with the upload key.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        // Song downloads: test builds use a no-charge stand-in so the flow can be tried
        // without a Play account; release builds charge through Google Play Billing.
        // -Phoney.playBilling=true makes a debug build use real Play Billing too
        // (for license testers on an internal-testing install).
        val playBilling = providers.gradleProperty("honey.playBilling").orElse("false").get().toBoolean()
        debug {
            buildConfigField("boolean", "PLAY_BILLING", playBilling.toString())
        }
        release {
            buildConfigField("boolean", "PLAY_BILLING", "true")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    implementation(project(":core"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.health.connect)
    implementation(libs.play.services.auth)
    implementation(libs.play.billing)
    // TasteStore reads and writes the shared HoneyApi.json directly.
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
