package dev.robothanzo.discordsync.core.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The complete, ordered catalogue of settings. Adding a setting here is all it takes for it to appear in the
 * config file (with its comment), be validated, and show up in {@code /discord config}.
 */
public final class Options {

    private static final List<ConfigOption<?>> ALL = new ArrayList<ConfigOption<?>>();
    private static final Map<String, ConfigOption<?>> BY_PATH = new LinkedHashMap<String, ConfigOption<?>>();
    private static final Map<String, String> SECTION_TITLES = new LinkedHashMap<String, String>();
    private static final Map<String, String> SECTION_DESCRIPTIONS = new LinkedHashMap<String, String>();

    private static <T> ConfigOption<T> reg(ConfigOption<T> option) {
        ALL.add(option);
        BY_PATH.put(option.path(), option);
        return option;
    }

    private static void section(String key, String title, String description) {
        SECTION_TITLES.put(key, title);
        SECTION_DESCRIPTIONS.put(key, description);
    }

    private static <T> ConfigOption<T> opt(String path, ConfigOption.Codec<T> codec, T def, String description) {
        return reg(ConfigOption.of(path, codec, def, description));
    }

    private static final List<String> NONE = Collections.emptyList();

    static {
        section("general", "General", "Mod-wide behaviour.");
        section("discord", "Discord", "Bot connection and channels. Only the token and chat channel are required.");
        section("presence", "Bot status", "Show live server info (player count, TPS, ...) as the bot's status.");
        section("topic", "Channel topic", "Show live server info in a channel's topic line.");
        section("chat", "Chat", "Two-way chat bridge.");
        section("webhook", "Webhook", "Send Minecraft chat through a webhook so each message shows the player's name and head.");
        section("items", "Item sharing", "Players type [item] in chat to show the item they hold, in game and in Discord.");
        section("images", "Discord images", "View images posted in Discord on in-game maps.");
        section("assets", "Textures", "Where Minecraft's textures and font come from, for pictures of items.");
        section("events", "Event messages", "Messages posted to Discord for server and player events.");
        section("linking", "Account linking", "Link Minecraft accounts to Discord accounts, optionally as a whitelist.");
        section("monitoring", "Monitoring", "Crash and freeze detection.");
        section("commands", "Slash commands", "Discord application commands (/list, /status, /link, ...).");
    }

    // ------------------------------------------------------------------ general

    public static final ConfigOption<Integer> ADMIN_OP_LEVEL = opt("general.admin-op-level", Codecs.integer(0, 4), 3,
        "Operator level (0-4) a player needs for admin commands such as /discord reload and /discord config.\n"
            + "The server console always has full access.");
    public static final ConfigOption<Boolean> WATCH_CONFIG = opt("general.watch-config-file", Codecs.BOOLEAN, true,
        "Apply changes automatically when this file is edited on disk (no /discord reload needed).");
    public static final ConfigOption<Boolean> DEBUG = opt("general.debug", Codecs.BOOLEAN, false,
        "Log extra diagnostic information.");

    // ------------------------------------------------------------------ discord

    public static final ConfigOption<String> TOKEN = opt("discord.token", Codecs.STRING, "",
        "The bot token from https://discord.com/developers/applications (Bot tab).\n"
            + "You can also set the DISCORDSYNC_TOKEN environment variable, which takes precedence.\n"
            + "The bot needs the MESSAGE CONTENT intent enabled on that page.").secret().reconnect();
    public static final ConfigOption<String> GUILD_ID = opt("discord.guild-id", Codecs.SNOWFLAKE_ID, "",
        "Your Discord server (guild) id. Needed for instant slash commands, role checks and channel lookups.").reconnect();
    public static final ConfigOption<String> CHAT_CHANNEL = opt("discord.chat-channel-id", Codecs.SNOWFLAKE_ID, "",
        "The channel where chat is synced in both directions.");
    public static final ConfigOption<String> EVENTS_CHANNEL = opt("discord.events-channel-id", Codecs.SNOWFLAKE_ID, "",
        "Channel for join/leave/death/advancement/server messages. Leave empty to use the chat channel.");
    public static final ConfigOption<List<String>> ADMIN_ROLES = opt("discord.admin-role-ids", Codecs.SNOWFLAKE_LIST, NONE,
        "Discord role ids treated as server admins for the bot's admin slash commands.");
    public static final ConfigOption<Boolean> IGNORE_BOTS = opt("discord.ignore-bots", Codecs.BOOLEAN, true,
        "Do not relay messages written by other bots. Webhook messages are never relayed (prevents echo loops).");

