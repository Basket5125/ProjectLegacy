plugins {
    `java-library`
}
// Platform-independent engine parts (ADR-0011): TLS/HTTP server, router, upstream client, DNS.
// Java level, API-9 signature check and test setup come from the root build (ADR-0003).

dependencies {
    api(project(":sdk"))
    api(project(":format"))
    // Upstream HTTP client (ADR-0004): last OkHttp line supporting API 9, with its Okio.
    api(libs.okhttp)
    implementation(libs.okio)

    // Test-only: throwaway CA/leaf generation.
    testImplementation(project(":third-party:bouncycastle"))
}

tasks.named<Test>("test") {
    // Re-enable TLS 1.0/1.1 in the test JVM so legacy-client tests can run (see the properties file).
    val security = file("src/test/resources/legacy-tls.java.security")
    systemProperty("java.security.properties", security.absolutePath)
    inputs.file(security).withPropertyName("legacyTlsSecurity")
    // Optional live-network tests (DoH/UDP against public resolvers): -Pple.liveNet=true
    systemProperty("ple.liveNet", (project.findProperty("ple.liveNet") ?: "false").toString())
}
