package dev.robothanzo.discordsync.core.command;

import dev.robothanzo.discordsync.core.DiscordSyncCore;
import dev.robothanzo.discordsync.core.config.ConfigManager;
import dev.robothanzo.discordsync.core.config.DiscordSyncConfig;
import dev.robothanzo.discordsync.core.config.Options;
import dev.robothanzo.discordsync.core.link.LinkMessages;
import dev.robothanzo.discordsync.core.link.LinkResult;
import dev.robothanzo.discordsync.core.link.LinkedAccount;
import dev.robothanzo.discordsync.core.platform.CommandSource;
import dev.robothanzo.discordsync.core.platform.PlatformLogger;
import dev.robothanzo.discordsync.core.platform.PlatformPlayer;
import dev.robothanzo.discordsync.core.text.McColor;
import dev.robothanzo.discordsync.core.text.McText;
import dev.robothanzo.discordsync.core.text.TextUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

/**
 * The in-game and console {@code /discord} command. Platform adapters only forward {@code execute} and
 * {@code complete}; permissions, help and every subcommand live here so they behave identically everywhere.
 */
public final class DiscordCommand {

    /** The subcommands, in the order the help lists them. */
    private enum Sub {
        HELP("help", false, "", "Show this list of commands"),
        BUGS("bugs", false, "", "Report a bug or request a feature"),
        LINK("link", false, "[code]", "Link your Minecraft account to your Discord account"),
        UNLINK("unlink", false, "[player]", "Remove your account link"),
        MAP("map", false, "[id]", "Look at an image posted in Discord, on a map in your hand"),
        WHOIS("whois", true, "<player>", "Show the Discord account linked to a player"),
        STATUS("status", true, "", "Show the Discord connection and mod status"),
        RELOAD("reload", true, "", "Reload the config and restart the Discord connection"),
        CONFIG("config", true, "[section]", "Open the interactive settings menu"),
        UPDATE_ICONS("update-icons", true, "", "Install the captured inventory icon pack, or update it to the newest");

        final String name;
        final boolean admin;
        final String usage;
        final String description;

        Sub(String name, boolean admin, String usage, String description) {
            this.name = name;
            this.admin = admin;
            this.usage = usage;
            this.description = description;
        }

        static Sub find(String input) {
            String s = input.toLowerCase(Locale.ROOT);
            if (s.equals("bug")) { // singular alias
                return BUGS;
            }
            if (s.equals("?")) {
                return HELP;
            }
            if (s.equals("download-icons")) { // the command's name before packs could be updated
                return UPDATE_ICONS;
            }
            for (Sub sub : values()) {
                if (sub.name.equals(s)) {
                    return sub;
                }
            }
            return null;
        }
    }

    private final DiscordSyncCore core;
    private final ConfigMenu configMenu;

    public DiscordCommand(DiscordSyncCore core) {
        this.core = core;
        this.configMenu = new ConfigMenu(core.configManager(), core.assets());
    }

    // ------------------------------------------------------------------ dispatch

    public void execute(CommandSource source, String[] args) {
        if (args.length == 0) {
            help(source);
            return;
        }
        Sub sub = Sub.find(args[0]);
        if (sub == null) {
            source.sendMessage(error("Unknown subcommand '" + args[0] + "'. Use /discord help to see what is available."));
            return;
        }
        if (sub.admin && !isAdmin(source)) {
            source.sendMessage(error("You do not have permission to use /discord " + sub.name + "."));
            return;
        }
        String[] rest = new String[args.length - 1];
        System.arraycopy(args, 1, rest, 0, rest.length);
        switch (sub) {
            case HELP:
                help(source);
                break;
            case BUGS:
                bugs(source);
                break;
            case LINK:
                link(source, rest);
                break;
            case UNLINK:
                unlink(source, rest);
                break;
            case MAP:
                map(source, rest);
                break;
            case WHOIS:
                whois(source, rest);
                break;
            case STATUS:
                status(source);
                break;
            case RELOAD:
                reload(source);
                break;
            case CONFIG:
                configMenu.handle(source, rest);
                break;
            case UPDATE_ICONS:
                updateIcons(source, rest);
                break;
            default:
                help(source);
        }
    }

