plugins {
    `java-library`
}
// Platform-independent engine parts (ADR-0011): TLS/HTTP server, router, upstream client, DNS.
// Java level, API-9 signature check and test setup come from the root build (ADR-0003).

dependencies {
    api(project(":sdk"))
    api(project(":format"))

    // Test-only: throwaway CA/leaf generation and an OkHttp 3.12 client like the upstream one.
    testImplementation(project(":third-party:bouncycastle"))
    testImplementation(libs.okhttp)
    testImplementation(libs.okio)
}

tasks.named<Test>("test") {
    // Re-enable TLS 1.0/1.1 in the test JVM so legacy-client tests can run (see the properties file).
    val security = file("src/test/resources/legacy-tls.java.security")
    systemProperty("java.security.properties", security.absolutePath)
    inputs.file(security).withPropertyName("legacyTlsSecurity")
}
