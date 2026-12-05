plugins {
    `java-library`
}
// Compile-checks the Play Music revival tweak against the SDK in CI (Java 8 bytecode, API-9 signature check from the
// root build). The distributable .ple is produced by `ple build` + `ple pack` from this directory. org.json is part of
// the Android framework (visible to tweaks at runtime); here it comes from a standalone jar for compile and tests.

dependencies {
    compileOnly(project(":sdk"))
    compileOnly("org.json:json:20240303")
    testImplementation(project(":sdk"))
    testImplementation("org.json:json:20240303")
}
