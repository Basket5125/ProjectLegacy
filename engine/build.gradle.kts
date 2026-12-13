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

    testOptions {
        // Pure-Java classes (e.g. the IPC JSON codec) are tested on the JVM; tests must not touch android.* APIs.
        unitTests.all { it.useJUnitPlatform() }
        // EngineLogImpl mirrors entries to android.util.Log; on the JVM those stubs return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    api(project(":sdk"))
    implementation(project(":format"))
    implementation(project(":engine-core"))
    implementation(project(":pki"))
    implementation(project(":root"))
    // Pure-Java TLS 1.2/1.3 upstream where Conscrypt cannot run (ARMv6, API < 20).
    implementation(project(":third-party:bouncycastle"))
    // Modern TLS for upstream on old Android, loaded only after the out-of-process probe passes (ADR-0004).
    implementation(libs.conscrypt.android)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
