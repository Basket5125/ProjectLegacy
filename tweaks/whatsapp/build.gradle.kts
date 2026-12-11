plugins {
    `java-library`
}
// Compile-checks the WhatsApp tweak against the SDK in CI (Java 8 bytecode, API-9 signature check from the
// root build) and runs the FunXMPP codec + WAUTH-2 JVM tests. The distributable .ple is produced by
// `ple build` + `ple pack` from this directory.

dependencies {
    compileOnly(project(":sdk"))
    testImplementation(project(":sdk"))
}
