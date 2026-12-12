pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "HoneyTranslate"
include(":core", ":app")
// Test-only helper for the emulator end-to-end run (tools/e2e). Never shipped.
include(":fakechat")
