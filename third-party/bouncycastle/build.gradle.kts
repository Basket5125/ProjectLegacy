import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

// Bouncy Castle relocated from org.bouncycastle to ple.bc (ADR-0006).
//
// Android 2.3 ships BC 1.45 on the boot classpath; unrelocated BC classes in our DEX are shadowed by the
// boot copies ("has an earlier definition; blocking out") and fail with NoSuchMethodError at runtime.
//
// Consumers use a plain project dependency: implementation(project(":third-party:bouncycastle")).
// apiElements/runtimeElements publish ONLY the relocated jar and no transitive dependencies, so the
// original org.bouncycastle jars never reach a consumer classpath (asserted by a :format test).
plugins {
    `java-library`
    alias(libs.plugins.shadow)
}

/** Original BC jars; resolved only by shadowJar, never exposed to consumers. */
val bundled: Configuration = configurations.create("bundled") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    bundled(libs.bc.prov)
    bundled(libs.bc.util)
    bundled(libs.bc.pkix)
    bundled(libs.bc.tls)
}

val relocatedJar = tasks.named<ShadowJar>("shadowJar") {
    configurations.set(listOf(bundled))
    archiveClassifier.set("relocated")
    relocate("org.bouncycastle", "ple.bc")
    // Signatures of the original jars become invalid after relocation; multi-release and module
    // descriptors are meaningless on Dalvik.
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/*.EC")
    exclude("META-INF/versions/**", "module-info.class", "**/module-info.class")
    exclude("META-INF/maven/**")
    // The provider service file still names unrelocated classes; P:Le never registers BC as a JCA
    // provider (ADR-0006: lightweight API only), so drop it instead of shipping a broken registration.
    exclude("META-INF/services/**")
    from(layout.projectDirectory.file("LICENSE.txt")) {
        into("META-INF")
        rename { "LICENSE-bouncycastle.txt" }
    }
}

// Publish the relocated jar as this module's only artifact. Secondary variants (classes/resources
// directories) are removed so consumers cannot pick the empty class directory instead of the jar.
listOf("apiElements", "runtimeElements").forEach { name ->
    configurations.named(name) {
        outgoing.artifacts.clear()
        outgoing.variants.clear()
        outgoing.artifact(relocatedJar)
    }
}

tasks.named<Jar>("jar") { enabled = false }

// BC jdk15to18 is Java 5 bytecode. Declaring release 8 sets the published TargetJvmVersion attribute so
// Java-8 consumers (:format, :pki) can depend on this module; there are no sources of our own here.
tasks.named<JavaCompile>("compileJava") { options.release.set(8) }
