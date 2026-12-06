plugins {
    `java-library`
}
// Compile-checks the YouTube GData revival tweak against the SDK (Java 8 bytecode, API-9 signature check from the
// root build). The distributable .ple is produced by `ple build` + `ple pack` from this directory.
// org.json is part of the Android framework (visible to tweaks); the Maven artifact is only for compiling and JVM tests.

dependencies {
    compileOnly(project(":sdk"))
    compileOnly("org.json:json:20090211")
    testImplementation(project(":sdk"))
    testImplementation("org.json:json:20090211")
}

// The endpoint code is ported from the viitube proxy as-is (raw org.json collections and other legacy idioms):
// keep the build strict about errors but do not fail it on those warnings.
tasks.named<JavaCompile>("compileJava") {
    doFirst {
        options.compilerArgs = options.compilerArgs.filter { it != "-Werror" && it != "-Xlint:all" } +
            listOf("-Xlint:-unchecked", "-Xlint:-rawtypes", "-Xlint:-deprecation")
    }
}
