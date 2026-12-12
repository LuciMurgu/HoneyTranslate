// Test-only stand-in for a chat app, used by the emulator end-to-end run
// (tools/e2e/run_e2e.py). It installs as package "com.whatsapp" ON THE EMULATOR ONLY and
// posts WhatsApp-style MessagingStyle notifications with made-up text, so the real
// notification listener can be exercised without WhatsApp. Never shipped or published.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.honeytranslate.fakechat"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.whatsapp"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "e2e"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