    // ------------------------------------------------------------------ presence

    public static final ConfigOption<Boolean> PRESENCE_ENABLED = opt("presence.enabled", Codecs.BOOLEAN, true,
        "Show server info as the bot's status.");
    public static final ConfigOption<PresenceStatus> PRESENCE_STATUS = opt("presence.status",
        Codecs.enumeration(PresenceStatus.class), PresenceStatus.ONLINE,
        "The online indicator while the server is running: ONLINE, IDLE, DO_NOT_DISTURB or INVISIBLE.");
    public static final ConfigOption<ActivityKind> PRESENCE_ACTIVITY = opt("presence.activity-type",
        Codecs.enumeration(ActivityKind.class), ActivityKind.PLAYING,
        "The verb before the text: PLAYING, WATCHING, LISTENING, COMPETING or CUSTOM_STATUS.");
    public static final ConfigOption<String> PRESENCE_TEXT = opt("presence.text", Codecs.STRING,
        "{online}/{max} players online",
        "The status text. Placeholders: {online} {max} {players} {tps} {mspt} {uptime} {version} {motd}");
    public static final ConfigOption<Integer> PRESENCE_INTERVAL = opt("presence.interval-seconds",
        Codecs.integer(15, 3600), 30,
        "How often the status is refreshed (Discord allows only a few status changes per minute).");
    public static final ConfigOption<String> PRESENCE_OFFLINE_TEXT = opt("presence.offline-text", Codecs.STRING,
        "Server offline", "Status text shown while the server is starting up or shutting down.");

    // ------------------------------------------------------------------ topic

    public static final ConfigOption<Boolean> TOPIC_ENABLED = opt("topic.enabled", Codecs.BOOLEAN, false,
        "Keep a channel's topic updated with server info. Needs the Manage Channels permission.");
    public static final ConfigOption<String> TOPIC_CHANNEL = opt("topic.channel-id", Codecs.SNOWFLAKE_ID, "",
        "Channel whose topic is updated. Leave empty to use the chat channel.");
    public static final ConfigOption<String> TOPIC_TEXT = opt("topic.text", Codecs.STRING,
        "🟢 {online}/{max} online · TPS {tps} · up {uptime}",
        "The topic text. Placeholders: {online} {max} {players} {tps} {mspt} {uptime} {version} {motd}");
    public static final ConfigOption<Integer> TOPIC_INTERVAL = opt("topic.interval-seconds",
        Codecs.integer(300, 86400), 600,
        "How often the topic is refreshed. Discord only allows 2 topic changes per 10 minutes, so 300 is the minimum.");
    public static final ConfigOption<String> TOPIC_OFFLINE_TEXT = opt("topic.offline-text", Codecs.STRING,
        "🔴 Server offline", "Topic shown when the server shuts down.");

    // ------------------------------------------------------------------ chat

