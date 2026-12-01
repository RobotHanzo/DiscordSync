package io.github.robothanzo.discordsync.core.discord;

import io.github.robothanzo.discordsync.core.config.DiscordSyncConfig;
import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.link.LinkManager;
import io.github.robothanzo.discordsync.core.link.LinkMessages;
import io.github.robothanzo.discordsync.core.link.LinkResult;
import io.github.robothanzo.discordsync.core.link.LinkedAccount;
import io.github.robothanzo.discordsync.core.monitor.ServerMonitor;
import io.github.robothanzo.discordsync.core.platform.Platform;
import io.github.robothanzo.discordsync.core.platform.ServerStatus;
import io.github.robothanzo.discordsync.core.status.StatusPlaceholders;
import io.github.robothanzo.discordsync.core.text.TextUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** The bot's Discord application commands: {@code /list /status /link /unlink /whois /console}. */
public final class SlashCommands {

    private static final int GREEN = 0x57F287;
    private static final int YELLOW = 0xFEE75C;
    private static final int RED = 0xED4245;
    private static final int GRAY = 0x99AAB5;
    private static final int MAX_CONSOLE_OUTPUT = 1800;

    private final Platform platform;
    private final Supplier<DiscordSyncConfig> config;
    private final LinkManager links;
    private final ServerMonitor monitor;

    public SlashCommands(Platform platform, Supplier<DiscordSyncConfig> config, LinkManager links,
                         ServerMonitor monitor) {
        this.platform = platform;
        this.config = config;
        this.links = links;
        this.monitor = monitor;
    }

    /** The commands to register, according to the current configuration. */
    public List<SlashCommandSpec> specs() {
        DiscordSyncConfig cfg = config.get();
        List<SlashCommandSpec> specs = new ArrayList<SlashCommandSpec>();
        if (!cfg.get(Options.SLASH_ENABLED)) {
            return specs;
        }
        specs.add(new SlashCommandSpec("list", "Show who is online on the Minecraft server"));
        specs.add(new SlashCommandSpec("status", "Show the Minecraft server's status (players, TPS, uptime)"));
        if (cfg.get(Options.LINKING_ENABLED)) {
            specs.add(new SlashCommandSpec("link", "Link your Discord account to your Minecraft account")
                .option("code", "The code from /discord link in game (leave empty to get a code for the game)",
                    SlashCommandSpec.OptionType.STRING, false));
            specs.add(new SlashCommandSpec("unlink", "Unlink your Discord account from your Minecraft account"));
            specs.add(new SlashCommandSpec("whois", "Show which Minecraft account belongs to a Discord user")
                .option("user", "The Discord user (admins only; default: yourself)",
                    SlashCommandSpec.OptionType.USER, false)
                .option("player", "A Minecraft player name (admins only)", SlashCommandSpec.OptionType.STRING, false));
        }
        if (cfg.get(Options.CONSOLE_ENABLED)) {
            specs.add(new SlashCommandSpec("console", "Run a command on the Minecraft server console")
                .option("command", "The command, without the leading slash", SlashCommandSpec.OptionType.STRING, true));
        }
        return specs;
    }

    /** Handles one invocation. Never throws: failures are reported to the user. */
    public void handle(SlashInvocation invocation) {
        try {
            dispatch(invocation);
        } catch (RuntimeException e) {
            platform.logger().error("Slash command /" + invocation.name() + " failed", e);
            invocation.reply("Something went wrong running that command. Check the server log.", true);
        }
    }

    private void dispatch(SlashInvocation inv) {
        boolean ephemeral = config.get().get(Options.SLASH_EPHEMERAL);
        switch (inv.name()) {
            case "list":
                inv.reply(list(), ephemeral);
                break;
            case "status":
                inv.reply(status(), ephemeral);
                break;
            case "link":
                inv.reply(link(inv), true);
                break;
            case "unlink":
                inv.reply(unlink(inv), true);
                break;
            case "whois":
                inv.reply(whois(inv), true);
                break;
            case "console":
                console(inv);
                break;
            default:
                inv.reply("Unknown command.", true);
        }
    }

    // ------------------------------------------------------------------ /list, /status

    private OutgoingMessage list() {
        ServerStatus status = platform.serverStatus();
        String title = "Players online (" + status.onlinePlayers() + "/" + status.maxPlayers() + ")";
        String body;
        if (status.playerNames().isEmpty()) {
            body = "Nobody is online right now.";
        } else {
            StringBuilder sb = new StringBuilder();
            for (String name : status.playerNames()) {
                sb.append("• ").append(TextUtil.escapeMarkdown(name)).append('\n');
            }
            body = sb.toString().trim();
        }
        return OutgoingMessage.embed(new OutgoingMessage.Embed(title, body, GREEN));
    }

