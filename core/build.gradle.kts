plugins {
    `java-library`
}

description = "DiscordSync core: platform-neutral Discord bridge, config, account linking, formatting and commands."

// Minecraft 1.7.10 servers overwhelmingly run on Java 8, so the core is compiled to Java 8 bytecode
// (and restricted to the Java 8 API via --release) no matter which JDK runs Gradle.
tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-options,-processing", "-Werror"))
}

repositories {
    mavenCentral()
}

dependencies {
    // JDA is the only Discord dependency. Voice support (opus-java, tink) is never used by a chat bridge.
    implementation("net.dv8tion:JDA:6.7.0") {
        exclude(module = "opus-java")
        exclude(group = "com.google.crypto.tink")
    }
    // JDA only exposes these at runtime; declare them so the core can use them directly (versions match JDA 6.7.0).
    implementation("com.fasterxml.jackson.core:jackson-databind:2.22.2")
    implementation("org.slf4j:slf4j-api:2.0.19")
    implementation("org.yaml:snakeyaml:2.4")

    // --- tests (Java 8 compatible versions so the suite can also run on a real JDK 8) ---
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.mockito:mockito-core:4.11.0")
    testImplementation("org.mockito:mockito-junit-jupiter:4.11.0")
    testImplementation("org.assertj:assertj-core:3.27.3")
    // Newer byte-buddy than Mockito 4 ships with, so it understands recent JDKs.
    testImplementation("net.bytebuddy:byte-buddy:1.17.5")
    testImplementation("net.bytebuddy:byte-buddy-agent:1.17.5")
}

tasks.test {
    useJUnitPlatform()
    // `-PtestJdk=8` runs the suite on a real Java 8 runtime (CI does this) to prove Java 8 compatibility.
    val testJdk = providers.gradleProperty("testJdk")
    if (testJdk.isPresent) {
        javaLauncher.set(javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(testJdk.get().toInt()))
        })
    }
    testLogging {
        events("failed", "skipped")
        showStandardStreams = false
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
