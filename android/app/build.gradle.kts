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
        // Play release builds pass these from CI (.github/workflows/play-release.yml):
        // each Play upload needs a higher versionCode.
        versionCode = providers.gradleProperty("honey.versionCode").orElse("2").get().toInt()
        versionName = providers.gradleProperty("honey.versionName").orElse("0.1.1").get()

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
        // Automatic reading of chat notifications. Off only in the "sideload" test build.
        buildConfigField("boolean", "AUTO_READ", "true")
        // "Keep this song" (a paid download). Off only in the "sideload" test build.
        buildConfigField("boolean", "SELL_SONGS", "true")
        // Romanian song styles (lăutărească la rece, oriental, doină, horă): only "Honey Test RO".
        buildConfigField("boolean", "ROMANIAN_STYLES", "false")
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
        // Play upload key. Only CI has it: the release workflow decrypts it and passes its
        // path and password in these environment variables. Without them bundleRelease
        // still builds, just unsigned.
        val uploadStore = providers.environmentVariable("HONEY_UPLOAD_STORE_FILE").orNull
        val uploadPassword = providers.environmentVariable("HONEY_UPLOAD_KEY_PASSWORD").orNull
        if (uploadStore != null && uploadPassword != null) {
            create("upload") {
                storeFile = file(uploadStore)
                storePassword = uploadPassword
                keyAlias = "upload"
                keyPassword = uploadPassword
            }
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
            signingConfigs.findByName("upload")?.let { signingConfig = it }
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // A separate test app installed from an APK file, NOT from Google Play
        // (.github/workflows/sideload-apk.yml). Own app id and name, so it sits next to the
        // Play app. No notification listener (src/sideload/AndroidManifest.xml): Play Protect
        // blocks file installs of apps that declare one. Messages come in by share, paste,
        // exported chats and screenshots. No "Keep this song" (Play Billing needs Play).
        // Adding this build type changes nothing in the release bundle or APK.
        create("sideload") {
            initWith(getByName("release"))
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "PLAY_BILLING", "false")
            buildConfigField("boolean", "AUTO_READ", "false")
            buildConfigField("boolean", "SELL_SONGS", "false")
        }
        // "Honey Test RO": the same test app plus Romanian song styles (Lucian, Dec 13). Own app id
        // and name, so it installs next to Honey Test. Manifest and icon: src/sideloadRo/.
        create("sideloadRo") {
            initWith(getByName("sideload"))
            applicationIdSuffix = ".testro"
            versionNameSuffix = "-test-ro"
            matchingFallbacks += listOf("sideload", "release")
            buildConfigField("boolean", "ROMANIAN_STYLES", "true")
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
