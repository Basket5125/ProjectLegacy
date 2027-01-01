import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "net.ple.manager"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    buildToolsVersion = libs.versions.android.buildTools.get()

    defaultConfig {
        applicationId = "net.ple.manager"
        minSdk = libs.versions.android.minSdk.get().toInt()       // ADR-0001
        targetSdk = libs.versions.android.targetSdk.get().toInt() // ADR-0001
        versionCode = 10
        versionName = "0.1.8"
        ndk {
            // Conscrypt ships 32- and 64-bit libraries. Devices up to Android 5.1 run 32-bit apps fine
            // (a 64-bit device falls back to 32-bit when the APK has no 64-bit libs), so keep only these.
            // "armeabi" holds only a placeholder file so ARMv6 devices can install the APK (ADR-0004).
            abiFilters += listOf("armeabi", "armeabi-v7a", "x86")
        }
    }

    // Release key lives outside the repo (~/.ple/keys/release-signing.properties, or PLE_RELEASE_SIGNING).
    // Without it, release builds fall back to the debug key so CI and smoke tests still work.
    val releaseSigning = File(
        System.getenv("PLE_RELEASE_SIGNING") ?: (System.getProperty("user.home") + "/.ple/keys/release-signing.properties")
    )
    if (releaseSigning.isFile) {
        val p = Properties().apply { releaseSigning.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = file(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
            enableV1Signing = true // Android 2.3-6.0 verify only v1 (JAR) signatures
            enableV2Signing = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    buildTypes {
        debug {
            // Unshrunk debug DEX reached ~54k of the 65,536-method limit (ADR-0008): shrink, but don't obfuscate,
            // so stack traces stay readable.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro", "proguard-debug.pro")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    lint {
        lintConfig = rootProject.file("lint.xml")
        abortOnError = true
        checkReleaseBuilds = true
        checkDependencies = true
    }
}

dependencies {
    implementation(project(":engine"))
}
