plugins {
    `java-library`
}
// Java level, API-9 signature check and test setup come from the root build (ADR-0003).

dependencies {
    api(project(":sdk"))
    // Relocated Bouncy Castle (ple.bc.*), lightweight API only — ADR-0006.
    implementation(project(":third-party:bouncycastle"))
}
