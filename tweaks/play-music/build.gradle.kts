import java.util.Properties

plugins {
    `java-library`
}
// Compile-checks the Play Music revival tweak against the SDK in CI (Java 8 bytecode, API-9 signature check from the
// root build). The distributable .ple is produced by `ple build` + `ple pack` from this directory. org.json is part of
// the Android framework (visible to tweaks at runtime); here it comes from a standalone jar for compile and tests.

// SQLiteDatabase for the settings of the app comes from android.jar.
val androidSdk: String = rootProject.file("local.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }.getProperty("sdk.dir")
} ?: (System.getenv("ANDROID_HOME") ?: "")

dependencies {
    compileOnly(project(":sdk"))
    compileOnly("org.json:json:20240303")
    compileOnly(files("$androidSdk/platforms/android-34/android.jar"))
    testImplementation(project(":sdk"))
    testImplementation("org.json:json:20240303")
}
