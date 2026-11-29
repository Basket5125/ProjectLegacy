plugins {
    alias(libs.plugins.android.application)
}

// "Old app" for E2E tests (prompt §11): plain HttpURLConnection + Apache HttpClient with the SYSTEM trust store,
// exactly like unmodified legacy apps. Never shipped to users.
android {
    namespace = "net.ple.testapp.oldclient"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    buildToolsVersion = libs.versions.android.buildTools.get()
    // Apache HttpClient is part of the platform on API <= 22; this only puts it on the compile classpath.
    useLibrary("org.apache.http.legacy")

    defaultConfig {
        applicationId = "net.ple.testapp.oldclient"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    lint {
        lintConfig = rootProject.file("lint.xml")
        abortOnError = true
        // Deliberately uses the deprecated Apache client and cleartext defaults of the old platform.
        disable += setOf("MissingApplicationIcon", "AllowBackup")
    }
}
