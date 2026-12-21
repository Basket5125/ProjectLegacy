import java.util.Properties

plugins {
    `java-library`
}
// Compile-checks the AccuWeather revival tweak against the SDK in CI (Java 8 bytecode, API-9 signature check from the
// root build). The distributable .ple is produced by `ple build` + `ple pack` from this directory.

// Parsed as a properties file so Windows paths (C\\:\\Users\\...) are unescaped (PR #8 by SpareEnderboy).
val androidSdk: String = rootProject.file("local.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }.getProperty("sdk.dir")
} ?: (System.getenv("ANDROID_HOME") ?: "")

dependencies {
    compileOnly(project(":sdk"))
    // WorldCities reads the Samsung widget's city list with android.database.sqlite.
    compileOnly(files("$androidSdk/platforms/android-34/android.jar"))
    testImplementation(project(":sdk"))
}
