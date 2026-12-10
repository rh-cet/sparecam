plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

android {
    namespace = "app.sparecam"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.sparecam"
        minSdk = 26
        targetSdk = 34
        // Each GitHub build gets a higher number, so a new APK installs over the old one.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.2.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"

        // Optional relay for networks that block direct connections (README, "Relay").
        buildConfigField("String", "TURN_URLS", "\"${System.getenv("TURN_URLS") ?: ""}\"")
        buildConfigField("String", "TURN_USERNAME", "\"${System.getenv("TURN_USERNAME") ?: ""}\"")
        buildConfigField("String", "TURN_CREDENTIAL", "\"${System.getenv("TURN_CREDENTIAL") ?: ""}\"")
    }

    signingConfigs {
        // A fixed key kept in the repo, so every build is signed the same way
        // and Android accepts updates without uninstalling.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.navigation:navigation-compose:2.8.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")
    implementation("androidx.core:core-ktx:1.13.1")

    implementation(platform("com.google.firebase:firebase-bom:33.3.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-database")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Google sign-in for Drive access on the viewer.
    implementation("com.google.android.gms:play-services-auth:21.2.0")

    // WebRTC: live video and audio between the phones (and the Mac).
    implementation("io.getstream:stream-webrtc-android:1.1.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
