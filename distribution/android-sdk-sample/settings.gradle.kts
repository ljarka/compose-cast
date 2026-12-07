// compose-cast SDK consumer sample (T-061): a plain Android app depending on the published
// io.composecast:sdk-android — no io.composecast.app plugin, no app-shell.
// Walkthrough: docs/guides/android-sdk.md.
// -PcomposecastRepo points at another repository; the SDK version lives in
// gradle/libs.versions.toml (scripts/verify-sdk-consumer.sh rewrites it for the Maven dry run).

pluginManagement {
    repositories {
        maven(providers.gradleProperty("composecastRepo").orNull ?: "https://maven.jarka.club/releases")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven(providers.gradleProperty("composecastRepo").orNull ?: "https://maven.jarka.club/releases")
        google()
        mavenCentral()
    }
}

rootProject.name = "sdk-sample"

include(":app")
