# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

DiscordSync is a **server-side** Minecraft mod (chat bridge, bot status, account linking/whitelist, crash/freeze alerts). Logic lives in a platform-neutral `core` module; each Minecraft version / mod loader is a thin adapter module. Forge 1.7.10 is the only platform so far. See `README.md` for user-facing features, commands and config.

## Commands

Gradle itself needs **JDK 25** (RetroFuturaGradle); the mod is compiled for Java 8. Toolchains are auto-provisioned (foojay resolver).

```bash
./gradlew build                                # compile, test, shade, reobfuscate -> forge/1.7.10/build/libs/DiscordSync-forge-1.7.10-<version>.jar
./gradlew :core:test                           # core tests (runs on JDK 21 by default)
./gradlew :core:test -PtestJdk=8               # core tests on a real Java 8 runtime (CI runs 8 and 21)
./gradlew :core:test --tests '*LinkManagerTest'            # one test class
./gradlew :core:test --tests '*LinkManagerTest.someMethod' # one test method
./gradlew :forge:1.7.10:test                   # adapter tests
python scripts/verify-jar.py <jar> --version <v> <flags from .github/platforms.json "verify">   # packaging checks
scripts/smoke-test.sh                          # boots a real server with the reobfuscated jar (needs bash; downloads Minecraft on first run)
./gradlew :forge:1.7.10:runObfServer           # run the real reobfuscated jar; runServer runs dev classes
```

`-PserverInput=stdin|<file>` feeds the dev server's console (used by the smoke test; script lives in `scripts/smoke-commands.txt`). There is no separate lint task; the compiler is the linter (see below).

## Architecture

**Core never touches the game or JDA directly in a version-specific way.** It talks to the game only through the `Platform` interface (`core/.../platform/`) and is *pushed* events through `DiscordSyncCore.on…` methods (`onPlayerJoin`, `onPlayerChat`, `onServerTick`, `onServerStopped`, …). It talks to Discord only through `DiscordGateway` (`JdaDiscordGateway` in production) and to HTTP through `HttpTransport` (`JdkHttpTransport`). A new platform = implement `Platform`/`PlatformPlayer`/`CommandSource`, convert `McText` to the native chat type, forward events — no core change. Follow `forge/1.7.10/.../DiscordSyncMod.java` for the full event list, and add the module to `settings.gradle.kts` and `.github/platforms.json` (CI, jar verification and release read the latter).

`DiscordSyncCore` is the engine wiring everything: `ConfigManager`, `LinkStore`/`LinkManager`/`WhitelistPolicy`, `ChatBridge` (+ `WebhookClient`), `EventAnnouncer`, `ServerMonitor` (+ `CrashMarker` run-marker file), `StatusPublisher`, `SlashCommands`, and `DiscordCommand` (the in-game `/discord` command, incl. the `ConfigMenu`). Things worth knowing across files:

- **Config is table-driven.** Every setting is a `ConfigOption` declared once in `config/Options.java` (path, `Codec`, default, description; `.secret()`, `.reconnect()`). The YAML writer (with comments), validator, `/discord config` menu and the `DiscordSyncCore.applyConfigChange` reaction logic are all generated from that catalogue. To add a setting: add it to `Options`, then, if changing it needs a side effect, handle its path prefix in `applyConfigChange` (webhook/commands/status refresh) or mark `.reconnect()`. `DISCORDSYNC_TOKEN` env var overrides `discord.token` and is never written to the file.
- **Threading.** `runOnServerThread` is how core code gets back onto the game thread (e.g. kicking a player after an async Discord role lookup). `Platform` methods may be called from any thread unless documented otherwise. The core owns a daemon scheduler (5 s housekeeping: watchdog + status) and a single-thread connector; Discord (re)connects are guarded by a `generation` counter so a newer restart supersedes older attempts.
- **Crash detection relies on lifecycle ordering.** A stop *not* preceded by `onServerStopping()` (Forge's `FMLServerStoppingEvent`, graceful stops only) is treated as a crash. A `.running` marker file catches kill -9/power loss on the next start. Don't reorder or drop these calls in an adapter.
- **Logging.** Libraries log via SLF4J; core ships its own SLF4J provider (`core/logging/DsSlf4jServiceProvider`, registered in `META-INF/services`) that forwards into the platform logger via `CoreLogging`. The shading script must merge/relocate that service file (it does; `verify-jar.py` checks it).
- **Safety rules the bridge enforces:** no `@everyone`/`@here`/role pings through the bridge; webhook messages are never relayed back (echo-loop prevention); webhook-username words Discord rejects are rewritten.

### Build/packaging specifics (Forge 1.7.10 module)

- Pipeline: `jar` → `shadowJar` (bundle `:core` + libs, relocate under `dev.robothanzo.discordsync.libs`) → `reobfJar` (MCP → SRG names). `assemble` depends on `reobfJar`; the final jar is the reobfuscated one. Relocated packages are listed in `gradle/shading.gradle` (a Groovy script on purpose, shared by future platform modules). JDA is deliberately **not** relocated.
- `core` is compiled with `--release 8` and `-Xlint:all -Werror` for **production code only** (tests may produce warnings). Keep Java 8 syntax/API (lambdas are fine; no `var`, no Java 9+ APIs — `--release 8` rejects them). Forge's ASM 5 scanner chokes on newer class files, so `verify-jar.py` fails the build on any class > Java 8, leftover `META-INF/versions`/`module-info`, unrelocated third-party packages, or an un-reobfuscated platform class.
- **Dedicated-server gotchas in 1.7.10 code:** client-only methods are stripped (e.g. `Achievement.getDescription()`), so some code uses SRG `func_…` names directly or reads translations by key. Reobfuscation correctness for fields accessed from `Forge1710Platform` (`tickTimeArray`, `playerEntityList`) is asserted in `.github/platforms.json` via `--srg`; if you touch/add such accesses, update those checks. The smoke test (`scripts/smoke-test.sh`) is the only thing that catches class-loading/relocation/FML event-dispatch problems — unit tests cannot.

### Tests

JUnit 5 + Mockito 4 + AssertJ (Java 8-compatible versions on purpose so the core suite can run on a real JDK 8). Core tests build a real `DiscordSyncCore` through `testsupport/CoreFixture` (fake `Platform`, scripted `DiscordGateway`, `FakeHttp`, `MutableClock`) — prefer extending that over mocking internals. `DiscordSyncCore` takes the gateway, HTTP transport, `Clock` and environment map as constructor arguments precisely so tests can inject them.

## Release / CI

CI (`.github/workflows/ci.yml`) runs core tests on Java 8 and 21, builds every platform in `.github/platforms.json`, runs `verify-jar.py`, then the smoke test. `version` in `gradle.properties` is the base; CI overrides it with `-Pversion`. Releasing = push a `v<semver>` tag (release workflow reuses CI, then publishes to GitHub/Modrinth/CurseForge; `alpha`/`beta`/`rc` in the tag → pre-release). Doc-only changes (`**.md`) skip CI.
