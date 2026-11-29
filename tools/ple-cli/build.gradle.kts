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
