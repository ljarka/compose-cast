// Plugin versions for the sample app (its own catalog: an external project). AGP 9 compiles
// Kotlin itself (built-in Kotlin); only the Compose compiler plugin is applied on top.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