    private OutgoingMessage status() {
        ServerStatus status = platform.serverStatus();
        Map<String, String> values = StatusPlaceholders.of(status,
            TimeUnit.MILLISECONDS.toSeconds(monitor.uptimeMillis()), platform.minecraftVersion());
        int color = Double.isNaN(status.tps()) ? GRAY : status.tps() >= 18 ? GREEN : status.tps() >= 15 ? YELLOW : RED;
        OutgoingMessage.Embed embed = new OutgoingMessage.Embed("Server status", values.get("motd"), color)
            .field("Players", values.get("online") + "/" + values.get("max"), true)
            .field("TPS", values.get("tps"), true)
            .field("Tick time", values.get("mspt") + " ms", true)
            .field("Uptime", values.get("uptime"), true)
            .field("Version", platform.minecraftVersion(), true)
            .field("Platform", platform.platformName(), true);
        return OutgoingMessage.embed(embed);
    }

    // ------------------------------------------------------------------ linking

    private OutgoingMessage link(SlashInvocation inv) {
        String code = inv.option("code");
        if (code == null || code.trim().isEmpty()) {
            Optional<LinkedAccount> existing = links.store().byDiscordId(inv.userId());
            if (existing.isPresent()) {
                return OutgoingMessage.text("You are already linked to **"
                    + TextUtil.escapeMarkdown(existing.get().name()) + "**. Use /unlink first to change it.");
            }
            String generated = links.createDiscordCode(inv.userId());
            return OutgoingMessage.text("Your link code is **`" + generated + "`**. In Minecraft, run "
                + "`/discord link " + generated + "` within " + config.get().get(Options.LINK_EXPIRY) + " minutes.");
        }
        LinkResult result = links.redeemFromDiscord(code, inv.userId());
        return OutgoingMessage.text(LinkMessages.describe(result));
    }

    private OutgoingMessage unlink(SlashInvocation inv) {
        Optional<LinkedAccount> removed = links.unlinkDiscord(inv.userId());
        return OutgoingMessage.text(removed.isPresent()
            ? "Unlinked from **" + TextUtil.escapeMarkdown(removed.get().name()) + "**."
            : "Your Discord account is not linked to a Minecraft account.");
    }

    private OutgoingMessage whois(SlashInvocation inv) {
        String user = inv.option("user");
        String player = inv.option("player");
        boolean lookingAtOthers = (user != null && !user.equals(inv.userId())) || player != null;
        if (lookingAtOthers && !isAdmin(inv)) {
            return OutgoingMessage.text("Only server admins can look up other people.");
        }
        Optional<LinkedAccount> account;
        if (player != null) {
            account = links.store().byName(player.trim());
        } else {
            account = links.store().byDiscordId(user != null ? user : inv.userId());
        }
        if (!account.isPresent()) {
            return OutgoingMessage.text("No linked account found.");
        }
        LinkedAccount a = account.get();
        return OutgoingMessage.text("**" + TextUtil.escapeMarkdown(a.name()) + "** is linked to <@" + a.discordId()
            + ">.", java.util.Collections.<String>emptySet());
    }

    // ------------------------------------------------------------------ /console

    private void console(final SlashInvocation inv) {
        DiscordSyncConfig cfg = config.get();
        if (!cfg.get(Options.CONSOLE_ENABLED) || !mayUseConsole(cfg, inv)) {
            inv.reply("You are not allowed to use the console.", true);
            return;
        }
        final String command = inv.option("command").trim();
        platform.logger().info("Discord user " + inv.userName() + " (" + inv.userId() + ") ran console command: "
            + command);
        inv.defer(true);
        platform.executeConsoleCommand(command).whenComplete((lines, error) -> {
            if (error != null) {
                inv.reply("The command failed: " + error.getMessage(), true);
                return;
            }
            StringBuilder out = new StringBuilder();
            for (String line : lines) {
                out.append(TextUtil.stripFormatting(line)).append('\n');
            }
            String text = out.toString().trim();
            if (text.isEmpty()) {
                text = "(the command produced no output)";
            }
            // Backticks inside the output would end the code block early.
            text = TextUtil.truncate(text.replace("```", "'''"), MAX_CONSOLE_OUTPUT);
            inv.reply("```\n" + text + "\n```", true);
        });
    }

    private static boolean mayUseConsole(DiscordSyncConfig cfg, SlashInvocation inv) {
        List<String> roles = cfg.get(Options.CONSOLE_ROLES);
        if (roles.isEmpty()) {
            roles = cfg.get(Options.ADMIN_ROLES);
        }
        for (String role : roles) {
            if (inv.roleIds().contains(role)) {
                return true;
            }
        }
        return false;
    }

    private boolean isAdmin(SlashInvocation inv) {
        for (String role : config.get().get(Options.ADMIN_ROLES)) {
            if (inv.roleIds().contains(role)) {
                return true;
            }
        }
        return false;
    }
}
