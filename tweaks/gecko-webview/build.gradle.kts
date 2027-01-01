plugins {
    `java-library`
}
// Compile-checks the Gecko WebView tweak against the SDK (Java 8 bytecode, API-9 signature check from the
// root build). The distributable .ple is produced by `ple build` + `ple pack` from this directory.

dependencies {
    compileOnly(project(":sdk"))
    testImplementation(project(":sdk"))
}

// engine-app/ is an Android project of its own; client/ and native/ are built by tools/.
