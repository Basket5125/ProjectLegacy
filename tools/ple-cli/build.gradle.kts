plugins {
    application
}
// Desktop-only tool: may use the full JDK 17 API. Code shared with the device lives in :format / :pki.

dependencies {
    implementation(project(":format"))
    implementation(project(":pki"))
    implementation(project(":sdk"))
    implementation(project(":third-party:bouncycastle"))
}

tasks.named<JavaCompile>("compileJava") { options.release.set(17) }

// The CLI ships with the PLE app's release (asset ple-cli-<version>.zip) and carries the app's version, which is
// what its update check compares with the latest GitHub release.
version = Regex("versionName\\s*=\\s*\"([^\"]+)\"")
    .find(rootProject.file("app/build.gradle.kts").readText())?.groupValues?.get(1) ?: "0.0.0"

val generateVersion by tasks.registering {
    val out = layout.buildDirectory.dir("generated/version")
    val v = version.toString()
    inputs.property("version", v)
    outputs.dir(out)
    doLast {
        val f = out.get().file("net/ple/cli/ple-cli.properties").asFile
        f.parentFile.mkdirs()
        f.writeText("version=$v\n")
    }
}
sourceSets["main"].resources.srcDir(generateVersion)

// Release asset name the update check looks for: ple-cli-<version>.zip (install dir stays build/install/ple).
tasks.named<Zip>("distZip") { archiveBaseName.set("ple-cli") }

application {
    applicationName = "ple"
    mainClass.set("net.ple.cli.Main")
}

tasks.withType<Test>().configureEach {
    // BuildCommandTest runs real javac + d8; it needs the Android SDK location.
    val androidHome = System.getenv("ANDROID_HOME") ?: "${System.getProperty("user.home")}/Library/Android/sdk"
    if (file(androidHome).isDirectory) {
        environment("ANDROID_HOME", androidHome)
    }
}

tasks.named<Test>("test") {
    val hello = rootProject.file("tweaks/hello-legacy")
    systemProperty("ple.helloLegacyDir", hello.absolutePath)
    inputs.dir(hello.resolve("src")).withPropertyName("helloLegacySources")
    inputs.file(hello.resolve("manifest.json")).withPropertyName("helloLegacyManifest")
}
