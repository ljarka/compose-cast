// AGP 9 compiles Kotlin itself (built-in Kotlin); only the Compose compiler plugin is added.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