    public static final ConfigOption<Boolean> MC_TO_DISCORD = opt("chat.minecraft-to-discord", Codecs.BOOLEAN, true,
        "Relay in-game chat to Discord.");
    public static final ConfigOption<Boolean> DISCORD_TO_MC = opt("chat.discord-to-minecraft", Codecs.BOOLEAN, true,
        "Relay Discord chat to the game.");
    public static final ConfigOption<String> MC_FORMAT = opt("chat.minecraft-format", Codecs.STRING,
        "**{player}** » {message}",
        "Discord message format when the webhook is off or unavailable. Placeholders: {player} {message}");
    public static final ConfigOption<String> DISCORD_FORMAT = opt("chat.discord-format", Codecs.STRING,
        "&9[Discord] &f{author}&7: &f{message}",
        "In-game message format (& color codes allowed).\n"
            + "Placeholders: {author} (server nickname) {username} {message} {minecraft-name} (empty unless linked)");
    public static final ConfigOption<Boolean> SHOW_ATTACHMENTS = opt("chat.show-attachments", Codecs.BOOLEAN, true,
        "Show attachments as clickable [name] links in game.");
    public static final ConfigOption<Boolean> SHOW_REPLIES = opt("chat.show-replies", Codecs.BOOLEAN, true,
        "Show who a Discord reply was answering.");
    public static final ConfigOption<Integer> MAX_LENGTH = opt("chat.max-length", Codecs.integer(20, 2000), 500,
        "Longer Discord messages are cut off in game.");
    public static final ConfigOption<Boolean> ESCAPE_MARKDOWN = opt("chat.escape-markdown", Codecs.BOOLEAN, false,
        "Escape Discord markdown in Minecraft messages so players cannot bold/italicise/format.");
    public static final ConfigOption<Boolean> RESOLVE_MENTIONS = opt("chat.resolve-mentions", Codecs.BOOLEAN, true,
        "Turn @PlayerName in game into a real mention when that player has linked their Discord account.");

    // ------------------------------------------------------------------ webhook

    public static final ConfigOption<Boolean> WEBHOOK_ENABLED = opt("webhook.enabled", Codecs.BOOLEAN, true,
        "Send Minecraft chat via a webhook (name + head avatar) instead of as the bot.");
    public static final ConfigOption<String> WEBHOOK_URL = opt("webhook.url", Codecs.STRING, "",
        "Webhook URL. Leave empty to let the bot find or create one (needs Manage Webhooks).").secret();
    public static final ConfigOption<Boolean> WEBHOOK_AUTO_CREATE = opt("webhook.auto-create", Codecs.BOOLEAN, true,
        "Create a webhook in the chat channel automatically when none is configured.");
    public static final ConfigOption<String> WEBHOOK_NAME = opt("webhook.name", Codecs.STRING, "DiscordSync",
        "Name of the webhook the bot looks for or creates.");
    public static final ConfigOption<String> WEBHOOK_AVATAR = opt("webhook.avatar-url", Codecs.STRING,
        "https://mc-heads.net/avatar/{identifier}/128",
        "Where the player's head comes from. Placeholders: {uuid} {uuid-nodash} {name} {identifier}\n"
            + "{identifier} is the UUID (no dashes) for real accounts and the name for offline-mode players.\n"
            + "Alternatives: https://crafatar.com/avatars/{uuid}?overlay  |  https://minotar.net/helm/{name}/128.png\n"
            + "             https://api.mineatar.io/face/{uuid-nodash}?scale=16");
    public static final ConfigOption<String> WEBHOOK_USERNAME = opt("webhook.username-format", Codecs.STRING, "{player}",
        "The name shown on webhook messages. Placeholders: {player}");

    // ------------------------------------------------------------------ items

