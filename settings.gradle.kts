rootProject.name = "DiscordSync"

pluginManagement {
    repositories {
        maven {
            // RetroFuturaGradle (Forge 1.7.10 toolchain)
            name = "GTNH Maven"
            url = uri("https://nexus.gtnewhorizons.com/repository/public/")
            mavenContent {
                includeGroup("com.gtnewhorizons")
                includeGroupByRegex("com\\.gtnewhorizons\\..+")
            }
        }
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Automatic toolchain provisioning (the 1.7.10 module needs a Java 8 toolchain)
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

// Platform-neutral logic: config, Discord bridge, linking, formatting, commands.
include("core")
// Platform adapters, one directory per loader and version (forge/1.7.10, later e.g. fabric/1.20.1).
// Add new ones here (and in .github/platforms.json).
include(":forge:1.7.10")
