buildscript {
    // Minimum safe versions of libraries the build tools pull in indirectly (Dependabot alerts).
    // Remove an entry once the tools themselves require that version or newer.
    val patched by extra(
        listOf(
            "com.google.guava:guava:33.7.2-jre",
            "org.apache.commons:commons-lang3:3.22.0",
            "org.apache.httpcomponents:httpclient:4.5.14",
            "org.bitbucket.b_c:jose4j:0.9.6",
            "org.bouncycastle:bcpkix-jdk18on:1.87",
            "org.bouncycastle:bcprov-jdk18on:1.87",
            "org.bouncycastle:bcutil-jdk18on:1.87",
            "org.jdom:jdom2:2.0.6.1",
        )
    )
    dependencies {
        constraints { patched.forEach { classpath(it) } }
        // The Android plugin compiles Kotlin itself; this picks the Kotlin version it uses.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

// The same minimums for the tools each module resolves for itself (lint, test platform and so on).
val patched: List<String> by extra
subprojects {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            val minimum = patched.firstOrNull { it.startsWith("${requested.group}:${requested.name}:") }
            if (minimum != null) {
                useVersion(minimum.substringAfterLast(':'))
                because("security fix")
            }
        }
    }
}
