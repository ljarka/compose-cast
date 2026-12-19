// A compose-cast Android app: a plain Android project that shows the screens of your
// compose-cast server through the SDK (io.composecast:sdk-android). Copy this directory to start
// (README.md). maven.jarka.club hosts compose-cast's artifacts.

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
        maven("https://maven.jarka.club/releases")
        google()
        mavenCentral()
    }
}

rootProject.name = "my-app"
include(":app")
