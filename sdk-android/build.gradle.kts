plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    `maven-publish`
}

// Published libraries (T-055): explicit public API.
kotlin { explicitApi() }

// The RC release this SDK is built with (T-072): a BuildConfig constant from the version catalog
// (same source as sdk-server's rc-version.properties), read by RcPlayerVersion and sent as the
// default X-Composecast-Player-Version. A compile-time constant: survives R8 inlining in apps.
val rcVersion = libs.versions.remote.compose.get()

android {
    namespace = "io.composecast.android"
    compileSdk = 37
    defaultConfig {
        minSdk = 26 // required by remote-player-*
        // R8 rules for apps that minify (T-058): packaged into the AAR as proguard.txt.
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "RC_VERSION", "\"$rcVersion\"")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true // RC_VERSION constant (T-072)
    }
    lint {
        // Remote Compose alpha20 has no public player API: everything is
        // @RestrictTo(LIBRARY_GROUP). Using it is a deliberate decision confined to this module
        // (see AGENTS.md), so it is a warning here and stays an error everywhere else.
        warning += "RestrictedApi"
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
    api(project(":protocol")) // Action is part of the public API (ComposeCastScreen)
    implementation(libs.remote.core)
    implementation(libs.remote.player.core)
    implementation(libs.remote.player.view)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation(libs.lifecycle.runtime.compose) // live screens: only while the app is started
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.client.logging)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.material.icons.core) // ComposeCastIcons (T-086): vectors only, no Material 3
    implementation(libs.activity.compose) // BackHandler in ComposeCastFlow (T-059); no Material
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
    testImplementation(libs.ktor.client.mock)
    // liveScreen over a real WebSocket (MockEngine has no WebSocket support).
    testImplementation(libs.ktor.server.netty)
    testImplementation(libs.ktor.server.websockets)
}
