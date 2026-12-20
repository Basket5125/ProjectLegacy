import java.util.Properties

plugins {
    `java-library`
}
// Compile-checks the TuneIn tweak against the SDK in CI (Java 8 bytecode, API-9 signature check from the
// root build). The distributable .ple is produced by `ple build` + `ple pack` from this directory.

val androidSdk: String = rootProject.file("local.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }.getProperty("sdk.dir")
} ?: (System.getenv("ANDROID_HOME") ?: "")

dependencies {
    compileOnly(project(":sdk"))
    testImplementation(project(":sdk"))
}

