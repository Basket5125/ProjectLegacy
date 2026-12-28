plugins {
    `java-library`
}
// Compile-checks the musical.ly revival tweak against the SDK (Java 8 bytecode, API-9 signature check from the
// root build). The distributable .ple is produced by `ple build` + `ple pack` from this directory.
// org.json is part of the Android framework (visible to tweaks); the Maven artifact is only for compiling and JVM tests.

dependencies {
    compileOnly(project(":sdk"))
    compileOnly("org.json:json:20090211")
    testImplementation(project(":sdk"))
    testImplementation("org.json:json:20090211")
}
