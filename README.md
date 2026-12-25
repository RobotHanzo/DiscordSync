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
| **Two-way chat** | Minecraft ⇄ Discord, with attachments (clickable), replies, forwarded messages, stickers, polls and embeds, and `@PlayerName` → real Discord mention for linked players. Nobody can ever ping `@everyone`, `@here` or roles through the bridge. |
| **Share your item** | Type `[item]` in chat: in game it becomes the item you hold (hover it for the game's own tooltip); in Discord it becomes `[Diamond Sword]` with a **picture of the item and of its tooltip**, drawn the way Minecraft draws them. Modded items work too and name the mod they come from. |
| **Discord images on maps** | Pictures posted in Discord get a clickable **[Map]** next to them; one click shows the picture on a map in your hand, on your screen only, and your real item comes back when you change slot or click. |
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
| `/discord map [id]` | players | Look at the latest (or a specific) image posted in Discord on a map in your hand. This is what the **[Map]** button runs. |
| `/discord whois <player>` | admins | Which Discord account a player linked |
| `/discord status` | admins | Connection, channel, webhook, linked accounts, server state |
| `/discord reload` | admins | Re-read the config **and restart the Discord connection** |
| `/discord config` | admins | Interactive settings menu (see below) |
| `/discord update-icons` | admins | Install the captured inventory icon pack, or update it to the newest revision |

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

## Sharing items with `[item]`

A player holding something types `[item]` anywhere in a chat line (the token is configurable and not case sensitive):

* **In game** the token becomes `[Diamond Sword]` in the item's rarity color. Hovering it shows the game's own item
  tooltip, exactly like `/give` output does. With an empty hand the text is left as typed.
* **In Discord** the token becomes `[Diamond Sword]` (or `[Cobblestone x64]`) and the message carries **one picture**:
  the item's **icon** (the inventory picture: a flat sprite, or an isometric cube for blocks, with its stack size,
  durability bar and enchantment shimmer) next to its **tooltip** (name in the rarity color, enchantments, lore,
  attribute modifiers, potion effects...) drawn in Minecraft's own font and frame. Set `items.combine-images: false` for
  two separate pictures, or turn either off with `items.render-icon` / `items.render-tooltip`.
