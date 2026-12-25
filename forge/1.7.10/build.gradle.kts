import com.gtnewhorizons.retrofuturagradle.mcp.ReobfuscatedJar
import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.LibraryElements
import org.gradle.api.attributes.Usage
import org.gradle.api.attributes.java.TargetJvmVersion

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
    outputClassName.set("dev.robothanzo.discordsync.forge.v1_7_10.Tags")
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
// It must look like a normal runtime classpath to Gradle (RFG adds its own attributes to resolvable
// configurations, which makes a project dependency ambiguous unless the usual ones are requested explicitly).
val shadowImplementation: Configuration = configurations.create("shadowImplementation") {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 8)
    }
}
listOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath").forEach {
    configurations.named(it) { extendsFrom(shadowImplementation) }
}

dependencies {
    shadowImplementation(project(":core"))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.mockito:mockito-core:5.25.0")
    testImplementation("org.assertj:assertj-core:3.27.7")
}

apply(from = rootProject.file("gradle/shading.gradle"))

// jar -> shadowJar (bundle + relocate) -> reobfJar (MCP names -> SRG, the only form a real server understands)
// Keep development jars out of build/libs so they cannot be mistaken for the server jar.
val intermediateJars = layout.buildDirectory.dir("intermediates/jars")
tasks.shadowJar.configure {
    configurations.set(listOf(shadowImplementation))
    archiveClassifier.set("dev")
    destinationDirectory.set(intermediateJars)
}
tasks.jar.configure {
    archiveClassifier.set("dev-preshadow")
    destinationDirectory.set(intermediateJars)
}
tasks.named<ReobfuscatedJar>("reobfJar").configure {
    inputJar.set(tasks.shadowJar.flatMap { it.archiveFile })
    destinationDirectory.set(base.libsDirectory)
}
tasks.assemble.configure {
    dependsOn("reobfJar")
}

tasks.test {
    useJUnitPlatform()
}

// Smoke testing. By default Gradle gives the server an empty stdin; these let a script talk to the console:
//   -PserverInput=stdin         forward Gradle's own stdin (a script can then type commands with delays)
//   -PserverInput=commands.txt  feed a file
// runObfServer boots the real reobfuscated jar (what players actually get); runServer uses the dev classes.
providers.gradleProperty("serverInput").orNull?.let { input ->
    tasks.withType<JavaExec>().matching { it.name == "runServer" || it.name == "runObfServer" }.configureEach {
        standardInput = if (input == "stdin") System.`in` else file(input).inputStream()
    }
}
