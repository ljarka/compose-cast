// The Preview app's authoring chat (T-079, ADR 0047): sign in to the connected server, chat with
// its screen AI, see the draft as a Remote Compose preview, publish. A2UI renders only the chat's
// controls. The io.composecast.app plugin adds this library only when app.preview=true, so branded
// apps never contain it (or the alpha Compose it pulls in, docs/a2ui.md).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    `maven-publish`
}

android {
    namespace = "io.composecast.authoring"
    compileSdk = 37
    compileSdkMinor = 1 // A2UI alpha03 needs Android 37.1 APIs (AAR metadata); the plugin sets it for app-preview too
    defaultConfig {
        minSdk = 26 // like app-shell and sdk-android (remote-player-*)
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    publishing {
        singleVariant("release") { withSourcesJar() }
    }
}

publishing {
    publications {
        register<MavenPublication>("release") {
            afterEvaluate { from(components["release"]) }
        }
    }
}

dependencies {
    implementation(project(":app-shell")) // ShellExtension, the hook this module fills
    implementation(project(":sdk-android")) // ComposeCastView: the draft preview
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.a2ui.model)
    implementation(libs.a2ui.compose.runtime)
    implementation(libs.a2ui.compose.ui)
    implementation(libs.compose.material3.a2ui)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
    testImplementation(libs.ktor.client.mock)
}
