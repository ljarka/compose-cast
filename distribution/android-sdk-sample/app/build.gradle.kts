// A plain Android app consuming the published SDK (T-061): no io.composecast.app plugin,
// no app-shell. The release build type minifies with R8 to prove the SDK's consumer rules work.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.composecast.sdksample"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.composecast.sdksample"
        minSdk = 26 // required by the Remote Compose player
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        debug {
            // The demo server on the host, seen from the emulator (verify-sdk-consumer.sh --install).
            // Override for another port/server: -PsampleServerUrl=http://10.0.2.2:8081
            val serverUrl = providers.gradleProperty("sampleServerUrl").orNull ?: "http://10.0.2.2:8080"
            buildConfigField("String", "SERVER_URL", "\"$serverUrl\"")
            manifestPlaceholders["cleartextTraffic"] = "true"
        }
        release {
            // R8 shrinking: the SDK's consumer rules must make this work (T-058, T-061).
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Your production server; release builds should use https.
            buildConfigField("String", "SERVER_URL", "\"https://cast.example.com\"")
            manifestPlaceholders["cleartextTraffic"] = "false"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.composecast.sdk)
    // The app's own UI (the SDK itself needs no Material — it fits any design system).
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.activity.compose)
}
