package io.github.robothanzo.discordsync.core.link;

import io.github.robothanzo.discordsync.core.config.DiscordSyncConfig;
import io.github.robothanzo.discordsync.core.config.Options;
import io.github.robothanzo.discordsync.core.config.WhitelistMode;
import io.github.robothanzo.discordsync.core.discord.DiscordGateway;
import io.github.robothanzo.discordsync.core.platform.PlatformLogger;
import io.github.robothanzo.discordsync.core.platform.PlatformPlayer;
import io.github.robothanzo.discordsync.core.text.McText;
import io.github.robothanzo.discordsync.core.text.Templates;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Decides whether a joining player may stay, based on Discord account linking. */
public final class WhitelistPolicy {

    /** The verdict for one joining player. */
    public static final class Decision {
        private final boolean allowed;
        private final McText kickMessage;

        private Decision(boolean allowed, McText kickMessage) {
            this.allowed = allowed;
            this.kickMessage = kickMessage;
        }

        static Decision allow() {
            return new Decision(true, null);
        }

        static Decision deny(McText message) {
            return new Decision(false, message);
        }

        public boolean isAllowed() {
            return allowed;
        }

        /** What to show the player when they are turned away; {@code null} when allowed. */
        public McText kickMessage() {
            return kickMessage;
        }
    }

    private final Supplier<DiscordSyncConfig> config;
    private final LinkManager links;
    private final DiscordGateway gateway;
    private final PlatformLogger logger;

    public WhitelistPolicy(Supplier<DiscordSyncConfig> config, LinkManager links, DiscordGateway gateway,
                           PlatformLogger logger) {
        this.config = config;
        this.links = links;
        this.gateway = gateway;
        this.logger = logger;
    }

    /**
     * Evaluates a joining player. Completes immediately except in {@code ROLE} mode, where the player's Discord
     * roles must be fetched first.
     */
    public CompletableFuture<Decision> evaluate(PlatformPlayer player) {
        DiscordSyncConfig cfg = config.get();
        WhitelistMode mode = cfg.get(Options.WHITELIST_MODE);
        if (mode == WhitelistMode.OFF || !cfg.get(Options.LINKING_ENABLED) || isBypassed(cfg, player)) {
            return CompletableFuture.completedFuture(Decision.allow());
        }
        Optional<LinkedAccount> linked = links.store().byUuid(player.uuid());
        if (!linked.isPresent()) {
            return CompletableFuture.completedFuture(Decision.deny(unlinkedMessage(cfg, player)));
        }
        links.store().refreshName(player.uuid(), player.name());

        List<String> required = cfg.get(Options.REQUIRED_ROLES);
        String guild = cfg.get(Options.GUILD_ID);
        if (mode != WhitelistMode.ROLE || required.isEmpty()) {
            return CompletableFuture.completedFuture(Decision.allow());
        }
        if (guild.isEmpty()) {
            logger.warn("linking.whitelist-mode is ROLE but discord.guild-id is not set; treating it as LINKED.");
            return CompletableFuture.completedFuture(Decision.allow());
        }
        final boolean failOpen = cfg.get(Options.ROLE_FAIL_OPEN);
        final McText missingRole = McText.fromLegacy("&cYou need one of the required Discord roles to play here.");
        final String playerName = player.name();
        return gateway.memberRoleIds(guild, linked.get().discordId()).handle((roles, error) -> {
            if (error != null) {
                logger.warn("Could not check the Discord roles of " + playerName + ": " + rootMessage(error)
                    + (failOpen ? " (letting them in)" : " (turning them away)"));
                return failOpen ? Decision.allow()
                    : Decision.deny(McText.fromLegacy("&cCould not verify your Discord roles right now. Try again soon."));
            }
            return holdsAny(roles, required) ? Decision.allow() : Decision.deny(missingRole);
        });
    }

    private static boolean holdsAny(Set<String> roles, List<String> required) {
        for (String role : required) {
            if (roles.contains(role)) {
                return true;
            }
        }
        return false;
    }

    private boolean isBypassed(DiscordSyncConfig cfg, PlatformPlayer player) {
        if (cfg.get(Options.BYPASS_OPS) && player.permissionLevel() > 0) {
            return true;
        }
        for (String entry : cfg.get(Options.BYPASS_PLAYERS)) {
            if (entry.equalsIgnoreCase(player.name()) || entry.toLowerCase(Locale.ROOT)
                .equals(player.uuid().toString().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private McText unlinkedMessage(DiscordSyncConfig cfg, PlatformPlayer player) {
        String code = links.activeMinecraftCode(player.uuid())
            .orElseGet(() -> links.createMinecraftCode(player.uuid(), player.name()));
        Map<String, String> values = new HashMap<String, String>();
        values.put("code", code);
        return Templates.render(cfg.get(Options.KICK_MESSAGE), values);
    }

    private static String rootMessage(Throwable error) {
        Throwable t = error;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }
}
