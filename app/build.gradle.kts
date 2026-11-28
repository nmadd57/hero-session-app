plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "space.galaxyone.sessioncam"
    compileSdk = 35

    defaultConfig {
        applicationId = "space.galaxyone.sessioncam"
        minSdk = 29          // Android 10: needed for WifiNetworkSpecifier
        // Stay on 34: apps targeting 35 can't use TLS 1.0/1.1, which camera pairing needs.
        targetSdk = 34
        versionCode = 5
        versionName = "0.1.4"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Plays the camera's MPEG-TS live preview over UDP.
    // Check Maven Central for a newer 3.x release (newer builds support 16 KB page devices).
    implementation("org.videolan.android:libvlc-all:3.5.1")
}
