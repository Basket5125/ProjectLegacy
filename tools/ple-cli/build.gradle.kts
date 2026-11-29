plugins {
    application
}
// Desktop-only tool: may use the full JDK 17 API. Code shared with the device lives in :format / :pki.

dependencies {
    implementation(project(":format"))
    implementation(project(":pki"))
}

tasks.named<JavaCompile>("compileJava") { options.release.set(17) }

application {
    applicationName = "ple"
    mainClass.set("net.ple.cli.Main")
}