    public static final ConfigOption<Boolean> ITEMS_ENABLED = opt("items.enabled", Codecs.BOOLEAN, true,
        "Replace the token below with the item in the player's hand: a hoverable item in game, and the item's name\n"
            + "plus a picture of it in Discord.");
    public static final ConfigOption<String> ITEMS_TOKEN = opt("items.token", Codecs.STRING, "[item]",
        "The text a player types to show their item. Not case sensitive. Leave empty to turn item sharing off.");
    public static final ConfigOption<Boolean> ITEMS_DISCORD_IMAGES = opt("items.discord-images", Codecs.BOOLEAN, true,
        "Attach pictures of the shared item to the Discord message. Needs Minecraft's textures (see the assets section);\n"
            + "without them only the item's name is sent.");
    public static final ConfigOption<Boolean> ITEMS_ICON = opt("items.render-icon", Codecs.BOOLEAN, true,
        "Draw the item's icon, as it looks in an inventory.");
    public static final ConfigOption<Boolean> ITEMS_TOOLTIP = opt("items.render-tooltip", Codecs.BOOLEAN, true,
        "Draw the item's description (name, enchantments, lore...) like the tooltip you see when hovering it in game.");
    public static final ConfigOption<Boolean> ITEMS_SHOW_MOD = opt("items.show-mod-name", Codecs.BOOLEAN, true,
        "Add the name of the mod an item comes from as the last line of its description (in blue italics, like\n"
            + "NEI, Waila and Jade do). Vanilla items have no such line.");
    public static final ConfigOption<Boolean> ITEMS_MOD_ICONS = opt("items.mod-icons", Codecs.BOOLEAN, true,
        "Work out the pictures of modded items by running the mods' own icon code (on a rebuilt copy of their classes),\n"
            + "which gives the right texture for every sub-type, block side and layer. Turn this off to fall back to guessing\n"
            + "texture file names from the item's name, or if a mod's item misbehaves when it is shared.");
    public static final ConfigOption<Boolean> ITEMS_MOD_TOOLTIPS = opt("items.mod-tooltips", Codecs.BOOLEAN, true,
        "Include the extra lines mods add to their own items' descriptions (tool stats, energy, hints...). The game\n"
            + "removes most of that code from a server, so DiscordSync rebuilds it from the mod's jar to ask it. A line\n"
            + "that needs a real client (a held key, the GUI) cannot be shown. Turn this off if a mod's item misbehaves\n"
            + "when it is shared.");
    public static final ConfigOption<Boolean> ITEMS_COMBINE = opt("items.combine-images", Codecs.BOOLEAN, true,
        "Put the icon and the description into one picture. Off sends two pictures, which Discord shows side by side\n"
            + "and may crop.");
    public static final ConfigOption<Integer> ITEMS_ICON_SCALE = opt("items.icon-scale", Codecs.integer(1, 16), 6,
        "How large the icon is drawn: pixels per game pixel (an icon is 16 game pixels wide).");
    public static final ConfigOption<Integer> ITEMS_TOOLTIP_SCALE = opt("items.tooltip-scale", Codecs.integer(1, 8), 3,
        "How large the description is drawn, like Minecraft's GUI scale.");

    // ------------------------------------------------------------------ images

    public static final ConfigOption<Boolean> IMAGES_ENABLED = opt("images.enabled", Codecs.BOOLEAN, true,
        "Offer images posted in Discord as in-game maps: a [map] button next to each image in chat, and /discord map.");
    public static final ConfigOption<Integer> IMAGES_MAX_SIZE = opt("images.max-size-mb", Codecs.integer(1, 25), 8,
        "Images larger than this many megabytes are not offered as maps.");
    public static final ConfigOption<ImageFit> IMAGES_FIT = opt("images.fit", Codecs.enumeration(ImageFit.class),
        ImageFit.FIT,
        "How a picture that is not square is placed on the square map: FIT shows all of it (blank bars remain),\n"
            + "FILL crops to the square, STRETCH distorts it to fill.");
    public static final ConfigOption<Boolean> IMAGES_DITHER = opt("images.dither", Codecs.BOOLEAN, true,
        "Blend neighbouring colors to imitate the many colors a map cannot show. Best for photos; turn off for flat\n"
            + "artwork and screenshots with large single-color areas.");
    public static final ConfigOption<Integer> IMAGES_COOLDOWN = opt("images.cooldown-seconds",
        Codecs.integer(0, 300), 3, "Seconds a player must wait between two image requests.");

    // ------------------------------------------------------------------ assets

    public static final ConfigOption<Boolean> ASSETS_DOWNLOAD = opt("assets.download-client", Codecs.BOOLEAN, true,
        "Download Minecraft's official client jar from Mojang once (a few MB, kept next to this file) to get the textures\n"
            + "and the font that item pictures are made from. Turn off on a server without internet access and add the\n"
            + "jar (from a Minecraft launcher's versions folder) to assets.resource-packs instead.");
    public static final ConfigOption<List<String>> ASSETS_PACKS = opt("assets.resource-packs", Codecs.STRING_LIST, NONE,
        "Extra resource packs or client jars (.zip or .jar; a path relative to this file's folder, or absolute).\n"
            + "They are searched before the downloaded jar, so a texture pack changes how item pictures look.");
    /** The pack list of this project's own inventory icon packs. */
    public static final String ICON_PACK_LIST_URL =
        "https://raw.githubusercontent.com/RobotHanzo/DiscordSync/main/packs/inventory-icons.json";
    /** The pack DiscordSync installs when the pack list cannot be reached. */
    public static final String BUILT_IN_ICON_PACK_URL =
        "https://github.com/RobotHanzo/DiscordSync/releases/download/gtnh-icons-2.9.2-r3/inventory-icons.zip";
    /** What this option was set to by default before packs could be updated: still means "let DiscordSync manage it". */
    public static final String LEGACY_ICON_PACK_URL =
        "https://github.com/RobotHanzo/DiscordSync/releases/download/gtnh-icons-2.9.2/inventory-icons.zip";

