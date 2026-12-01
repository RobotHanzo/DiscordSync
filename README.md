<h1 align="center">
  <img src="assets/branding/banner.png" alt="DiscordSync: Minecraft ↔ Discord" width="100%">
</h1>

<p align="center">
  <a href="https://github.com/RobotHanzo/DiscordSync/actions/workflows/ci.yml"><img alt="CI" src="https://img.shields.io/github/actions/workflow/status/RobotHanzo/DiscordSync/ci.yml?branch=main&label=CI&style=flat-square"></a>
  <a href="https://github.com/RobotHanzo/DiscordSync/releases"><img alt="Release" src="https://img.shields.io/github/v/release/RobotHanzo/DiscordSync?include_prereleases&color=5865f2&style=flat-square"></a>
  <a href="LICENSE"><img alt="License: MIT" src="https://img.shields.io/badge/license-MIT-5cae3f?style=flat-square"></a>
  <img alt="Minecraft 1.7.10" src="https://img.shields.io/badge/Minecraft-1.7.10-5cae3f?style=flat-square">
  <img alt="Java 8+" src="https://img.shields.io/badge/Java-8%2B-5865f2?style=flat-square">
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#quick-start">Quick start</a> ·
  <a href="#commands">Commands</a> ·
  <a href="#configuration">Configuration</a> ·
  <a href="#troubleshooting">Troubleshooting</a> ·
  <a href="https://github.com/RobotHanzo/DiscordSync/releases">Download</a>
</p>

A **server-side** Minecraft mod that syncs chat with a Discord channel, shows live server status on the bot,
links Minecraft and Discord accounts (optionally as a whitelist) and tells Discord when the server crashes or
freezes. Players do **not** need to install anything.

Built for more than one Minecraft version from day one: the logic lives in a platform-neutral `core` module and each
Minecraft version / mod loader is a thin adapter. **Forge 1.7.10 is the first supported platform.**

## Features

| | |
|---|---|
| **Two-way chat** | Minecraft ⇄ Discord, with attachments (clickable), replies, and `@PlayerName` → real Discord mention for linked players. Nobody can ever ping `@everyone`, `@here` or roles through the bridge. |
| **Webhook mode** | Minecraft chat appears in Discord under the player's own name with their **head as the avatar**. Falls back to normal bot messages automatically if the webhook is unavailable. |
| **Discord slash commands** | `/list`, `/status`, `/link`, `/unlink`, `/whois`, and an opt-in, role-gated `/console`. |
| **Bot status & channel topic** | Live player count, TPS, uptime… shown as the bot's status ("Playing 3/20 players online") and/or in a channel's topic line. |
| **Crash detection** | Detects in-game crashes (with crash report summary), processes that were killed or lost power (reported on the next start) and graceful shutdowns. |
| **Freeze watchdog** | Alerts when the server stops ticking, attaches the main thread's stack trace, and reports the recovery. |
| **Player events** | Join, leave, **timeout**, kick (with reason), **death messages**, and **achievements** (advancements). Plain messages or colored embeds; every message is a template. |
| **Account linking** | `/discord link` in game ⇄ `/link` in Discord, from either side. Optional **whitelist mode**: only linked players (optionally holding a Discord role) may join. |
| **Interactive config menu** | `/discord config` is a clickable in-game editor. Every edit is validated, saved and **applied immediately**. Editing `config.yml` by hand is applied automatically too. |

## Quick start

### 1. Create the Discord bot

