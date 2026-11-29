plugins {
    `java-library`
}
// Java level, API-9 signature check and test setup come from the root build (ADR-0003).

dependencies {
    api(project(":sdk"))
    // Test-only, never packaged: checks the conformance vectors against docs/format/manifest.schema.json.
    testImplementation(libs.json.schema.validator)
}

tasks.named<Test>("test") {
    systemProperty("ple.schemaFile", rootProject.file("docs/format/manifest.schema.json").absolutePath)
    inputs.file(rootProject.file("docs/format/manifest.schema.json"))
}
