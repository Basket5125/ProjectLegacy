plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "net.ple.engine"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    buildToolsVersion = libs.versions.android.buildTools.get()

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt() // ADR-0001
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    lint {
        lintConfig = rootProject.file("lint.xml")
        abortOnError = true
    }
}

dependencies {
    api(project(":sdk"))
    implementation(project(":format"))
    implementation(project(":engine-core"))
    implementation(project(":pki"))
    implementation(project(":root"))
    // Modern TLS for upstream on old Android, loaded only after the out-of-process probe passes (ADR-0004).
    implementation(libs.conscrypt.android)
}
