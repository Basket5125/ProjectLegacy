plugins {
    `java-library`
}
// Compile-checks the WhatsApp tweak against the SDK in CI (Java 8 bytecode, API-9 signature check from the
// root build) and runs the FunXMPP codec + WAUTH-2 JVM tests. The distributable .ple is produced by
// `ple build` + `ple pack` from this directory.

// Framework classes (SQLite for the history import, BitmapFactory for avatars) come from android.jar.
val androidSdk: String = rootProject.file("local.properties").takeIf { it.exists() }?.readLines()
    ?.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter("=") ?: (System.getenv("ANDROID_HOME") ?: "")

dependencies {
    compileOnly(project(":sdk"))
    compileOnly(files("$androidSdk/platforms/android-34/android.jar"))
    testImplementation(project(":sdk"))
}