    /** Tab completion candidates for the arguments typed so far. */
    public List<String> complete(CommandSource source, String[] args) {
        List<String> out = new ArrayList<String>();
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            for (Sub sub : Sub.values()) {
                if ((!sub.admin || isAdmin(source)) && sub.name.startsWith(prefix) && isOffered(sub)) {
                    out.add(sub.name);
                }
            }
            return out;
        }
        Sub sub = Sub.find(args[0]);
        if (sub == null || (sub.admin && !isAdmin(source))) {
            return out;
        }
        String[] rest = new String[args.length - 1];
        System.arraycopy(args, 1, rest, 0, rest.length);
        if (sub == Sub.CONFIG) {
            return configMenu.complete(rest);
        }
        if ((sub == Sub.WHOIS || sub == Sub.UNLINK) && args.length == 2 && (sub == Sub.WHOIS || isAdmin(source))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            for (String name : core.platform().serverStatus().playerNames()) {
                if (name.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    out.add(name);
                }
            }
        }
        return out;
    }

    /** Whether the source may use admin subcommands: the console always, players by operator level. */
    public boolean isAdmin(CommandSource source) {
        return source.isConsole() || source.permissionLevel() >= core.config().get(Options.ADMIN_OP_LEVEL);
    }

    // ------------------------------------------------------------------ subcommands

    private void help(CommandSource source) {
        source.sendMessage(McText.of("══ ").color(McColor.DARK_GRAY)
            .append(McText.of("DiscordSync").color(McColor.GOLD).bold())
            .append(McText.of(" v" + core.version() + " ══").color(McColor.DARK_GRAY)));
        boolean admin = isAdmin(source);
        for (Sub sub : Sub.values()) {
            if ((sub.admin && !admin) || !isOffered(sub)) {
                continue;
            }
            String command = "/discord " + sub.name + (sub.usage.isEmpty() ? "" : " " + sub.usage);
            McText line = McText.of(command).color(McColor.YELLOW)
                .onClickSuggest("/discord " + sub.name + (sub.usage.isEmpty() ? "" : " "))
                .onHover("&7" + sub.description);
            source.sendMessage(McText.empty().append(line)
                .append(McText.of(" - " + sub.description + (sub.admin ? " " : "")).color(McColor.GRAY))
                .append(sub.admin ? McText.of("[admin]").color(McColor.DARK_RED) : McText.empty()));
        }
        if (!admin) {
            source.sendMessage(McText.of("Some commands are hidden: they need operator permission.").color(McColor.DARK_GRAY));
        }
    }

    private void bugs(CommandSource source) {
        source.sendMessage(McText.of("Found a bug or have an idea? Tell us on the issue tracker:").color(McColor.GOLD));
        source.sendMessage(McText.of(DiscordSyncCore.ISSUES_URL).color(McColor.AQUA).underlined()
            .onClickOpenUrl(DiscordSyncCore.ISSUES_URL).onHover("&7Click to open in your browser"));
        source.sendMessage(McText.of("Please include DiscordSync v" + core.version() + " and the relevant server log lines.")
            .color(McColor.GRAY));
    }

    private void link(CommandSource source, String[] args) {
        if (!core.config().get(Options.LINKING_ENABLED)) {
            source.sendMessage(error("Account linking is disabled on this server."));
            return;
        }
        Optional<PlatformPlayer> player = source.player();
        if (!player.isPresent()) {
            source.sendMessage(error("Only players can link an account."));
            return;
        }
        PlatformPlayer p = player.get();
        Optional<LinkedAccount> existing = core.links().store().byUuid(p.uuid());
        if (args.length == 0) {
            if (existing.isPresent()) {
                source.sendMessage(info("You are already linked to Discord account " + existing.get().discordId()
                    + ". Use /discord unlink to remove the link."));
                return;
            }
            String code = core.links().createMinecraftCode(p.uuid(), p.name());
            source.sendMessage(McText.of("Your link code is ").color(McColor.GOLD)
                .append(McText.of(code).color(McColor.GREEN).bold())
                .append(McText.of(". In Discord, run ").color(McColor.GOLD))
                .append(McText.of("/link " + code).color(McColor.YELLOW))
                .append(McText.of(" within " + core.config().get(Options.LINK_EXPIRY) + " minutes.").color(McColor.GOLD)));
            return;
        }
        LinkResult result = core.links().redeemFromMinecraft(args[0], p.uuid(), p.name());
        source.sendMessage(result.isSuccess() ? McText.of("✔ " + LinkMessages.describe(result)).color(McColor.GREEN)
            : error(LinkMessages.describe(result)));
    }

    private void unlink(CommandSource source, String[] args) {
        Optional<LinkedAccount> removed;
        if (args.length > 0) {
            if (!isAdmin(source)) {
                source.sendMessage(error("Only admins can unlink other players."));
                return;
            }
            Optional<LinkedAccount> target = core.links().store().byName(args[0]);
            removed = target.isPresent() ? core.links().unlinkMinecraft(target.get().uuid())
                : Optional.<LinkedAccount>empty();
        } else {
            Optional<PlatformPlayer> player = source.player();
            if (!player.isPresent()) {
                source.sendMessage(error("Console usage: /discord unlink <player>"));
                return;
            }
            removed = core.links().unlinkMinecraft(player.get().uuid());
        }
        source.sendMessage(removed.isPresent() ? info("Unlinked " + removed.get().name() + " from Discord.")
            : error("No linked account found."));
    }

    /** Subcommands that depend on something the platform or the config may not provide are hidden when it is missing. */
    private boolean isOffered(Sub sub) {
        return sub != Sub.MAP || core.images().isAvailable();
    }

    private void map(CommandSource source, String[] args) {
        Optional<PlatformPlayer> player = source.player();
        if (!player.isPresent()) {
            source.sendMessage(error("Only players can hold a map."));
            return;
        }
        if (!core.images().isAvailable()) {
            source.sendMessage(error("Showing Discord images on maps is not available on this server."));
            return;
        }
        core.images().request(player.get(), args.length == 0 ? null : args[0], source::sendMessage);
    }

    private void whois(CommandSource source, String[] args) {
        if (args.length == 0) {
            source.sendMessage(error("Usage: /discord whois <player>"));
            return;
        }
        Optional<LinkedAccount> account = core.links().store().byName(args[0]);
        if (!account.isPresent()) {
            source.sendMessage(info(args[0] + " has not linked a Discord account."));
            return;
        }
        LinkedAccount a = account.get();
        source.sendMessage(McText.of(a.name()).color(McColor.YELLOW)
            .append(McText.of(" is linked to Discord id ").color(McColor.GRAY))
            .append(McText.of(a.discordId()).color(McColor.WHITE)));
    }

    private void status(CommandSource source) {
        DiscordSyncConfig cfg = core.config();
        boolean connected = core.gateway().isConnected();
        source.sendMessage(McText.of("══ DiscordSync status ══").color(McColor.GOLD));
        source.sendMessage(kv("Version", core.version() + " on " + core.platform().platformName()));
        source.sendMessage(McText.empty().append(McText.of("Discord: ").color(McColor.GRAY)).append(connected
            ? McText.of("connected as " + core.gateway().botName() + " (" + core.gateway().pingMillis() + " ms)").color(McColor.GREEN)
            : McText.of("not connected").color(McColor.RED)));
        source.sendMessage(kv("Chat channel", cfg.get(Options.CHAT_CHANNEL).isEmpty() ? "not set" : cfg.get(Options.CHAT_CHANNEL)));
        String webhook = core.bridge().webhookUrl();
        source.sendMessage(kv("Player chat", webhook.isEmpty() ? "sent as the bot" : "sent through a webhook (names + heads)"));
        source.sendMessage(kv("Linked accounts", String.valueOf(core.links().store().size())
            + " (whitelist mode " + cfg.get(Options.WHITELIST_MODE) + ")"));
        source.sendMessage(kv("Images as maps", core.images().isAvailable() ? "on" : "off or not supported here"));
        source.sendMessage(kv("Item pictures", core.platform().itemSupport().isPresent()
            ? core.assets().status() : "not supported here"));
        if (core.assets().library().isPresent()) {
            source.sendMessage(kv("Inventory icons", core.assets().inventoryIconStatus()));
        }
        source.sendMessage(kv("Server", core.monitor().state() + ", up "
            + TextUtil.formatDuration(TimeUnit.MILLISECONDS.toSeconds(core.monitor().uptimeMillis()))));
        source.sendMessage(kv("Config file", core.configManager().file().toString()));
    }

    private void reload(final CommandSource source) {
        source.sendMessage(info("Reloading the configuration and restarting the Discord connection..."));
        DiscordSyncCore.ReloadOutcome outcome = core.reload();
        ConfigManager.Result result = outcome.config();
        if (!result.isOk()) {
            source.sendMessage(error("The configuration has errors, so nothing was changed:"));
            for (String problem : result.problems()) {
                source.sendMessage(error(" - " + problem));
            }
            return;
        }
        for (String warning : result.warnings()) {
            source.sendMessage(McText.of("! " + warning).color(McColor.GOLD));
        }
        source.sendMessage(McText.of("✔ Configuration reloaded.").color(McColor.GREEN));
        outcome.discord().thenAccept(message -> source.sendMessage(info(message)));
    }

    private void updateIcons(CommandSource source, String[] args) {
        if (args.length != 0) {
            source.sendMessage(error("Usage: /discord update-icons"));
            return;
        }
        if (!core.platform().itemSupport().isPresent()) {
            source.sendMessage(error("Item pictures are unavailable on this platform."));
            return;
        }
        source.sendMessage(info("Checking the inventory icon pack..."));
        final PlatformLogger log = core.platform().logger();
        if (!source.isConsole()) {
            log.info(source.name() + " is updating the inventory icon pack.");
        }
        core.assets().updateInventoryIcons(line -> source.sendMessage(info(line))).whenComplete((message, failure) -> {
            if (failure instanceof CancellationException) {
                return;
            }
            if (failure != null) {
                Throwable cause = failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null
                    ? failure.getCause() : failure;
                if (!source.isConsole()) {
                    log.warn("The inventory icon update that " + source.name() + " started failed: " + cause.getMessage());
                }
                source.sendMessage(error("Inventory icon update failed. " + cause.getMessage()));
                return;
            }
            if (!source.isConsole()) {
                log.info(message);
            }
            source.sendMessage(McText.of(message + " Check /discord status for item picture readiness.")
                .color(McColor.GREEN));
        });
    }

    // ------------------------------------------------------------------ message helpers

    private static McText info(String text) {
        return McText.of(text).color(McColor.GRAY);
    }

    private static McText error(String text) {
        return McText.of("✘ " + text).color(McColor.RED);
    }

    private static McText kv(String key, String value) {
        return McText.empty().append(McText.of(key + ": ").color(McColor.GRAY))
            .append(McText.of(value).color(McColor.WHITE));
    }
}
