plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.myapp"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.myapp" // unique per app; never change it after publishing
        minSdk = 26 // required by the Remote Compose player
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        debug {
            // Your compose-cast server seen from the emulator (10.0.2.2 = the computer's localhost).
            // Another one: ./gradlew installDebug -PserverUrl=http://10.0.2.2:8086
            val serverUrl = providers.gradleProperty("serverUrl").orNull ?: "http://10.0.2.2:8080"
            buildConfigField("String", "SERVER_URL", "\"$serverUrl\"")
            manifestPlaceholders["cleartextTraffic"] = "true"
        }
        release {
            // Your production server (https only).
            buildConfigField("String", "SERVER_URL", "\"https://app.example.com\"")
            manifestPlaceholders["cleartextTraffic"] = "false"
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
}
