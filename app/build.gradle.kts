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
        targetSdk = 35
        versionCode = 20
        versionName = "0.5.3"
    }

    signingConfigs {
        // Builds are signed with the project's own key when it's provided (GitHub Actions does),
        // so each release installs over the last one. Otherwise the local debug key is used.
        getByName("debug") {
            val keystore = System.getenv("SIGNING_KEYSTORE")
            if (!keystore.isNullOrBlank()) {
                storeFile = file(keystore)
                storeType = "pkcs12"
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "sessioncam"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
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
    packaging {
        // The Bouncy Castle jars each carry the same multi-release metadata paths.
        resources.excludes += setOf("META-INF/versions/**", "META-INF/LICENSE.md")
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

    // TLS 1.0/1.1 for camera pairing, which Android's own library drops on newer releases.
    implementation("org.bouncycastle:bctls-jdk18on:1.87")

    // Plays the camera's MPEG-TS live preview over UDP.
    // Check Maven Central for a newer 3.x release (newer builds support 16 KB page devices).
    implementation("org.videolan.android:libvlc-all:3.5.1")
}
