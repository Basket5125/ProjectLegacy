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
        versionCode = 1
        versionName = "0.0.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Phase 0: release is signed with the debug key so it can be smoke-tested.
            // A real release key (kept out of the repo) arrives with the first distributable build.
            signingConfig = signingConfigs.getByName("debug")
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
