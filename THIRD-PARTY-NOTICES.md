# Third-party notices

The DiscordSync mod jar bundles the libraries below. Except for JDA's own package, they are relocated under
`dev.robothanzo.discordsync.libs` so they cannot conflict with other mods. Each library remains under its own license.

| Library | License | Project |
|---|---|---|
| JDA (Java Discord API) | Apache-2.0 | https://github.com/discord-jda/JDA |
| OkHttp, Okio | Apache-2.0 | https://github.com/square/okhttp |
| Kotlin standard library | Apache-2.0 | https://github.com/JetBrains/kotlin |
| Jackson (core, databind, annotations) | Apache-2.0 | https://github.com/FasterXML/jackson |
| SnakeYAML | Apache-2.0 | https://bitbucket.org/snakeyaml/snakeyaml |
| nv-websocket-client | Apache-2.0 | https://github.com/TakahikoKawasaki/nv-websocket-client |
| Apache Commons Collections | Apache-2.0 | https://commons.apache.org/proper/commons-collections/ |
| SLF4J API | MIT | https://www.slf4j.org |
| JetBrains annotations | Apache-2.0 | https://github.com/JetBrains/java-annotations |
| **Trove4j** | **LGPL-2.1** | https://bitbucket.org/trove4j/trove |

## About Trove4j (LGPL-2.1)

JDA depends on Trove4j and so the jar includes it (relocated). The LGPL-2.1 allows this, and requires that you can
replace the library with a modified version. Because DiscordSync is open source and built with Gradle, you can do that
by rebuilding from this repository with a different Trove4j version (`./gradlew build`). The complete Trove4j source
is available at the project link above.

## Build tooling

The Forge 1.7.10 module is built with [RetroFuturaGradle](https://github.com/GTNewHorizons/RetroFuturaGradle)
(LGPL-2.1). Nothing from it ends up in the mod jar. Minecraft and Forge are not redistributed.
