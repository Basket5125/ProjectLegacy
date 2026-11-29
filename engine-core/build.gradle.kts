plugins {
    `java-library`
}
// Platform-independent engine parts (ADR-0011): TLS/HTTP server, router, upstream client, DNS.
// Java level, API-9 signature check and test setup come from the root build (ADR-0003).

dependencies {
    api(project(":sdk"))
    api(project(":format"))
}
