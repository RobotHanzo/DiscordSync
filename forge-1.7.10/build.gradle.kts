import com.gtnewhorizons.retrofuturagradle.mcp.ReobfuscatedJar

plugins {
    `java-library`
    id("com.gtnewhorizons.retrofuturagradle") version "2.0.6"
    id("com.gradleup.shadow") version "9.6.1"
}

description = "DiscordSync for Minecraft Forge 1.7.10 (server side)."

base {
    archivesName.set("DiscordSync-forge-1.7.10")
}

// Decouple the JDK that runs Gradle from the JDK used to compile and run the mod: 1.7.10 needs Java 8.
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(8))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

minecraft {
    mcVersion.set("1.7.10")
    username.set("Developer")
    // Generates `Tags.VERSION` so the @Mod annotation can carry the real version.
    injectedTags.put("VERSION", project.version)
    extraRunJvmArguments.add("-ea:${project.group}")
}

tasks.injectTags.configure {
    outputClassName.set("io.github.robothanzo.discordsync.forge1710.Tags")
}

tasks.processResources.configure {
    val projVersion = project.version.toString()
    inputs.property("version", projVersion)
    filesMatching("mcmod.info") {
        expand(mapOf("modVersion" to projVersion))
    }
}

repositories {
    maven {
        name = "GTNH Maven"
        url = uri("https://nexus.gtnewhorizons.com/repository/public/")
    }
    mavenCentral()
}

// Everything in this configuration ends up (relocated) inside the final mod jar.
val shadowImplementation: Configuration = configurations.create("shadowImplementation") {
    isCanBeConsumed = false
    isCanBeResolved = true
}
listOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath").forEach {
    configurations.named(it) { extendsFrom(shadowImplementation) }
}

dependencies {
    shadowImplementation(project(":core"))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.mockito:mockito-core:4.11.0")
    testImplementation("org.assertj:assertj-core:3.27.3")
}

apply(from = rootProject.file("gradle/shading.gradle"))

// jar -> shadowJar (bundle + relocate) -> reobfJar (MCP names -> SRG, the only form a real server understands)
tasks.shadowJar.configure {
    configurations.set(listOf(shadowImplementation))
    archiveClassifier.set("dev")
}
tasks.jar.configure {
    archiveClassifier.set("dev-preshadow")
}
tasks.named<ReobfuscatedJar>("reobfJar").configure {
    inputJar.set(tasks.shadowJar.flatMap { it.archiveFile })
}
tasks.assemble.configure {
    dependsOn("reobfJar")
}

tasks.test {
    useJUnitPlatform()
}
