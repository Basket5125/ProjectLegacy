import ru.vyarus.gradle.plugin.animalsniffer.AnimalSnifferExtension

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.animalsniffer) apply false
    alias(libs.plugins.shadow) apply false
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val api9Signature = "net.sf.androidscents.signature:android-api-level-9:" +
    catalog.findVersion("android-api9-signature").get().requiredVersion + "@signature"

/** Pure-Java modules that run on the device: bytecode for Java 8, API checked against Android 9 (ADR-0003). */
val deviceJavaModules = setOf(":sdk", ":format", ":pki", ":engine-core", ":tweaks:hello-legacy", ":tweaks:genie-news", ":tweaks:play-music", ":tweaks:youtube-gdata", ":tweaks:pinterest", ":tweaks:instagram", ":tweaks:allegro", ":tweaks:demo-lib", ":tweaks:hello-repo", ":tweaks:whatsapp")

subprojects {
    plugins.withId("java") {
        extensions.configure<JavaPluginExtension> {
            toolchain { languageVersion.set(JavaLanguageVersion.of(17)) }
        }
        dependencies {
            "testImplementation"(platform(catalog.findLibrary("junit-bom").get()))
            "testImplementation"(catalog.findLibrary("junit-jupiter").get())
            "testRuntimeOnly"(catalog.findLibrary("junit-platform-launcher").get())
        }
        tasks.withType<Test>().configureEach { useJUnitPlatform() }
        // Test code may use the full JDK; only main code is constrained.
        tasks.named<JavaCompile>("compileTestJava") { options.release.set(17) }
        tasks.withType<JavaCompile>().configureEach {
            options.encoding = "UTF-8"
            options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-options", "-Werror"))
        }
    }

    if (path in deviceJavaModules) {
        apply(plugin = "ru.vyarus.animalsniffer")
        plugins.withId("java") {
            tasks.named<JavaCompile>("compileJava") { options.release.set(8) }
            dependencies { "signature"(api9Signature) }
            extensions.configure<AnimalSnifferExtension> {
                sourceSets = listOf(the<SourceSetContainer>()["main"])
                // D8 backports try-with-resources (Throwable.addSuppressed is API 19) for min-api < 19;
                // verified on API 10 in the Phase 0 spike. Do not call Throwable API-19 methods directly.
                ignore = listOf("java.lang.Throwable")
            }
        }
    }
}