* **Modded items** are supported and name the mod they come from: the tooltip ends with the **name of the mod** that
  added the item, in blue italics like NEI, Waila and Jade show it (`items.show-mod-name`). Vanilla items have no such
  line.
  * **Textures** come from the mod's own jar, found the way the game finds them, and from TX Loader's folders when the
    server has them (`config/txloader/load` and `config/txloader/forceload`, which modpacks use to hand textures to
    their players' clients; they override the mods' own files, as they do in game). GT New Horizons' lootbags, for
    one, get their picture per loot group that way. DiscordSync runs the mod's own
    icon code (its `registerIcons` and the methods the inventory renderer calls) on a rebuilt copy of its classes
    against a recording stand-in for the client's icon register, so every **sub-type** (damage value), every **side**
    of a block, every layer and tint of a multi-layer item is exactly what a client would draw. Where a mod keeps its
    textures in a helper of its own the icon code is read directly: **GregTech** (and GT++ and BartWorks, which build
    on its items) material icons with their color and overlay, and **Tinkers' Construct** tools, drawn from their parts
    (handle, head, accessory) in the material of each. **EnderStorage** Ender Chests, Ender Tanks and Ender Pouches,
    which the client draws with its own renderer, are drawn from the mod's textures with their three dye colors and the
    owner's mark of a personal one (what a tank holds is not shown). **Chisel** blocks take their textures from Chisel's
    block registration code. **Facades** (BuildCraft, Applied Energistics 2) and **microblocks** (ForgeMultipart,
    ExtraUtilities) are drawn in their shape with the textures of the block they are made of. **GregTech machines** (and everything else that is a meta
    value of its machine block: hatches, buses, generators, multiblock controllers) are the exception: a server drops
    the overlay textures of a machine's front and sides, so their icons come from the
    [captured inventory icon pack](#missing-modded-item-icons) and are drawn as a plain casing without it. A mod id
    that differs from its asset folder (`TConstruct` and
    `tinker`) or from it only in capitals does not matter. What cannot be worked out is shown without an icon, and the
    tooltip is still drawn. That is the case for items whose mod only creates their textures when a client starts
    (BuildCraft and Logistics pipes, for one) and for a few that draw from client-only registries (Applied Energistics 2
    slabs, Forestry crates, armor models); each such class is mentioned once in the log.
  * **Tooltip lines** the mod adds (tool stats, energy, hints) are included. A server cannot normally run that code:
    mods mark it client-only and the game deletes it. DiscordSync rebuilds the item's classes from the mod's jar and
    asks them for the lines. A server has no keyboard, so shift and control count as not held (the compact tooltip a
    player sees by default). A line that really needs a client, such as one that draws on the GUI, cannot be shown; what
    the mod added before it is kept, and the first failure is mentioned in the log.
  * Both rebuild the mod's classes from its jar and run their icon and tooltip code, never the mod's startup code.
    `items.mod-icons` and `items.mod-tooltips` (both on by default) turn the two off, falling back to guessing the
    texture from the item's names and to no extra lines.

The pictures are made from Minecraft's real textures and font, which a server does not have. By default DiscordSync
downloads the official client jar for your Minecraft version **once** from Mojang's launcher servers (the same file the
launcher fetches; a few MB, checked against Mojang's SHA-1, kept in `config/DiscordSync/assets/`). On a server with no
internet access set `assets.download-client: false` and list a client jar (from a launcher's `versions` folder) or a
texture pack in `assets.resource-packs`; packs are searched first, so a texture pack changes how the pictures look.
Until the textures are available messages go out with just the item's name.

For items that need a custom client renderer, DiscordSync can use a matching captured icon pack when it
cannot assemble an icon from the mod's textures. See [Missing modded item icons](#missing-modded-item-icons)
for installation.

> **1.7.10 note:** the game does not give a dedicated server item icons or tooltips, so DiscordSync rebuilds them
> from item names, damage values and the vanilla naming rules (see `ItemIcons` / `ItemTooltips`). Vanilla items are
> covered, chests and anvils included; a few things the game draws with models of its own, such as beds, have a
> tooltip but no icon.

### NEI links

With NEI installed, **Ctrl+L** on an item or bookmark (*Send link to chat*) is shared with Discord the same way
`[item]` is: the message carries the linked item's picture and tooltip, whatever the player holds. NEI sends that link
as a packet of its own and builds the chat line on the server, so it never passes through chat; DiscordSync looks at
the packet on its way to NEI and leaves it untouched, so the line in game is still NEI's. Links to a recipe or a
bookmark group have no single item and stay in game. This follows `items.enabled` and `items.token`.

## Discord images on maps

Pictures (PNG, JPEG, GIF or BMP attachments) posted in the chat channel appear in game as `[cat.png] [Map]`. Clicking
**[Map]** (or running `/discord map`) downloads the picture, reduces it to the colors a map can show (the game's own
palette, optionally dithered), and shows it on a map **in your hand**. Look at it, then change hotbar slot or click, and
your own item is back.

* **Nothing is given to the player.** The picture exists only on that player's screen: the server's inventory is never
  touched, so what you were holding cannot be lost, replaced or changed (its NBT and everything else stay exactly as
  they were), and there is no map item that could be dropped, traded, put in a chest or framed. Your real item returns
  the moment you change slot, click, use or drop it, open a chest or your inventory and click, or anything else changes
  it. Disconnecting needs no cleanup.
* A creative-mode client could push the stand-in item onto the server through the creative inventory (it trusts what
  it is sent); the stand-in carries a marker, is removed from inventories, and can never spawn as an item on the ground.
* Nothing is downloaded until someone asks, and asking again for the same picture reuses the finished conversion. Only
  Discord's own CDN is ever contacted, and `images.max-size-mb` caps the file size. Nothing is saved to the world: no map
  data files, no map numbers used up.
* `images.fit` chooses how a picture that is not square is placed (`FIT` shows all of it, `FILL` crops, `STRETCH`
  distorts), `images.dither` suits photos, `images.cooldown-seconds` slows down repeated requests.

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
`items`, `images`, `assets`, `events`, `linking`, `monitoring`, `commands`. An invalid edit is reported with every problem at once and the previous
configuration stays active. Colors in in-game formats use `&` codes.

## Troubleshooting

| Symptom | Fix |
|---|---|
| *"a privileged intent is disabled"* | Enable **MESSAGE CONTENT INTENT** on the Bot page of the Developer Portal. |
| *"token is invalid"* | Re-copy the token (Bot → Reset Token). Check `DISCORDSYNC_TOKEN` isn't overriding it. |
| Slash commands don't show up | Invite with the `applications.commands` scope and set `discord.guild-id`. |
| *"Could not find or create a webhook"* | Give the bot *Manage Webhooks* in that channel, or set `webhook.url`. Chat uses the bot meanwhile. |
| Chat from Discord is empty | Message Content intent again, or the bot can't see the channel. |
| `[item]` shows only the name in Discord | The textures are not available yet or at all. `/discord status` shows "Item pictures: …" and the log says why. Check the server's internet access, or see `assets.resource-packs`. |
| A modded item has no icon in the picture | Install the [matching inventory icon pack](#missing-modded-item-icons) for items drawn by custom client renderers. |
| *"the link has probably expired"* on a map | Discord attachment links expire after a while. Ask for the image to be posted again. |
| TLS / connection errors on an old Java 8 | Update to a current Java 8 (or newer) build; very old builds lack up-to-date TLS support and CA certificates. |

### Missing modded item icons

Some modded items draw their inventory model with client-side rendering code. A captured icon pack contains
the PNGs drawn by a client and is distributed separately from the DiscordSync jar. Use a pack made for your
server's modpack and version. DiscordSync manages the
[GTNH 2.9.2 inventory icon pack](https://github.com/RobotHanzo/DiscordSync/releases/tag/gtnh-icons-2.9.2-r6) on GitHub for Minecraft 1.7.10
(the list of packs and their newest revisions is [`packs/inventory-icons.json`](packs/inventory-icons.json)).

**Installing:** open **Textures** in the settings menu (`/discord config assets`) and click **Install inventory
icons**, or run `/discord update-icons` in game or `discord update-icons` from the server console. DiscordSync saves
the ZIP to `config/DiscordSync/assets/inventory-icons.zip` and reloads the item textures. Check **Item pictures** in
`/discord status`, then share the item again.

**Updating:** a pack is released again when icons are added (revision 1, 2, ...). Shortly after the server starts and
then once a day, DiscordSync reads the pack list and, if the installed pack has a newer revision, logs it, shows it in
`/discord status` and the **Textures** menu, and tells the admins (operators of at least `general.admin-op-level`) with
an **[Update now]** button: right away to those who are online, and to the others when they join. Each admin is told
once per revision until the server restarts. Nothing is downloaded until someone clicks.

The button, the menu's **Update inventory icons** and `/discord update-icons` all do the same thing: download the newest
revision, check its size and SHA-256 against the list, and swap it in only if the whole pack is valid. The pack is about
70 MB, so the command reports as it goes instead of staying silent: what it is downloading and how big it is, every
quarter of the download, then that it is checking the pack and installing it, and finally the result. An admin who runs
it while an update is already running follows that one instead of starting another. When a player starts an update the
server log notes who did, and how it ended. The pack it replaces is kept as `assets/inventory-icons.zip.previous`; to
undo an update, stop the server and move that file back. `/discord update-icons` also says when the pack is already up
to date. A pack installed before revisions existed counts as revision 1.

| Setting | What it does |
|---|---|
| `assets.check-icon-updates` | Look for a newer revision at start-up and daily, and tell the admins (default on). Turn it off to never contact the pack list. |
| `assets.inventory-icons-list-url` | The pack list to read. Blank turns the check off, and `/discord update-icons` installs the pack this version shipped with. |
| `assets.inventory-icons-url` | Leave blank to let DiscordSync manage the pack. Set it to a direct HTTPS URL to install your own pack instead. It is installed once and never replaced or checked for updates. |

To switch from one installed pack to another, stop the server and move the old ZIP out of the assets folder first.

If the server cannot reach GitHub, download the ZIP on another machine and copy it to that location
without extracting it. Run `/discord reload` to pick it up.

GTNH 2.9.2 revision 2 adds the icons of GregTech's machines (DiscordSync 0.4.2 and newer draw them from the pack). If you
installed revision 1, DiscordSync recommends the update itself; until it is installed, machines are drawn as a plain
casing.

**Making your own pack:** a pack is a ZIP with `assets/discordsync/textures/inventory/...png` at its root, plus an
optional `discordsync-pack.json` (`{"id": "my-pack", "name": "My pack", "revision": 1}`) that says which pack and revision
it is. `scripts/package-inventory-icons.py <capture> <out.zip> --id ... --name ... --revision ...` writes that file
and prints the entry for a pack list: a JSON file `{"packs": [{"id", "name", "minecraft", "revision", "url",
"sha256", "size", "notes"}]}`. Publish the list anywhere and point `assets.inventory-icons-list-url` at it to have
DiscordSync recommend and install new revisions of your pack, raising `revision` for each upload.

A pack may also say `"format": 2` or `3` (in the pack's `discordsync-pack.json` and in its list entry). That marks a
*slim* pack, which leaves out the pictures DiscordSync can draw by itself and carries
`assets/discordsync/recipes/inventory.tsv` (four tab-separated columns `registry`, `meta`, `nbtKey`, `spec`, `#` for
comments) for the ones that need a recipe; `--omit`, `--recipes` and `--format` of the packaging script write such a pack.
Format 3 (the script's default for a slim pack) may leave out more than format 2: what takes a model added since, such
as chests or round microblocks. A format 3 pack keeps only the pictures that cannot be drawn to match the game, so its
picture of exactly an item (the same damage value and data) is shown instead of one drawn from textures. With a format 1
or 2 pack the drawing comes first.
Versions up to 0.4.5 do not know formats and would show blank icons for what a slim pack leaves out, so they must
not see it: list packs of format 2 or more in a second array, `"packs2": [...]`, next to `"packs"`, never in `"packs"`
itself. Versions up to 0.4.5 read only `"packs"`; newer ones read both, take the highest revision they understand (a
slim pack continues the revisions of the pack it slims down), and never offer a pack of a format they do not know.
A server that already has a full pack keeps using it, and is told when a newer revision, slim or not, exists.
The recipes file is limited to 4 MiB and 100,000 recipes (the real one is about 0.4 MB and 3,400), and a pack whose
`"format"` is not a whole number from 1 up is refused. A format number says which pictures a pack leaves out, so
whenever a pack leaves out something that an earlier build that already knows its format cannot draw (a new kind of
recipe, a new model), publish it with the next format number (also in `"packs2"`), together with the code that can
draw it, never under an old format number.

If an icon is still missing, check that the ZIP contains `assets/discordsync/textures/inventory/` at its
root and matches the server's mod versions. Captured icons are keyed to item variants, so an uncaptured
damage value or NBT combination may still show only its tooltip.

Found a bug? Run `/discord bugs` or open an issue: <https://github.com/RobotHanzo/DiscordSync/issues>

## For developers

```
core/            platform-neutral logic (Java 8 bytecode): config, JDA gateway, chat bridge, linking, monitoring, commands,
                 image-to-map conversion, and the item renderer (font, tooltip, icons; pure Java, no AWT text or fonts)
forge/1.7.10/    Forge 1.7.10 adapter (RetroFuturaGradle): wires Forge events/commands to the core, shades + reobfuscates.
                 One directory per loader and version; its classes are split into packages (platform, command, event,
                 chat, item with icon and tooltip, map) under dev.robothanzo.discordsync.forge.v1_7_10
gradle/          shared shading script (relocates third-party libraries so they can't clash with other mods)
scripts/         smoke test (boots a real server), jar verifier
assets/branding/ logo, icon and banner (SVG + PNG) and the script that generates them
.github/         CI, release automation and platforms.json (the list of platforms)
```

**Design:** the core only talks to the game through the small `Platform` interface and is fed through a handful of
`DiscordSyncCore.on…` methods; it only talks to Discord through `DiscordGateway` (JDA in production, mocks in tests).
A new platform therefore means implementing `Platform` and forwarding events — no core change.

### Adding a platform or Minecraft version

1. Add a Gradle module in its own directory (e.g. `fabric/1.20.1`, project `:fabric:1.20.1`, Java package
   `dev.robothanzo.discordsync.fabric.v1_20_1` split into sub-packages) that depends on `:core`, applies `gradle/shading.gradle`, and names its
   jar `DiscordSync-<id>-<version>.jar` (`base.archivesName`).
2. Implement `Platform`/`PlatformPlayer`/`CommandSource`, convert `McText` to the native chat type, and forward
   events to `DiscordSyncCore` (see `forge/1.7.10/.../DiscordSyncMod.java` for the full list).
   Two optional capabilities are separate interfaces returned by `Platform` (a platform without them just does not
   offer the feature):
   * `MapSupport`: the version's map palette, and showing a 128x128 map-color picture in a player's hand on their screen
     only (never as a real item).
   * `ItemSupport`: reading the held item into an `ItemSnapshot` (tooltip lines, an `IconSpec` of texture names, the
     providing mod's name) and, if the version looks different from 1.7.10-1.20, its own `ItemRenderer`. Mod items'
     textures are found through `Platform.modAssets()`. Plugin platforms (Spigot/Paper) add no items, so they leave
     the mod name empty.
   Everything that differs between versions (what the tooltip says, which textures make an icon, which colors a map
   has, how a map or hover event is built) lives in the adapter; the core only draws and sends.
3. Add `include(":fabric:1.20.1")` to `settings.gradle.kts` and an entry to `.github/platforms.json`
   (directory, Gradle project, loader, game versions, Java version, jar checks, smoke test). CI, jar verification and publishing pick it up.

### Build and test

Gradle runs on **JDK 25** (RetroFuturaGradle requires it); the mod is compiled for Java 8.

```bash
./gradlew build                          # compile, test, shade, reobfuscate
./gradlew :core:test -PtestJdk=8         # run the core tests on a real Java 8
python scripts/verify-jar.py <jar> --version <v>   # packaging checks
scripts/smoke-test.sh                    # boot a real server with the reobfuscated jar and drive it
```

Install `forge/1.7.10/build/libs/DiscordSync-forge-1.7.10-<version>.jar` on the server. Gradle writes
the intermediate development jars to `forge/1.7.10/build/intermediates/jars/`.
Run `./gradlew clean build` once if `build/libs/` still contains development jars from an earlier build.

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