    public static final ConfigOption<String> ASSETS_INVENTORY_ICONS_URL = opt("assets.inventory-icons-url", Codecs.STRING,
        "",
        "Leave blank to let DiscordSync manage the inventory icon pack (the GTNH pack on GitHub): /discord update-icons\n"
            + "installs it and later brings it up to date. Set a direct HTTPS link to use a pack for another modpack or\n"
            + "version instead; DiscordSync then installs that file but never updates it.");
    public static final ConfigOption<Boolean> ASSETS_CHECK_ICON_UPDATES = opt("assets.check-icon-updates",
        Codecs.BOOLEAN, true,
        "Look for a newer inventory icon pack when the server starts and then once a day, and recommend it to admins\n"
            + "(in the log, in /discord status, to admins who are online at once and to the others when they join).\n"
            + "Nothing is ever downloaded without a command.");
    public static final ConfigOption<String> ASSETS_ICON_PACK_LIST_URL = opt("assets.inventory-icons-list-url",
        Codecs.STRING, ICON_PACK_LIST_URL,
        "The list of inventory icon packs and their newest revisions that the update check reads (a small JSON file).\n"
            + "Blank turns the update check off, and /discord update-icons then installs the pack DiscordSync shipped with.");

    // ------------------------------------------------------------------ events

    private static final Map<EventType, ConfigOption<Boolean>> EVENT_ENABLED =
        new EnumMap<EventType, ConfigOption<Boolean>>(EventType.class);
    private static final Map<EventType, ConfigOption<String>> EVENT_MESSAGE =
        new EnumMap<EventType, ConfigOption<String>>(EventType.class);

    public static final ConfigOption<EventStyle> EVENT_STYLE = opt("events.style",
        Codecs.enumeration(EventStyle.class), EventStyle.PLAIN,
        "PLAIN posts normal messages, EMBED posts a colored embed for each event.");

    static {
        for (EventType type : EventType.values()) {
            String base = "events." + type.key();
            EVENT_ENABLED.put(type, opt(base + ".enabled", Codecs.BOOLEAN, Boolean.TRUE,
                "Announce this event in Discord."));
            EVENT_MESSAGE.put(type, opt(base + ".message", Codecs.STRING, type.defaultMessage(),
                "Message text (Discord markdown / :emoji: allowed). Placeholders: " + type.placeholders()));
        }
    }

    // ------------------------------------------------------------------ linking

    public static final ConfigOption<Boolean> LINKING_ENABLED = opt("linking.enabled", Codecs.BOOLEAN, true,
        "Allow players to link their Minecraft and Discord accounts (/discord link and /link).");
    public static final ConfigOption<Integer> LINK_EXPIRY = opt("linking.code-expiry-minutes",
        Codecs.integer(1, 120), 10, "Minutes a link code stays valid.");
    public static final ConfigOption<WhitelistMode> WHITELIST_MODE = opt("linking.whitelist-mode",
        Codecs.enumeration(WhitelistMode.class), WhitelistMode.OFF,
        "OFF: linking is optional. LINKED: only linked players may join. ROLE: linked AND holding a required role.");
    public static final ConfigOption<List<String>> REQUIRED_ROLES = opt("linking.required-role-ids",
        Codecs.SNOWFLAKE_LIST, NONE, "Discord roles that grant access in ROLE mode (any one of them is enough).");
    public static final ConfigOption<Boolean> BYPASS_OPS = opt("linking.bypass-ops", Codecs.BOOLEAN, true,
        "Operators may join without being linked.");
    public static final ConfigOption<List<String>> BYPASS_PLAYERS = opt("linking.bypass-players",
        Codecs.STRING_LIST, NONE, "Player names or UUIDs that may always join without linking.");
    public static final ConfigOption<Boolean> ROLE_FAIL_OPEN = opt("linking.role-check-fail-open",
        Codecs.BOOLEAN, true, "In ROLE mode, let players in when Discord cannot be reached to check their roles.");
    public static final ConfigOption<String> LINKED_ROLE = opt("linking.linked-role-id", Codecs.SNOWFLAKE_ID, "",
        "Role given to a Discord user when they link (removed on unlink). Needs Manage Roles. Optional.");
    public static final ConfigOption<String> KICK_MESSAGE = opt("linking.kick-message", Codecs.STRING,
        "&cYou must link your Discord account to play on this server.\n"
            + "&7Run &f/link {code} &7in our Discord server, then rejoin.",
        "Shown to players turned away by the whitelist. Placeholders: {code}");

