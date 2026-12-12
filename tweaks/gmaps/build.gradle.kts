plugins {
    `java-library`
}
// Compile-checks the Google Maps kill-switch tweak against the SDK (Java 8 bytecode, API-9 signature check from the
// root build). The distributable .ple is produced by `ple build` + `ple pack` from this directory.

dependencies {
    compileOnly(project(":sdk"))
    testImplementation(project(":sdk"))
}