1. Go to the [Discord Developer Portal](https://discord.com/developers/applications) → **New Application** → **Bot** →
   copy the **token**.
2. On the same Bot page enable **MESSAGE CONTENT INTENT** (required to read chat).
3. Invite the bot with the scopes `bot` and `applications.commands` and these permissions: *View Channels*,
   *Send Messages*, *Embed Links*, *Read Message History*, plus optionally *Manage Webhooks* (webhook mode),
   *Manage Channels* (channel topic) and *Manage Roles* (linked role).
4. In Discord enable **Developer Mode** (Settings → Advanced) so you can *Copy ID* of your server and channel.

### 2. Install

1. Download the jar for your Minecraft version from [Releases](https://github.com/RobotHanzo/DiscordSync/releases)
   (or Modrinth / CurseForge) and put it in the server's `mods` folder. Needs **Java 8 or newer**.
2. Start the server once. `config/DiscordSync/config.yml` is created.
3. Set `discord.token` and `discord.chat-channel-id` — either in the file or in game with the menu:

   ```
   /discord config set discord.token <token>
   /discord config set discord.chat-channel-id <channel id>
   ```

   Prefer the environment variable `DISCORDSYNC_TOKEN` for the token on shared hosting: it overrides the file and is
   never written to it. Setting `discord.guild-id` makes slash commands appear instantly.

That's it — changes apply immediately; no restart is needed.

## Commands

### In game / console — `/discord`

| Command | Who | What it does |
|---|---|---|
| `/discord` · `/discord help` | everyone | Lists the commands you may use |
| `/discord bugs` · `/discord bug` | everyone | Shows the [issue tracker](https://github.com/RobotHanzo/DiscordSync/issues) link (clickable) |
| `/discord link [code]` | players | Start linking (get a code) or finish a link started in Discord |
| `/discord unlink [player]` | players / admins | Remove your link (admins: someone else's) |
| `/discord whois <player>` | admins | Which Discord account a player linked |
| `/discord status` | admins | Connection, channel, webhook, linked accounts, server state |
| `/discord reload` | admins | Re-read the config **and restart the Discord connection** |
| `/discord config` | admins | Interactive settings menu (see below) |

"Admin" means the console, or operator level ≥ `general.admin-op-level` (default 3).

### Interactive config — `/discord config`

Click a section, then click a value: booleans and enums are one-click buttons, text opens the chat box pre-filled,
and hovering a name shows its description, accepted values and default. Secrets are never shown. Everything is also
available as commands:

```
/discord config <section> [page]          /discord config set <setting> <value>
/discord config get <setting>             /discord config reset <setting>
/discord config add|remove <setting> <value>      (for lists such as discord.admin-role-ids)
```

Changes are saved to `config.yml` and applied at once. Settings that need a new Discord connection (token, guild)
reconnect on their own.

### In Discord — slash commands

`/list` · `/status` · `/link [code]` · `/unlink` · `/whois [user|player]` · `/console <command>` (disabled by default;
set `commands.console-enabled` and restrict it with `commands.console-role-ids`).

## Account linking & whitelist mode

Linking works from either side:

* **Game → Discord:** `/discord link` shows a code → run `/link <code>` in Discord.
* **Discord → game:** `/link` in Discord shows a code → run `/discord link <code>` in game.

Codes are single-use, expire (default 10 minutes), avoid look-alike characters, and wrong guesses are throttled.

`linking.whitelist-mode`:

* `OFF` — linking is optional.
* `LINKED` — only linked players may play. A new player is disconnected with a message containing their code
  (`/link ABC123`), links in Discord, and rejoins.
* `ROLE` — linked **and** holding one of `linking.required-role-ids` in your server.

Operators and `linking.bypass-players` can bypass. Unlinking an online player under an active whitelist kicks them.
`linking.linked-role-id` optionally gives linked members a Discord role.

> **1.7.10 note:** the join check runs right after login (there is no earlier hook without a coremod), so other
> players may briefly see the vanilla "joined the game" line for a player who is then turned away. DiscordSync itself
> never announces such a player in Discord.

## Webhook mode and player heads

With `webhook.enabled` (default) chat is sent through a webhook so each message shows the player's name and head.
Leave `webhook.url` empty and the bot finds or creates a webhook named `DiscordSync` in the chat channel
(needs *Manage Webhooks*), or paste a webhook URL yourself.

`webhook.avatar-url` is a template: `{uuid}`, `{uuid-nodash}`, `{name}`, `{identifier}`. `{identifier}` is the UUID (without
dashes) for real accounts and the **name for offline-mode players** (their UUID is derived from the name, so skin services can't
resolve it). Services that were responding when this was written (December 2026):

| Service | Template | Notes |
|---|---|---|
| **mc-heads.net** (default) | `https://mc-heads.net/avatar/{identifier}/128` | Works with a UUID or a name; returns the default skin for unknown names |
| Crafatar | `https://crafatar.com/avatars/{uuid}?overlay` | Checked with a UUID |
| Minotar | `https://minotar.net/helm/{name}/128.png` | Works with a name or UUID; answers 404 for unknown names |
| Mineatar | `https://api.mineatar.io/face/{uuid-nodash}?scale=16` | Checked with a UUID |

These are third-party services that can change or go down; if one does, just change the template.

Names containing words Discord refuses in webhook usernames ("discord", "clyde", "everyone") are rewritten with an
invisible character so the message is still delivered.

## Server status on the bot

* **Bot status** (`presence.*`): e.g. *Playing 3/20 players online*; refreshed every 30 s, only when the text changes.
  Shows *Server offline* while starting or stopping.
* **Channel topic** (`topic.*`, off by default): e.g. `🟢 3/20 online · TPS 19.8 · up 2h 4m`. Discord allows only
  two topic edits per ten minutes, so the minimum interval is 300 s.

Placeholders: `{online}` `{max}` `{players}` `{tps}` `{mspt}` `{uptime}` `{version}` `{motd}`.

## Crash, freeze and timeout detection

* **Crash:** a stop that was never preceded by a graceful-stopping event is an in-game crash; the latest crash report's
  description and exception are posted. A **run marker** file catches what the JVM cannot report itself (`kill -9`,
  out-of-memory kill, power loss): the next start announces the unclean shutdown. Ctrl+C / `SIGTERM` is reported as a
  normal stop.
* **Freeze:** if the server stops ticking for `monitoring.stall-seconds` (default 60) a message with the main thread's
  stack trace is posted, followed by a recovery message.
* **Player timeout:** the reason a connection was closed is classified, so *timed out*, *kicked (reason)* and a normal
  leave are announced differently.

## Configuration

`config/DiscordSync/config.yml` is generated with a comment for every option; the in-game menu is generated from the
same table, so they never drift apart. Sections: `general`, `discord`, `presence`, `topic`, `chat`, `webhook`,
`events`, `linking`, `monitoring`, `commands`. An invalid edit is reported with every problem at once and the previous
configuration stays active. Colors in in-game formats use `&` codes.

## Troubleshooting

| Symptom | Fix |
|---|---|
| *"a privileged intent is disabled"* | Enable **MESSAGE CONTENT INTENT** on the Bot page of the Developer Portal. |
| *"token is invalid"* | Re-copy the token (Bot → Reset Token). Check `DISCORDSYNC_TOKEN` isn't overriding it. |
| Slash commands don't show up | Invite with the `applications.commands` scope and set `discord.guild-id`. |
| *"Could not find or create a webhook"* | Give the bot *Manage Webhooks* in that channel, or set `webhook.url`. Chat uses the bot meanwhile. |
| Chat from Discord is empty | Message Content intent again, or the bot can't see the channel. |
| TLS / connection errors on an old Java 8 | Update to a current Java 8 (or newer) build; very old builds lack up-to-date TLS support and CA certificates. |

Found a bug? Run `/discord bugs` or open an issue: <https://github.com/RobotHanzo/DiscordSync/issues>

## For developers

```
core/            platform-neutral logic (Java 8 bytecode): config, JDA gateway, chat bridge, linking, monitoring, commands
forge-1.7.10/    Forge 1.7.10 adapter (RetroFuturaGradle): wires Forge events/commands to the core, shades + reobfuscates
gradle/          shared shading script (relocates third-party libraries so they can't clash with other mods)
scripts/         smoke test (boots a real server), jar verifier
assets/branding/ logo, icon and banner (SVG + PNG) and the script that generates them
.github/         CI, release automation and platforms.json (the list of platforms)
```

**Design:** the core only talks to the game through the small `Platform` interface and is fed through a handful of
`DiscordSyncCore.on…` methods; it only talks to Discord through `DiscordGateway` (JDA in production, mocks in tests).
A new platform therefore means implementing `Platform` and forwarding events — no core change.

### Adding a platform or Minecraft version

1. Add a Gradle module (e.g. `fabric-1.20.1`) that depends on `:core`, applies `gradle/shading.gradle`, and names its
   jar `DiscordSync-<id>-<version>.jar` (`base.archivesName`).
2. Implement `Platform`/`PlatformPlayer`/`CommandSource`, convert `McText` to the native chat type, and forward
   events to `DiscordSyncCore` (see `forge-1.7.10/.../DiscordSyncMod.java` for the full list).
3. Add `include("…")` to `settings.gradle.kts` and an entry to `.github/platforms.json`
   (loader, game versions, Java version, jar checks, smoke test). CI, jar verification and publishing pick it up.

### Build and test

Gradle runs on **JDK 25** (RetroFuturaGradle requires it); the mod is compiled for Java 8.

```bash
./gradlew build                          # compile, test, shade, reobfuscate  -> forge-1.7.10/build/libs/
./gradlew :core:test -PtestJdk=8         # run the core tests on a real Java 8
python scripts/verify-jar.py <jar> --version <v>   # packaging checks
scripts/smoke-test.sh                    # boot a real server with the reobfuscated jar and drive it
```

### Brand assets

<img src="assets/branding/logo.png" alt="DiscordSync logo" width="96" align="right">

The logo, icon and banner live in [`assets/branding/`](assets/branding). They are pixel art generated from a single
script, so the SVG and PNG versions always match:

| File | Size | Use |
|---|---|---|
| `banner.svg` / `banner.png` | 1280×640 | README header, GitHub social preview, Modrinth / CurseForge gallery |
| `icon.svg` / `icon.png` | 512×512 | Modrinth / CurseForge project icon |
| `logo.svg` / `logo.png` | 512×512, transparent | The mark on its own |

To change the look, edit the palette or geometry in `assets/branding/generate.py` and run
`python assets/branding/generate.py` (the PNGs need `pip install pillow`; the SVGs need nothing).

### Releasing

Push a tag: `git tag v1.2.3 && git push origin v1.2.3`. The release workflow reruns CI (including the smoke test),
creates the GitHub release with the jar and a changelog, and publishes to Modrinth and CurseForge. Configure
secrets `MODRINTH_TOKEN`, `CURSEFORGE_TOKEN` and variables `MODRINTH_ID`, `CURSEFORGE_ID`; platforms without them are
skipped. `alpha`/`beta`/`rc` in the tag publishes a pre-release.

## License

[MIT](LICENSE). The jar bundles third-party libraries; see [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