    // ------------------------------------------------------------------ monitoring

    public static final ConfigOption<Boolean> CRASH_DETECTION = opt("monitoring.crash-detection", Codecs.BOOLEAN, true,
        "Detect crashes (including ones that kill the process) and report them to Discord.");
    public static final ConfigOption<Boolean> WATCHDOG = opt("monitoring.watchdog", Codecs.BOOLEAN, true,
        "Alert when the server stops ticking (frozen / deadlocked).");
    public static final ConfigOption<Integer> STALL_SECONDS = opt("monitoring.stall-seconds",
        Codecs.integer(10, 3600), 60, "Seconds without a server tick before the freeze alert is sent.");
    public static final ConfigOption<Boolean> INCLUDE_STACK = opt("monitoring.include-stack-trace", Codecs.BOOLEAN, true,
        "Attach the main thread's stack trace to freeze alerts to help find the cause.");

    // ------------------------------------------------------------------ slash commands

    public static final ConfigOption<Boolean> SLASH_ENABLED = opt("commands.enabled", Codecs.BOOLEAN, true,
        "Register Discord slash commands (/list /status /link /unlink /whois).").reconnect();
    public static final ConfigOption<Boolean> SLASH_EPHEMERAL = opt("commands.ephemeral", Codecs.BOOLEAN, false,
        "Make /list and /status replies visible only to the person who ran them.");
    public static final ConfigOption<Boolean> CONSOLE_ENABLED = opt("commands.console-enabled", Codecs.BOOLEAN, false,
        "Register /console, which runs a server console command from Discord. Powerful: keep the roles tight.").reconnect();
    public static final ConfigOption<List<String>> CONSOLE_ROLES = opt("commands.console-role-ids",
        Codecs.SNOWFLAKE_LIST, NONE,
        "Roles allowed to use /console. Falls back to discord.admin-role-ids when empty.");

    private Options() {
    }

    // ------------------------------------------------------------------ lookup

    public static ConfigOption<Boolean> eventEnabled(EventType type) {
        return EVENT_ENABLED.get(type);
    }

    public static ConfigOption<String> eventMessage(EventType type) {
        return EVENT_MESSAGE.get(type);
    }

    /** Every option in declaration order. */
    public static List<ConfigOption<?>> all() {
        return Collections.unmodifiableList(ALL);
    }

    public static ConfigOption<?> byPath(String path) {
        return BY_PATH.get(path);
    }

    /** Section keys (first path segment) in declaration order. */
    public static List<String> sections() {
        return new ArrayList<String>(SECTION_TITLES.keySet());
    }

    public static String sectionTitle(String section) {
        String title = SECTION_TITLES.get(section);
        return title == null ? section : title;
    }

    public static String sectionDescription(String section) {
        String description = SECTION_DESCRIPTIONS.get(section);
        return description == null ? "" : description;
    }

    public static List<ConfigOption<?>> inSection(String section) {
        List<ConfigOption<?>> out = new ArrayList<ConfigOption<?>>();
        for (ConfigOption<?> option : ALL) {
            if (option.section().equals(section)) {
                out.add(option);
            }
        }
        return out;
    }
}
