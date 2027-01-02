plugins {
    `java-library`
}
// Compile-checks the YouTubeFix tweak against the SDK (Java 8 bytecode, API-9 signature check from the root build).
// The distributable .ple is produced by `ple build` + `ple pack` from this directory. app/ is built by tools/.

dependencies {
    compileOnly(project(":sdk"))
    testImplementation(project(":sdk"))
}
