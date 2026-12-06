plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "space.galaxyone.sessioncam"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "space.galaxyone.sessioncam"
        minSdk = 29          // Android 10: needed for WifiNetworkSpecifier
        targetSdk = 35
        versionCode = 29
        versionName = "0.10.0"
    }

    buildTypes {
        // Releases are built unsigned; the release workflow signs them in a separate job.
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        // The Bouncy Castle jars each carry the same multi-release metadata paths.
        resources.excludes += setOf("META-INF/versions/**", "META-INF/LICENSE.md")
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.car.app:app:1.7.0")

    // TLS 1.0/1.1 for camera pairing, which Android's own library drops on newer releases.
    implementation("org.bouncycastle:bctls-jdk18on:1.87")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    // The real org.json; Android's stub in unit tests only throws.
    testImplementation("org.json:json:20260814")

    // Plays the camera's MPEG-TS live preview over UDP.
    implementation("org.videolan.android:libvlc-all:3.7.8")
}

// List each test in the build log, so it's visible that they ran.
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
